package cz.mkdaniel.enterprisemessenger.crypto;

import android.content.Context;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Log;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/**
 * The master key is an AES-256-GCM key generated inside {@code AndroidKeyStore} on first use and
 * loaded from there ever after. Its bytes never leave the keystore: every {@code Cipher} this app
 * uses for at-rest sealing is initialised with the {@link SecretKey} handle the keystore hands out.
 * <p>
 * No user authentication is required, deliberately: the sealed JWT has to be readable when the app
 * reconnects from the background, and the chat keys have to be usable right after a reboot.
 * Biometric gating is a product decision that can be added later through
 * {@link KeyGenParameterSpec.Builder#setUserAuthenticationRequired(boolean)}; it would make every
 * sealed secret unreadable until the user unlocks the device.
 * <p>
 * Constructed with a {@link Context} on Android, where a keystore that refuses this key below
 * Android 13 is answered with a {@link SoftwareKeyStore} key so the app stays usable for a demo.
 * The no-argument constructor has no such escape hatch and is what the instrumented tests use.
 */
public class AndroidKeyStoreMasterKey implements MasterKeyProvider {

    /**
     * Alias of the app's master key. Renaming it orphans every sealed blob the app has written.
     */
    public static final String MASTER_KEY_ALIAS = "EnterpriseMessenger_Master_Key";
    private static final String TAG = "AndroidKeyStoreMasterKey";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";

    /**
     * {@code null} whenever the provider must stay keystore-only: no context was given, or the code
     * runs in a JVM test where there is nowhere to keep a software key.
     */
    private final Context appContext;

    /**
     * A keystore-only provider: a keystore that refuses the key is reported, never worked around.
     */
    public AndroidKeyStoreMasterKey() {
        this(null);
    }

    /**
     * @param context the Android context used to reach the demo fallback, or {@code null} to keep
     *                this provider keystore-only
     */
    public AndroidKeyStoreMasterKey(final Context context) {
        this.appContext = context == null ? null : context.getApplicationContext();
    }

    /**
     * Returns the master key used by this provider.
     *
     * @return the master key result
     * @throws GeneralSecurityException if a cryptographic operation fails.
     */
    @Override
    public SecretKey masterKey() throws GeneralSecurityException {
        try {
            return masterKeyFromKeyStore();
        } catch (GeneralSecurityException failure) {
            if (appContext == null || !SoftwareKeyStore.allowed()) {
                throw new KeyStoreUnavailableException("Master key is unavailable", failure);
            }

            Log.w(TAG, "AndroidKeyStore cannot serve the master key on API " + Build.VERSION.SDK_INT
                    + ", falling back to a software key", failure);

            try {
                return SoftwareKeyStore.masterKey(appContext);
            } catch (IOException softwareFailure) {
                throw new KeyStoreUnavailableException(
                        "Master key is unavailable, even as a software key", softwareFailure);
            }
        }
    }

    /**
     * @return the master key from key store value
     * @throws GeneralSecurityException if a cryptographic operation fails, including a keystore that
     *                                  cannot be loaded
     */
    private SecretKey masterKeyFromKeyStore() throws GeneralSecurityException {
        final KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);

        try {
            keyStore.load(null);
        } catch (IOException ioException) {
            throw new GeneralSecurityException("AndroidKeyStore could not be loaded", ioException);
        }

        final KeyStore.Entry existing = keyStore.getEntry(MASTER_KEY_ALIAS, null);
        if (existing instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) existing).getSecretKey();
        }

        Log.d(TAG, "No master key in KeyStore, generating one");

        final KeyGenerator generator =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);

        // StrongBox is named explicitly rather than left to the platform default: it is optional
        // hardware, and a device that has it must not be allowed to make the app's master key
        // unavailable on the devices that do not.
        generator.init(new KeyGenParameterSpec
                .Builder(MASTER_KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setIsStrongBoxBacked(false)
                .build());

        return generator.generateKey();
    }
}
