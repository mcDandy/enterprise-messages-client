package cz.mkdaniel.enterprisemessenger;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests message composition and display in a channel.
 */
@RunWith(AndroidJUnit4.class)
@LargeTest
public class MessagingInstrumentedTest extends BaseInstrumentedTest {

    /**
     * Sends a unique message to the first channel and checks that it appears.
     */
    @Test
    public void send_message_success() {
        loginIfNeeded();
        openFirstServer();
        openFirstChannel();

        String message = "Instrumented message " + System.currentTimeMillis();
        sendMessage(message);
        waitForMessage(message);
    }
}
