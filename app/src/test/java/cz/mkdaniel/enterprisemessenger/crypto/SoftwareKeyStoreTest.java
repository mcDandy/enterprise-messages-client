package cz.mkdaniel.enterprisemessenger.crypto;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;

import javax.crypto.SecretKey;

/**
 * The demo escape hatch below Android 13: the keys it writes must survive a restart, stay stable
 * across calls, and still be usable by the sealing code that was written for keystore handles.
 */
@RunWith(RobolectricTestRunner.class)
public class SoftwareKeyStoreTest {

    private static final byte[] SECRET =
            "channel key material".getBytes(StandardCharsets.UTF_8);

    private Context context;

    /**
     * Prepares the test fixture.
     */
    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
    }

    /**
     * The identity pair is generated once and reloaded byte-identically afterwards: a peer that
     * learned the public key once must keep being able to derive a secret with this device.
     *
     * @throws Exception if a cryptographic operation fails.
     */
    @Test
    public void identityKeyPairIsGeneratedOnceAndReloadedIdentically() throws Exception {
        final KeyPair first = SoftwareKeyStore.identityKeyPair(context, "secp256r1");
        final KeyPair second = SoftwareKeyStore.identityKeyPair(context, "secp256r1");

        assertArrayEquals(first.getPublic().getEncoded(), second.getPublic().getEncoded());
        assertArrayEquals(first.getPrivate().getEncoded(), second.getPrivate().getEncoded());
        assertEquals("EC", second.getPublic().getAlgorithm());
    }

    /**
     * The reloaded pair must still be a usable secp256r1 public key, because {@code CryptoManager}
     * runs every peer key - including this device's own, once a peer echoes it back - through the
     * curve check in {@code validatePeerPublicKey}.
     *
     * @throws Exception if a cryptographic operation fails.
     */
    @Test
    public void reloadedIdentityKeyIsStillAnEcKey() throws Exception {
        SoftwareKeyStore.identityKeyPair(context, "secp256r1");

        final KeyPair reloaded = SoftwareKeyStore.identityKeyPair(context, "secp256r1");

        assertTrue(reloaded.getPublic() instanceof ECPublicKey);
        assertEquals(256, ((ECPublicKey) reloaded.getPublic()).getParams().getOrder()
                .bitLength());
    }

    /**
     * Deleting the identity has to end it: the next call generates a different pair, otherwise a
     * device reset in Settings would silently hand the next account the previous one's key.
     *
     * @throws Exception if a cryptographic operation fails.
     */
    @Test
    public void deletingIdentityKeyForcesANewIdentity() throws Exception {
        final KeyPair before = SoftwareKeyStore.identityKeyPair(context, "secp256r1");

        assertTrue(SoftwareKeyStore.deleteIdentityKey(context));

        final KeyPair after = SoftwareKeyStore.identityKeyPair(context, "secp256r1");

        assertFalse(Arrays.equals(before.getPublic().getEncoded(), after.getPublic().getEncoded()));
    }

    /**
     * Deleting on a device that never fell back is not a failure - there is simply nothing to remove.
     */
    @Test
    public void deletingAbsentIdentityKeySucceeds() {
        assertTrue(SoftwareKeyStore.deleteIdentityKey(context));
    }

    /**
     * The master key is AES-256 and stable, so blobs sealed before a restart still open afterwards.
     *
     * @throws Exception if a cryptographic operation fails.
     */
    @Test
    public void masterKeyIsAes256AndStable() throws Exception {
        final SecretKey first = SoftwareKeyStore.masterKey(context);
        final SecretKey second = SoftwareKeyStore.masterKey(context);

        assertEquals("AES", first.getAlgorithm());
        assertEquals(32, first.getEncoded().length);
        assertArrayEquals(first.getEncoded(), second.getEncoded());
    }

    /**
     * The regression this whole fallback hinges on: {@link SecureBlobStore} seals with
     * {@code Cipher.init(ENCRYPT_MODE, key)} and reads the nonce back from {@code getIV()}, because
     * a KeyStore key forbids caller-supplied IVs. A software {@code SecretKeySpec} has to answer the
     * same call with a fresh nonce, or every write through the fallback would fail.
     *
     * @throws Exception if a cryptographic operation fails.
     */
    @Test
    public void softwareMasterKeySealsThroughTheExistingBlobStore() throws Exception {
        final FakeKeyValueSink sink = new FakeKeyValueSink();
        final SecureBlobStore store = new SecureBlobStore(sink, () -> {
            try {
                return SoftwareKeyStore.masterKey(context);
            } catch (IOException failure) {
                throw new GeneralSecurityException(failure);
            }
        });

        assertTrue(store.isAvailable());

        store.put("channel_key", SECRET);
        assertArrayEquals(SECRET, store.load("channel_key"));

        // Sealing the same slot twice has to mint a fresh nonce: a software key, unlike a KeyStore
        // key, would accept a caller-chosen one, and GCM loses confidentiality and integrity both
        // to a repeated nonce. The blobs, not the plaintexts, are what has to differ.
        final String firstBlob = sink.getString("channel_key");
        store.put("channel_key", SECRET);

        assertNotEquals(firstBlob, sink.getString("channel_key"));
        assertArrayEquals(SECRET, store.load("channel_key"));

        final byte[] rotated = "rotated".getBytes(StandardCharsets.UTF_8);
        store.put("channel_key", rotated);
        assertArrayEquals(rotated, store.load("channel_key"));
    }
}
