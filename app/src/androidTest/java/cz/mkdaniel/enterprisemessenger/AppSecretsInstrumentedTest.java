package cz.mkdaniel.enterprisemessenger;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import cz.mkdaniel.enterprisemessenger.crypto.AppSecrets;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

/**
 * Verifies the app-wide sealed-secret components are assembled as a single shared instance.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AppSecretsInstrumentedTest {

    @Test
    public void applicationContextReusesTheSharedSecretComponents() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppSecrets secrets = AppSecrets.getInstance(context);
        AppSecrets fromApplicationContext =
                AppSecrets.getInstance(context.getApplicationContext());

        assertSame(secrets, fromApplicationContext);
        assertSame(secrets.blobs(), fromApplicationContext.blobs());
        assertSame(secrets.channelKeys(), fromApplicationContext.channelKeys());
        assertSame(secrets.peerSecrets(), fromApplicationContext.peerSecrets());
        assertNotNull(secrets.keyBackup());
    }
}
