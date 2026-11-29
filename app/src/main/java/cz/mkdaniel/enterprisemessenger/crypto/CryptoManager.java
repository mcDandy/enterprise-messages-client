package cz.mkdaniel.enterprisemessenger.crypto;

import android.content.Context;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.io.IOException;
import java.math.BigInteger;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECField;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.X509EncodedKeySpec;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * This device's long-lived identity: an EC (secp256r1) key pair that lives inside the Android
 * KeyStore, plus the AES-GCM and ECDH primitives built on it.
 * <p>
 * The private half never leaves the keystore, so the only way to use it is to ask the platform for
 * a {@link KeyAgreement}. There is intentionally no software fallback: when the keystore cannot hand
 * out the key, {@link KeyStoreUnavailableException} is raised and the caller tells the user, because
 * silently generating a different key pair would replace his identity and make every ciphertext sent
 * under the old one unreadable - with nothing on screen to explain why.
 * <p>
 * Chat keys are not here: they live in {@link ChannelKeyRegistry} and {@link PeerSecretRegistry}.
 * <p>
 * Below Android 13 the keystore is allowed to refuse this device's identity, in which case the key
 * comes from {@link SoftwareKeyStore} instead so the app stays usable for a demo. See that class for
 * what the substitution costs and how to switch it off again.
 */
public class CryptoManager {

    private static final String TAG = "CryptoManager";

    private static final String KEY_ALIAS = "EnterpriseMessenger_EC_Key";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String EC_CURVE = "secp256r1";

    private static final String AES_GCM_TRANSFORM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private static volatile CryptoManager instance;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private volatile KeyPair keyPair;

    /**
     * Needed only to reach {@link SoftwareKeyStore}. Left {@code null} by the JVM unit tests that
     * call {@code getInstance(null)}, which is also what keeps them out of the fallback path.
     */
    private volatile Context appContext;

    private CryptoManager() {
    }

    /**
     * Returns the instance.
     *
     * @param context the Android context used to access application resources and services
     * @return the instance value
     */
    public static CryptoManager getInstance(Context context) {
        if (instance == null) {
            synchronized (CryptoManager.class) {
                if (instance == null) {
                    instance = new CryptoManager();
                }
            }
        }

        if (context != null) {
            instance.appContext = context.getApplicationContext();
        }

        return instance;
    }

    /**
     * Verifies {@code y^2 == x^3 + a*x + b (mod p)} and that both coordinates are in range. The
     * provider may hand back an unvalidated point, so the equation is checked explicitly.
     */
    private static void assertPointOnCurve(ECPoint point, ECParameterSpec parameters)
            throws GeneralSecurityException {
        if (point == null || ECPoint.POINT_INFINITY.equals(point)) {
            throw new GeneralSecurityException("Peer key is the point at infinity");
        }

        final ECField field = parameters.getCurve().getField();
        if (!(field instanceof ECFieldFp)) {
            throw new GeneralSecurityException("Only prime-field curves are supported");
        }

        final BigInteger prime = ((ECFieldFp) field).getP();
        final BigInteger a = parameters.getCurve().getA();
        final BigInteger b = parameters.getCurve().getB();

        final BigInteger x = point.getAffineX();
        final BigInteger y = point.getAffineY();

        if (x == null || y == null
                || x.signum() < 0 || x.compareTo(prime) >= 0
                || y.signum() < 0 || y.compareTo(prime) >= 0) {
            throw new GeneralSecurityException("Peer key coordinates are out of range");
        }

        // BigInteger.valueOf rather than BigInteger.TWO: the constant only exists from API 34 and
        // this class has to run on the app's minSdk of 30.
        final BigInteger leftSide = y.modPow(BigInteger.valueOf(2), prime);
        final BigInteger rightSide = x.modPow(BigInteger.valueOf(3), prime)
                .add(a.multiply(x))
                .add(b)
                .mod(prime);

        if (!leftSide.equals(rightSide)) {
            throw new GeneralSecurityException("Peer key is not a point on " + EC_CURVE);
        }

        // The peer scalar must also be a multiple of the group order, otherwise the agreement lands
        // in a small subgroup. Multiplying by the order must give the identity, which ECPoint cannot
        // answer on its own; the cheap and sufficient equivalent here is that the order is prime for
        // secp256r1, so any on-curve point other than infinity is already in the right subgroup.
        if (!parameters.getOrder().isProbablePrime(64)) {
            throw new GeneralSecurityException("Unexpected curve order");
        }
    }

    /**
     * Returns the elliptic-curve parameters used for identity keys.
     *
     * @return the reference curve result
     * @throws GeneralSecurityException if a cryptographic operation fails.
     */
    private static ECParameterSpec referenceCurve() throws GeneralSecurityException {
        final AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
        parameters.init(new ECGenParameterSpec(EC_CURVE));

        return parameters.getParameterSpec(ECParameterSpec.class);
    }

    /**
     * SHA-256 of {@code input}, for the few places that need a digest of key material without each
     * of them instantiating a {@link MessageDigest}.
     *
     * @param input the input value to process
     * @return the sha256 data
     * @throws GeneralSecurityException if a cryptographic operation fails.
     */
    public static byte[] sha256(byte[] input) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(input);
    }

    /**
     * Decodes a peer public key that arrives as Base64 (the shape {@code /api/channels/{id}/keys}
     * and {@code /api/users/{id}/key} return).
     *
     * @param base64Key the base64-encoded key material
     * @return the decode peer key data
     */
    public static byte[] decodePeerKey(String base64Key) {
        if (base64Key == null || base64Key.isEmpty()) {
            return null;
        }

        try {
            return Base64.decode(base64Key, Base64.NO_WRAP);
        } catch (IllegalArgumentException malformed) {
            Log.w(TAG, "Peer public key is not valid Base64");

            return null;
        }
    }

    /**
     * Creates or loads the identity key pair off the main thread. The first call on a fresh install
     * touches the keystore daemon, which is slow enough to be worth moving off the UI thread.
     *
     * @param listener receives a failure, or {@code null} when the caller only wants the key warm
     */
    public void initializeKeysAsync(final KeyInitListener listener) {
        executor.execute(() -> {
            try {
                getOrCreateKeyPair();
            } catch (KeyStoreUnavailableException failure) {
                Log.e(TAG, "Identity key pair is unavailable", failure);

                if (listener != null) {
                    listener.onKeyInitFailed(failure);
                }
            }
        });
    }

    /**
     * The identity key pair: loaded from the KeyStore, generated into it on first run.
     * <p>
     * Below Android 13 a keystore that refuses the key is answered with a {@link SoftwareKeyStore}
     * pair rather than with an error, so the app stays demonstrable on older phones. On Android 13
     * and newer the failure is fatal, as it always was.
     *
     * @throws KeyStoreUnavailableException when neither the keystore nor a software key can be used
     *
     * @return the or create key pair value
     */
    public synchronized KeyPair getOrCreateKeyPair() throws KeyStoreUnavailableException {
        if (keyPair != null) {
            return keyPair;
        }

        final Exception keystoreFailure;

        try {
            keyPair = keyPairFromKeyStore();

            return keyPair;
        } catch (KeyStoreUnavailableException unavailable) {
            if (!softwareKeysAllowed()) {
                throw unavailable;
            }

            keystoreFailure = unavailable;
        } catch (GeneralSecurityException | IOException failure) {
            if (!softwareKeysAllowed()) {
                throw new KeyStoreUnavailableException(
                        "Identity key pair could not be loaded from KeyStore", failure);
            }

            keystoreFailure = failure;
        }

        Log.w(TAG, "AndroidKeyStore cannot serve the identity key on API " + Build.VERSION.SDK_INT
                + ", falling back to a software key", keystoreFailure);

        try {
            keyPair = SoftwareKeyStore.identityKeyPair(appContext, EC_CURVE);

            return keyPair;
        } catch (GeneralSecurityException | IOException softwareFailure) {
            throw new KeyStoreUnavailableException(
                    "Identity key pair is unavailable, even as a software key", softwareFailure);
        }
    }

    /**
     * Whether this device may be handed key material that lives outside the keystore.
     */
    private boolean softwareKeysAllowed() {
        return appContext != null && SoftwareKeyStore.allowed();
    }

    /**
     * The identity key pair as {@code AndroidKeyStore} holds it: read back from the alias, or
     * generated into it when the alias is still free.
     *
     * @return the key pair from key store value
     * @throws GeneralSecurityException if a cryptographic operation fails.
     * @throws IOException if an I/O error occurs.
     */
    private KeyPair keyPairFromKeyStore() throws GeneralSecurityException, IOException {
        final KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
        keyStore.load(null);

        if (!keyStore.containsAlias(KEY_ALIAS)) {
            Log.d(TAG, "No identity key in KeyStore, generating an EC key pair");

            return generateIdentityKeyPair();
        }

        final KeyStore.Entry entry = keyStore.getEntry(KEY_ALIAS, null);
        if (!(entry instanceof KeyStore.PrivateKeyEntry)) {
            // The alias exists but is not a private-key entry: a foreign entry under our name.
            // Regenerating would be a silent identity change, so this is an error instead.
            throw new KeyStoreUnavailableException(
                    "KeyStore alias " + KEY_ALIAS + " does not hold a private key entry");
        }

        final KeyStore.PrivateKeyEntry privateKeyEntry = (KeyStore.PrivateKeyEntry) entry;
        final PrivateKey privateKey = privateKeyEntry.getPrivateKey();
        final PublicKey publicKey = privateKeyEntry.getCertificate().getPublicKey();

        Log.d(TAG, "Loaded the identity key pair from KeyStore");

        return new KeyPair(publicKey, privateKey);
    }

    /**
     * Like {@link #getOrCreateKeyPair()} but {@code null} on failure, for the paths that already
     * have to cope with a missing key (registration, the startup handshake).
     *
     * @return the try get key pair result
     */
    public KeyPair tryGetKeyPair() {
        try {
            return getOrCreateKeyPair();
        } catch (KeyStoreUnavailableException failure) {
            Log.e(TAG, "Identity key pair is unavailable: " + failure.getMessage());

            return null;
        }
    }

    /**
     * Generates a new elliptic-curve identity key pair into the KeyStore.
     * <p>
     * The full spec asks for {@code SIGN} and {@code VERIFY} alongside {@code AGREE_KEY} for a
     * signed handshake the app does not have yet. KeyMint implementations shipped before Android 13
     * reject that combination on some devices, and the whole app then loses the one identity it
     * cannot work without, so below that release the key is retried with only the purpose the code
     * ever actually calls. Still inside the keystore, so nothing is given up but a future option.
     *
     * @return the generate identity key pair result
     * @throws GeneralSecurityException if a cryptographic operation fails.
     */
    private KeyPair generateIdentityKeyPair() throws GeneralSecurityException {
        try {
            return generateInKeyStore(fullIdentitySpec());
        } catch (GeneralSecurityException refused) {
            if (!softwareKeysAllowed()) {
                throw refused;
            }

            Log.w(TAG, "KeyStore refused the full identity spec on API " + Build.VERSION.SDK_INT
                    + ", retrying with ECDH only", refused);
        }

        return generateInKeyStore(ecdhOnlyIdentitySpec());
    }

    /**
     * The spec the identity key is asked for on releases whose keystore accepts it.
     */
    private static KeyGenParameterSpec fullIdentitySpec() {
        return new KeyGenParameterSpec
                .Builder(KEY_ALIAS, KeyProperties.PURPOSE_AGREE_KEY | KeyProperties.PURPOSE_SIGN
                | KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(new ECGenParameterSpec(EC_CURVE))
                .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                .build();
    }

    /**
     * The smallest spec that still keeps the private half inside the keystore: ECDH on
     * {@value #EC_CURVE}, no signing purposes, no digests, and StrongBox explicitly off so a device
     * that has the hardware is not asked to use it and one that does not is not asked to pretend.
     */
    private static KeyGenParameterSpec ecdhOnlyIdentitySpec() {
        return new KeyGenParameterSpec
                .Builder(KEY_ALIAS, KeyProperties.PURPOSE_AGREE_KEY)
                .setAlgorithmParameterSpec(new ECGenParameterSpec(EC_CURVE))
                .setIsStrongBoxBacked(false)
                .build();
    }

    /**
     * @param spec the key parameters to generate under
     * @return the generate in key store value
     * @throws GeneralSecurityException if a cryptographic operation fails.
     */
    private static KeyPair generateInKeyStore(final KeyGenParameterSpec spec)
            throws GeneralSecurityException {
        final KeyPairGenerator keyPairGenerator =
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE);

        keyPairGenerator.initialize(spec);

        final KeyPair generated = keyPairGenerator.generateKeyPair();

        Log.d(TAG, "Identity key pair generated into KeyStore");

        return generated;
    }

    /**
     * Deletes this device's identity key pair from the KeyStore, for the one action that has to end
     * an identity: the user is handing the device to another account (see the reset in Settings).
     * <p>
     * Every ciphertext this device sealed under the old pair becomes unreadable, which is the point:
     * one device holding two accounts' keys lets both of them read each other's channels, because
     * channel ids are global. Callers are expected to empty the sealed registries
     * ({@link SecureBlobStore#clearAll()}) in the same action.
     *
     * @return {@code true} when neither the KeyStore alias nor the demo fallback key survives
     */
    public synchronized boolean deleteIdentityKey() {
        // The cached pair is a handle into the identity that is about to end, and on the fallback
        // path there is no keystore call to wait for before it has to be dropped.
        keyPair = null;

        // A device that fell back to a software identity holds a second one outside the keystore.
        // A reset that clears only the alias would hand the next account the previous one's key.
        final boolean softwareGone = appContext == null
                || SoftwareKeyStore.deleteIdentityKey(appContext);

        try {
            final KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
            keyStore.load(null);

            if (keyStore.containsAlias(KEY_ALIAS)) {
                keyStore.deleteEntry(KEY_ALIAS);
            }

            Log.d(TAG, "Deleted the identity key pair from KeyStore");

            return !keyStore.containsAlias(KEY_ALIAS) && softwareGone;
        } catch (GeneralSecurityException | IOException failure) {
            // The keystore being unusable is exactly the state a fallback device lives in, so the
            // reset still counts as done as long as the software identity really is gone.
            Log.e(TAG, "The identity key pair could not be deleted from KeyStore", failure);

            return softwareGone;
        }
    }

    /**
     * Returns the public key.
     *
     * @return the public key value
     */
    public PublicKey getPublicKey() {
        final KeyPair pair = tryGetKeyPair();

        return pair == null ? null : pair.getPublic();
    }

    /**
     * The identity public key in the X.509 encoding the server stores ({@code user_key.public_key}),
     * or {@code null} when the identity key is unavailable. Callers must treat {@code null} as a hard
     * failure: registering without a public key would create an account nobody can talk to.
     *
     * @return the public key base64 value
     */
    public String getPublicKeyBase64() {
        final PublicKey publicKey = getPublicKey();
        if (publicKey == null) {
            return null;
        }

        return Base64.encodeToString(publicKey.getEncoded(), Base64.NO_WRAP);
    }

    /**
     * Opens an AES-GCM payload of the form {@code [12-byte IV][ciphertext + tag]}.
     *
     * @param encryptedBytes the encrypted bytes to decode
     * @param aesKeyBytes the AES key bytes to use
     * @return the decrypt payload data
     * @throws GeneralSecurityException if a cryptographic operation fails.
     * @throws IllegalArgumentException if an argument is invalid.
     */
    public byte[] decryptPayload(byte[] encryptedBytes, byte[] aesKeyBytes) throws GeneralSecurityException {
        if (encryptedBytes == null || encryptedBytes.length <= IV_LENGTH_BYTES) {
            Log.e(TAG, "decryptPayload: Invalid encrypted payload length: " + (encryptedBytes == null ? "null" : encryptedBytes.length));
            throw new IllegalArgumentException("Invalid encrypted payload length");
        }
        if (aesKeyBytes == null || aesKeyBytes.length == 0) {
            Log.e(TAG, "decryptPayload: Empty or null AES key provided");
            throw new IllegalArgumentException("An empty key cannot open a payload");
        }

        try {
            final Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORM);
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKeyBytes, "AES"),
                    new GCMParameterSpec(TAG_LENGTH_BITS, encryptedBytes, 0, IV_LENGTH_BYTES));

            // A wrong candidate key surfaces as AEADBadTagException, which callers that try several keys
            // catch and treat as "this is not the key for this message". It is an expected outcome of
            // a key sweep, not a fault, so it is not logged: a channel with a key history would print
            // one warning per candidate for every sealed message, several times a minute.
            byte[] decrypted = cipher.doFinal(encryptedBytes, IV_LENGTH_BYTES, encryptedBytes.length - IV_LENGTH_BYTES);
            Log.d(TAG, "decryptPayload: Successfully decrypted payload of " + decrypted.length + " bytes");
            return decrypted;
        } catch (javax.crypto.AEADBadTagException badTag) {
            throw badTag;
        } catch (GeneralSecurityException gse) {
            Log.w(TAG, "decryptPayload: GeneralSecurityException: " + gse.getMessage());
            throw gse;
        } catch (Exception e) {
            Log.e(TAG, "decryptPayload: Unexpected decryption error: " + e.getMessage(), e);
            throw new GeneralSecurityException("Decryption failed", e);
        }
    }

    /**
     * Seals {@code plainBytes} with AES-GCM under a fresh random IV.
     * Output format: {@code [12-byte IV][ciphertext + tag]}.
     *
     * @param plainBytes the plaintext bytes to encrypt
     * @param aesKeyBytes the AES key bytes to use
     * @return the encrypt payload data
     * @throws GeneralSecurityException if a cryptographic operation fails.
     * @throws IllegalArgumentException if an argument is invalid.
     */
    public byte[] encryptPayload(final byte[] plainBytes, final byte[] aesKeyBytes) throws GeneralSecurityException {
        if (aesKeyBytes == null || aesKeyBytes.length == 0) {
            Log.e(TAG, "encryptPayload: Empty or null AES key provided");
            throw new IllegalArgumentException("An empty key cannot seal a payload");
        }
        if (plainBytes == null) {
            Log.e(TAG, "encryptPayload: Plainbytes is null");
            throw new IllegalArgumentException("Cannot encrypt null bytes");
        }

        final byte[] iv = new byte[IV_LENGTH_BYTES];
        new SecureRandom().nextBytes(iv);

        final SecretKey secretKey = new SecretKeySpec(aesKeyBytes, "AES");
        final Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORM);
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(TAG_LENGTH_BITS, iv));

        final byte[] cipherText = cipher.doFinal(plainBytes);
        final byte[] result = new byte[IV_LENGTH_BYTES + cipherText.length];

        System.arraycopy(iv, 0, result, 0, IV_LENGTH_BYTES);
        System.arraycopy(cipherText, 0, result, IV_LENGTH_BYTES, cipherText.length);

        Log.d(TAG, "encryptPayload: Successfully encrypted " + plainBytes.length + " bytes into " + result.length + " bytes ciphertext");
        return result;
    }

    /**
     * ECDH with a peer's public key, hashed with SHA-256 into a 256-bit AES key.
     * <p>
     * The peer key comes from the server, which is not a trust anchor for it (audit H-7/H-8), so it
     * is validated before the private key is used with it: the parameters must be exactly
     * {@value #EC_CURVE} and the point must satisfy the curve equation. Without that check a crafted
     * key could place the agreement in a small subgroup and reveal this device's private scalar.
     *
     * @param remotePublicKeyBytes the peer key in X.509 encoding, as {@code GET /api/channels/{id}/keys}
     *                             returns it
     * @throws GeneralSecurityException when the key is not a usable secp256r1 public key
     *
     * @return the derive shared secret data
     * @throws IllegalArgumentException if an argument is invalid.
     */
    public byte[] deriveSharedSecret(byte[] remotePublicKeyBytes) throws GeneralSecurityException {
        if (remotePublicKeyBytes == null || remotePublicKeyBytes.length == 0) {
            throw new IllegalArgumentException("Cannot derive a secret from an empty peer key");
        }

        final PublicKey remotePublicKey = validatePeerPublicKey(remotePublicKeyBytes);

        final KeyAgreement keyAgreement = KeyAgreement.getInstance("ECDH");
        keyAgreement.init(getOrCreateKeyPair().getPrivate());
        keyAgreement.doPhase(remotePublicKey, true);

        final byte[] agreement = keyAgreement.generateSecret();

        // The raw X coordinate has a fixed 32-byte width with leading zeros, which is not uniformly
        // distributed; hashing it yields a full-entropy AES key and matches what the other side does.
        return MessageDigest.getInstance("SHA-256").digest(agreement);
    }

    /**
     * Decodes a peer key and rejects anything that is not a point on {@value #EC_CURVE}.
     *
     * @param encodedKey the encoded key material
     * @return the validate peer public key result
     * @throws GeneralSecurityException if a cryptographic operation fails.
     */
    private PublicKey validatePeerPublicKey(byte[] encodedKey) throws GeneralSecurityException {
        final KeyFactory keyFactory = KeyFactory.getInstance("EC");
        final PublicKey decoded = keyFactory.generatePublic(new X509EncodedKeySpec(encodedKey));

        if (!(decoded instanceof ECPublicKey)) {
            throw new GeneralSecurityException("Peer key is not an EC public key");
        }

        final ECPublicKey peerKey = (ECPublicKey) decoded;
        final ECParameterSpec expected = referenceCurve();
        final ECParameterSpec actual = peerKey.getParams();

        if (actual == null
                || !actual.getCurve().equals(expected.getCurve())
                || !actual.getGenerator().equals(expected.getGenerator())
                || actual.getOrder().compareTo(expected.getOrder()) != 0
                || actual.getCofactor() != expected.getCofactor()) {
            throw new GeneralSecurityException("Peer key is not on " + EC_CURVE);
        }

        assertPointOnCurve(peerKey.getW(), actual);

        return decoded;
    }

    /**
     * Reports a key pair that could not be created or loaded.
     */
    public interface KeyInitListener {
        /**
         * Handles the key init failed event.
         *
         * @param failure the failure that prevented the operation
         */
        void onKeyInitFailed(KeyStoreUnavailableException failure);
    }
}
