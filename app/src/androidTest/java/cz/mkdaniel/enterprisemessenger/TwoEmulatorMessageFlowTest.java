package cz.mkdaniel.enterprisemessenger;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Two-emulator tests for exchanging ordinary channel messages.
 */
@RunWith(AndroidJUnit4.class)
@LargeTest
public class TwoEmulatorMessageFlowTest extends BaseInstrumentedTest {

    /**
     * Verifies that a sender's message appears on the receiver emulator.
     */
    @Test
    public void twoEmulatorMessageFlow() {
        loginIfNeeded();

        String role = requiredArg("role");
        String runId = requiredArg("runId");
        String readyMessage = "E2E receiver ready " + runId;
        String message = "E2E message " + runId;
        openTestChannel();

        if ("sender".equals(role)) {
            waitForMessage(readyMessage);
            sendMessage(message);
            waitForMessage(message);
        } else if ("receiver".equals(role)) {
            sendMessage(readyMessage);
            waitForMessage(readyMessage);
            waitForMessage(message);
        } else {
            throw new AssertionError("role must be 'sender' or 'receiver', got: " + role);
        }
    }
}
