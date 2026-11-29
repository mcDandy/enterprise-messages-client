package cz.mkdaniel.enterprisemessenger;

import android.os.SystemClock;

import androidx.test.espresso.NoMatchingRootException;
import androidx.test.espresso.NoMatchingViewException;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import cz.mkdaniel.enterprisemessenger.net.ServerConnectionManager;
import cz.mkdaniel.enterprisemessenger.ui.transform.Room;
import cz.mkdaniel.enterprisemessenger.ui.transform.ServerViewItem;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.longClick;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withHint;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static androidx.test.espresso.matcher.ViewMatchers.isRoot;

/**
 * Two-emulator verification of channel-key rotation after membership changes.
 */
@RunWith(AndroidJUnit4.class)
@LargeTest
public class ChannelKeyRotationTest extends BaseInstrumentedTest {
    private static final long POST_REMOVAL_WAIT_MS = 30_000L;

    private String role;
    private String serverName;
    private String channelName;

    /**
     * Verifies that an added member can read messages, then cannot read messages after removal.
     *
     * <p>The administrator and member use separate emulator runs with the same {@code runId}.
     * The administrator creates a dedicated server and channel, adds the member, sends a post-add
     * marker, waits for the member's receipt, removes the member, and sends a post-removal marker.
     * The member waits for the post-add marker and confirms the post-removal marker is not decrypted.
     * The administrator removes the test channel and server after both sides finish.</p>
     */
    @Test
    public void channelKeyRotationAfterAddAndRemove() {
        loginIfNeeded();

        role = requiredArg("role");
        String runId = requiredArg("runId");
        serverName = "key-rotation-server-" + runId;
        channelName = "key-rotation-channel-" + runId;
        String postAddMarker = "key-rotation-added-" + runId;
        String memberReceiptMarker = "key-rotation-member-read-" + runId;
        String postRemovalMarker = "key-rotation-removed-" + runId;
        String memberUserId = "";

        if ("administrator".equals(role)) {
            memberUserId = requiredArg("memberUserId");
            createTestServerAndChannel(memberUserId);
        } else if (!"member".equals(role)) {
            throw new AssertionError(
                    "role must be 'administrator' or 'member', got: " + role);
        }

        if ("administrator".equals(role)) {
            System.out.println("Opening channel in rooms: " + channelName);
            openRotationChannelInRooms();
            sendMessage(postAddMarker);
            waitForMessage(postAddMarker);
            waitForMessage(memberReceiptMarker);

            pressBack();
            openChannelMemberDialog();
            onView(withText(R.string.action_remove_channel_member)).perform(click());
            onView(withText("User ID: " + memberUserId)).perform(click());
            onView(withText(R.string.action_remove)).perform(click());
            waitForChannelMember(memberUserId, false);

            openRotationChannelInRooms();
            sendMessage(postRemovalMarker);
            waitForMessage(postRemovalMarker);
            SystemClock.sleep(POST_REMOVAL_WAIT_MS + 5_000L);
        } else {
            waitForTextInRecyclerView(R.id.recyclerview_transform, serverName);
            openRotationTestServer();
            waitForTextInRecyclerView(R.id.recyclerview_rooms, channelName);
            openRotationChannelInRooms();

            waitForMessage(postAddMarker);
            sendMessage(memberReceiptMarker);
            waitForMessage(memberReceiptMarker);

            SystemClock.sleep(POST_REMOVAL_WAIT_MS);
            onView(withText(postRemovalMarker)).check(doesNotExist());
        }
    }

    @After
    public void removeTestServerAndChannel() {
        if (!"administrator".equals(role) || serverName == null) {
            return;
        }

        try {
            dismissOpenDialogs();
            if (isViewDisplayed(R.id.recyclerview_messages)) {
                pressBack();
            }
            if (isViewDisplayed(R.id.recyclerview_rooms)) {
                if (recyclerContainsText(R.id.recyclerview_rooms, channelName)) {
                    onView(withText(channelName)).perform(longClick());
                    onView(withText(R.string.action_delete)).perform(click());
                    onView(withText(R.string.action_delete)).perform(click());
                    waitForTextRemovedFromRecyclerView(R.id.recyclerview_rooms, channelName);
                }
                pressBack();
            }
        } finally {
            navigateToServerList();

            if (recyclerContainsText(R.id.recyclerview_transform, serverName)) {
                onView(withText(serverName)).perform(longClick());
                onView(withText(R.string.action_delete)).perform(click());
                onView(withText(R.string.action_delete)).perform(click());
                waitForTextRemovedFromRecyclerView(R.id.recyclerview_transform, serverName);
            }
        }
    }

    private void createTestServerAndChannel(String memberUserId) {
        onView(withId(R.id.fab_add_server)).perform(click());
        replaceInto(R.id.edittext_name, serverName);
        onView(withText(R.string.action_add)).perform(click());
        waitForTextInRecyclerView(R.id.recyclerview_transform, serverName);

        openRotationTestServer();
        onView(withId(R.id.fab_add_channel)).check(matches(isDisplayed()));
        onView(withId(R.id.fab_add_channel)).perform(click());
        replaceInto(R.id.edittext_name, channelName);
        onView(withText(R.string.action_add)).perform(click());
        waitForTextInRecyclerView(R.id.recyclerview_rooms, channelName);

        openChannelMemberDialog();
        onView(withText(R.string.action_add_channel_member)).perform(click());
        onView(withHint(R.string.hint_member_user_id))
                .perform(click(), replaceText(memberUserId), closeSoftKeyboard());
        onView(withText(R.string.action_add)).perform(click());
        waitForChannelMember(memberUserId, true);
    }

    private void openRotationTestServer() {
        onView(withId(R.id.recyclerview_transform))
                .perform(androidx.test.espresso.contrib.RecyclerViewActions.actionOnItem(
                        hasDescendant(withText(serverName)), click()));
        onView(withId(R.id.toolbar))
                .check(matches(hasDescendant(withText(serverName))));
    }

    private void openRotationChannelInRooms() {
        onView(withId(R.id.toolbar))
                .check(matches(hasDescendant(withText(serverName))));
        waitForTextInRecyclerView(R.id.recyclerview_rooms, channelName);
        onView(withId(R.id.recyclerview_rooms))
                .perform(androidx.test.espresso.contrib.RecyclerViewActions.actionOnItem(
                        hasDescendant(withText(channelName)), click()));
        waitForViewDisplayed(R.id.recyclerview_messages);
        onView(withId(R.id.toolbar))
                .check(matches(hasDescendant(withText(channelName))));
        waitForWebSocketConnection();
    }

    private void waitForWebSocketConnection() {
        ServerConnectionManager manager = ServerConnectionManager.getInstance(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        long deadline = SystemClock.elapsedRealtime() + 30_000L;

        while (!manager.isConnected() && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(250L);
        }
        if (!manager.isConnected()) {
            throw new AssertionError("WebSocket did not connect before the test message was sent");
        }
    }

    private void waitForTextInRecyclerView(int recyclerViewId, String text) {
        long deadline = SystemClock.elapsedRealtime() + 30_000L;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (recyclerContainsText(recyclerViewId, text)) {
                return;
            }
            SystemClock.sleep(250L);
        }
        onView(withId(recyclerViewId)).check(matches(hasDescendant(withText(text))));
    }

    private void waitForChannelMember(String memberUserId, boolean expectedPresent) {
        final long expectedUserId;
        try {
            expectedUserId = Long.parseLong(memberUserId);
        } catch (NumberFormatException invalidUserId) {
            throw new AssertionError("Invalid member user ID: " + memberUserId, invalidUserId);
        }

        ServerConnectionManager manager = ServerConnectionManager.getInstance(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        CountDownLatch completed = new CountDownLatch(1);
        AtomicBoolean memberFound = new AtomicBoolean();
        AtomicReference<String> failure = new AtomicReference<>();

        manager.fetchServers(new ServerConnectionManager.Callback<>() {
            @Override
            public void onResult(List<ServerViewItem> servers) {
                ServerViewItem testServer = null;
                for (ServerViewItem server : servers) {
                    if (serverName.equals(server.getText())) {
                        testServer = server;
                        break;
                    }
                }
                if (testServer == null) {
                    failure.set("Created test server was not returned by the server list");
                    completed.countDown();
                    return;
                }

                manager.fetchChannels(testServer.getServerId(),
                        new ServerConnectionManager.Callback<>() {
                            @Override
                            public void onResult(List<Room> channels) {
                                Room testChannel = null;
                                for (Room channel : channels) {
                                    if (channelName.equals(channel.getName())) {
                                        testChannel = channel;
                                        break;
                                    }
                                }
                                if (testChannel == null) {
                                    failure.set("Created test channel was not returned by the channel list");
                                    completed.countDown();
                                    return;
                                }

                                manager.fetchChannelMembers(
                                        ServerConnectionManager.parseChannelId(testChannel.getId()),
                                        new ServerConnectionManager.Callback<>() {
                                            @Override
                                            public void onResult(JSONArray members) {
                                                for (int i = 0; i < members.length(); i++) {
                                                    JSONObject member = members.optJSONObject(i);
                                                    if (member != null
                                                            && member.optLong("userId", -1L)
                                                            == expectedUserId) {
                                                        memberFound.set(true);
                                                        break;
                                                    }
                                                }
                                                completed.countDown();
                                            }

                                            @Override
                                            public void onFailure(String error) {
                                                failure.set("Could not verify channel membership: " + error);
                                                completed.countDown();
                                            }
                                        });
                            }

                            @Override
                            public void onFailure(String error) {
                                failure.set("Could not fetch test channel: " + error);
                                completed.countDown();
                            }
                        });
            }

            @Override
            public void onFailure(String error) {
                failure.set("Could not fetch test server: " + error);
                completed.countDown();
            }
        });

        try {
            if (!completed.await(30, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting to verify channel membership");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while verifying channel membership", interrupted);
        }

        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        if (memberFound.get() != expectedPresent) {
            throw new AssertionError(
                    expectedPresent
                            ? "User " + expectedUserId + " was not added to channel " + channelName
                            : "User " + expectedUserId + " was not removed from channel " + channelName);
        }
    }

    private void waitForTextRemovedFromRecyclerView(int recyclerViewId, String text) {
        long deadline = SystemClock.elapsedRealtime() + 30_000L;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!recyclerContainsText(recyclerViewId, text)) {
                return;
            }
            SystemClock.sleep(250L);
        }
        if (recyclerContainsText(recyclerViewId, text)) {
            throw new AssertionError("Test data still appears in RecyclerView: " + text);
        }
    }

    private boolean recyclerContainsText(int recyclerViewId, String text) {
        try {
            onView(withId(recyclerViewId)).check(matches(hasDescendant(withText(text))));
            return true;
        } catch (NoMatchingViewException | AssertionError absent) {
            return false;
        }
    }

    private void navigateToServerList() {
        for (int presses = 0; presses < 4; presses++) {
            if (isDialogVisible()) {
                pressBack();
            } else if (isViewDisplayed(R.id.recyclerview_transform)) {
                return;
            } else {
                pressBack();
            }
        }
        if (!isViewDisplayed(R.id.recyclerview_transform)) {
            throw new AssertionError("Could not return to the server list to clean up test data");
        }
    }

    private void dismissOpenDialogs() {
        for (int presses = 0; presses < 4 && isDialogVisible(); presses++) {
            pressBack();
        }
    }

    private boolean isDialogVisible() {
        try {
            onView(isRoot()).inRoot(isDialog()).check(matches(isDisplayed()));
            return true;
        } catch (NoMatchingRootException | NoMatchingViewException | AssertionError noDialog) {
            return false;
        }
    }

    /**
     * Opens the configured channel's administrator options from the rooms screen.
     */
    private void openChannelMemberDialog() {
        onView(withText(channelName)).perform(longClick());
    }
}
