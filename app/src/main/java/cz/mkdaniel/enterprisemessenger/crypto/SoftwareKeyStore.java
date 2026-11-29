package cz.mkdaniel.enterprisemessenger.crypto;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * Key material kept in the app's private files instead of inside {@code AndroidKeyStore}.
 * <p>
 * <b>This is a demo escape hatch, not a feature.</b> Releases before Android 13 ship KeyMint
 * implementations that refuse the identity key spec {@link CryptoManager} asks for, and a device
 * that cannot produce its identity key cannot register or read a single message. Rather than leave
 * the app dead on those phones, the crypto entry points are allowed to drop out of the keystore
 * here - but only below {@link #MAX_API}, and only after the keystore has actually refused.
 * <p>
 * What is given up: the private half of the identity key and the AES master key exist as readable
 * bytes, so a rooted or forensically imaged phone yields both, and every channel key sealed under
 * the master key comes with them. The files are owner-only ({@code filesDir} is mode 0700 and the
 * app re-asserts that on write), which is all the isolation a file can have.
 * <p>
 * Raising {@link #MAX_API} back to {@code Build.VERSION_CODES.BASE} - or deleting this class and
 * the two call sites that consult {@link #allowed()} - returns the app to keystore-only operation.
 * Doing so on a phone that has already fallen back leaves the software identity behind: it is kept
 * under its own alias-free files and is <em>not</em> re-imported into the keystore, so such a device
 * has to be reset from Settings (or reinstalled) to move back onto hardware keys.
 */
final class SoftwareKeyStore {

    private static final String TAG = "SoftwareKeyStore";

    /**
     * The highest API level allowed to leave the keystore, exclusive: Android 13 (API 33) and newer
     * always keep their keys inside {@code AndroidKeyStore}.
     */
    private static final int MAX_API = Build.VERSION_CODES.TIRAMISU;

    private static final String IDENTITY_PRIVATE_FILE = "enterprisemessenger_identity_pkcs8";
    private static final String IDENTITY_PUBLIC_FILE = "enterprisemessenger_identity_x509";
    private static final String MASTER_KEY_FILE = "enterprisemessenger_master_key";

    /** AES-256, the same width as the KeyStore master key it replaces. */
    private static final int MASTER_KEY_BYTES = 32;

    private SoftwareKeyStore() {
    }

    /**
     * Whether this release may be served software keys. {@code false} on Android 13 and newer, and
     * in JVM unit tests, where {@code Build.VERSION.SDK_INT} reads as 0 but no {@link Context}
     * exists to write a file to - callers must still pass a context before trusting this.
     *
     * @return the allowed condition
     */
    static boolean allowed() {
        return Build.VERSION.SDK_INT < MAX_API;
    }

    /**
     * The software identity key pair, generated into the app's files on first call and reloaded
     * from them ever after.
     *
     * @param context the Android context used to access application resources and services
     * @param curve the elliptic curve the pair must sit on, e.g. {@code secp256r1}
     * @return the identity key pair value
     * @throws GeneralSecurityException if a cryptographic operation fails.
     * @throws IOException if an I/O error occurs.
     */
    static synchronized KeyPair identityKeyPair(final Context context, final String curve)
            throws GeneralSecurityException, IOException {
        final File privateFile = file(context, IDENTITY_PRIVATE_FILE);
        final File publicFile = file(context, IDENTITY_PUBLIC_FILE);

        if (privateFile.exists() && publicFile.exists()) {
            try {
                final KeyFactory keyFactory = KeyFactory.getInstance("EC");
                final PrivateKey privateKey = keyFactory.generatePrivate(
                        new PKCS8EncodedKeySpec(read(privateFile)));
                final PublicKey publicKey = keyFactory.generatePublic(
                        new X509EncodedKeySpec(read(publicFile)));

                Log.w(TAG, "Using the SOFTWARE identity key pair stored in " + privateFile.getName());

                return new KeyPair(publicKey, privateKey);
            } catch (GeneralSecurityException | IllegalArgumentException damaged) {
                // Regenerating is an identity change, and it is still the only way forward: the
                // alternative is a device that can never use chat again.
                Log.w(TAG, "The stored software identity is unreadable and will be replaced", damaged);
            }
        }

        final KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(curve));

        final KeyPair generated = generator.generateKeyPair();

        write(privateFile, generated.getPrivate().getEncoded());
        write(publicFile, generated.getPublic().getEncoded());

        Log.w(TAG, "Generated a SOFTWARE identity key pair; its private half is NOT keystore-protected");

        return generated;
    }

    /**
     * The software master key every sealed blob is encrypted with when the keystore is unavailable.
     * <p>
     * Returned as a plain {@link SecretKeySpec}, which is what {@link SecureBlobStore} needs: unlike
     * a KeyStore key it accepts a caller-supplied IV, and it also answers an {@code init} without
     * one by minting a fresh nonce, so the sealing path is unchanged either way.
     *
     * @param context the Android context used to access application resources and services
     * @return the master key value
     * @throws IOException if an I/O error occurs.
     */
    static synchronized SecretKey masterKey(final Context context) throws IOException {
        final File file = file(context, MASTER_KEY_FILE);

        if (file.exists()) {
            final byte[] stored = read(file);

            if (stored.length == MASTER_KEY_BYTES) {
                Log.w(TAG, "Using the SOFTWARE master key stored in " + file.getName());

                return new SecretKeySpec(stored, "AES");
            }

            Log.w(TAG, "The stored software master key has the wrong length and will be replaced");
        }

        final byte[] material = new byte[MASTER_KEY_BYTES];
        new SecureRandom().nextBytes(material);

        write(file, material);

        Log.w(TAG, "Generated a SOFTWARE master key; every sealed blob on this device is now "
                + "recoverable from app-private storage");

        return new SecretKeySpec(material, "AES");
    }

    /**
     * Drops the software identity pair, so a device reset ends both identities at once.
     *
     * @param context the Android context used to access application resources and services
     * @return {@code true} when no software identity survives the call
     */
    static synchronized boolean deleteIdentityKey(final Context context) {
        file(context, IDENTITY_PRIVATE_FILE).delete();
        file(context, IDENTITY_PUBLIC_FILE).delete();

        return !file(context, IDENTITY_PRIVATE_FILE).exists();
    }

    private static File file(final Context context, final String name) {
        return new File(context.getApplicationContext().getFilesDir(), name);
    }

    /**
     * Writes {@code material} owner-only. {@code filesDir} is already 0700, but the mode is asserted
     * explicitly because the whole point of these files is that they are the last copy of a secret.
     */
    private static void write(final File file, final byte[] material) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(material);
        }

        // ownerOnly = true: readable and writable by this app's uid and by nobody else.
        file.setReadable(true, true);
        file.setWritable(true, true);
    }

    private static byte[] read(final File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            final ByteArrayOutputStream buffer = new ByteArrayOutputStream((int) file.length());
            final byte[] chunk = new byte[4096];

            for (int count = in.read(chunk); count != -1; count = in.read(chunk)) {
                buffer.write(chunk, 0, count);
            }

            return buffer.toByteArray();
        }
    }
}
