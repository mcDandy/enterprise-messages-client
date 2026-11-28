package cz.mkdaniel.enterprisemessenger;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.security.GeneralSecurityException;
import java.security.KeyPair;

import cz.mkdaniel.enterprisemessenger.crypto.CryptoManager;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * Verifies ECDH identity-key operations against the Android KeyStore on a device.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class CryptoManagerKeyAgreementInstrumentedTest {

    @Test
    public void derivesStableSecretFromAValidPeerPublicKey() throws Exception {
        CryptoManager crypto = CryptoManager.getInstance(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        KeyPair identity = crypto.getOrCreateKeyPair();

        byte[] first = crypto.deriveSharedSecret(identity.getPublic().getEncoded());
        byte[] second = crypto.deriveSharedSecret(identity.getPublic().getEncoded());

        assertEquals(32, first.length);
        assertArrayEquals(first, second);
    }

    @Test
    public void rejectsEmptyAndMalformedPeerPublicKeys() throws Exception {
        CryptoManager crypto = CryptoManager.getInstance(
                InstrumentationRegistry.getInstrumentation().getTargetContext());

        try {
            crypto.deriveSharedSecret(null);
            fail("null peer keys must be rejected");
        } catch (IllegalArgumentException expected) {
            // Expected validation failure.
        }

        try {
            crypto.deriveSharedSecret(new byte[0]);
            fail("empty peer keys must be rejected");
        } catch (IllegalArgumentException expected) {
            // Expected validation failure.
        }

        try {
            crypto.deriveSharedSecret(new byte[]{1, 2, 3});
            fail("malformed peer keys must be rejected");
        } catch (GeneralSecurityException expected) {
            // Expected key decoding failure.
        }
    }
}
