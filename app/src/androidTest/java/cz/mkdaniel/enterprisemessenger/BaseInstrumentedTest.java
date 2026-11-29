package cz.mkdaniel.enterprisemessenger;

import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.espresso.NoMatchingViewException;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.GrantPermissionRule;

import org.junit.Rule;
import org.junit.rules.ExternalResource;
import org.junit.rules.RuleChain;
import org.junit.rules.TestRule;

import cz.mkdaniel.enterprisemessenger.net.AccountStore;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.openActionBarOverflowOrOptionsMenu;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.typeText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

/**
 * Shared activity setup and Espresso helpers for instrumented app tests.
 */
public abstract class BaseInstrumentedTest {
    private static final long WAIT_TIMEOUT_MS = 30_000L;
    protected static final String DEFAULT_USERNAME = "android_user2";
    protected static final String DEFAULT_PASSWORD = "secret";

    @Rule
    public final TestRule appRule = RuleChain
            .outerRule(new ExternalResource() {
                @Override
                protected void before() {
                    if (Build.VERSION.SDK_INT >= 37) {
                        // Opening Messages requests this permission for the configured LAN server.
                        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                                .grantRuntimePermission(
                                        InstrumentationRegistry.getInstrumentation()
                                                .getTargetContext().getPackageName(),
                                        android.Manifest.permission.ACCESS_LOCAL_NETWORK);
                    }
                    new AccountStore(
                            InstrumentationRegistry.getInstrumentation().getTargetContext())
                            .clearSession();
                }
            })
            .around(GrantPermissionRule.grant(
                    android.Manifest.permission.POST_NOTIFICATIONS))
            .around(new ActivityScenarioRule<>(MainActivity.class));

    /**
     * Opens the server and channel configured by instrumentation arguments.
     */
    protected void openTestChannel() {
        waitForRecyclerViewItem(R.id.recyclerview_transform);
        onView(withText(requiredArg("serverName"))).perform(click());
        waitForRecyclerViewItem(R.id.recyclerview_rooms);
        openChannelInRooms();
    }

    /**
     * Opens the configured channel while the rooms list is displayed.
     */
    protected void openChannelInRooms() {
        waitForRecyclerViewItem(R.id.recyclerview_rooms);
        onView(withText(requiredArg("channelName"))).perform(click());
        onView(withId(R.id.recyclerview_messages)).check(matches(isDisplayed()));
    }

    /**
     * Opens the first server in the server list.
     */
    protected void openFirstServer() {
        waitForRecyclerViewItem(R.id.recyclerview_transform);
        onView(withId(R.id.recyclerview_transform))
                .perform(androidx.test.espresso.contrib.RecyclerViewActions
                        .actionOnItemAtPosition(0, click()));
    }

    /**
     * Opens the first channel in the current rooms list.
     */
    protected void openFirstChannel() {
        waitForRecyclerViewItem(R.id.recyclerview_rooms);
        onView(withId(R.id.recyclerview_rooms))
                .perform(androidx.test.espresso.contrib.RecyclerViewActions
                        .actionOnItemAtPosition(0, click()));
    }

    /**
     * Waits for a RecyclerView adapter to contain at least one item.
     *
     * @param recyclerViewId resource ID of the RecyclerView
     */
    protected void waitForRecyclerViewItem(int recyclerViewId) {
        long deadline = SystemClock.elapsedRealtime() + WAIT_TIMEOUT_MS;

        while (SystemClock.elapsedRealtime() < deadline) {
            if (recyclerViewHasItems(recyclerViewId)) {
                return;
            }
            SystemClock.sleep(250);
        }

        throw new AssertionError(
                "RecyclerView " + recyclerViewId + " has no items after waiting");
    }

    private boolean recyclerViewHasItems(int recyclerViewId) {
        try {
            onView(withId(recyclerViewId)).check((view, noViewFoundException) -> {
                if (noViewFoundException != null) {
                    throw noViewFoundException;
                }
                if (!(view instanceof RecyclerView)) {
                    throw new AssertionError("View is not a RecyclerView");
                }

                RecyclerView.Adapter<?> adapter = ((RecyclerView) view).getAdapter();
                if (adapter == null || adapter.getItemCount() == 0) {
                    throw new AssertionError("RecyclerView has no items yet");
                }
            });
            return true;
        } catch (NoMatchingViewException | AssertionError notReady) {
            return false;
        }
    }

    /**
     * Opens the activity overflow menu.
     */
    protected void openOptionsMenu() {
        openActionBarOverflowOrOptionsMenu(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
    }

    /**
     * Logs in when the app starts on the login screen.
     */
    protected void loginIfNeeded() {
        if (isViewDisplayed(R.id.button_login)) {
            replaceInto(R.id.edittext_username,
                    argumentOrDefault("username", DEFAULT_USERNAME));
            String password = argumentOrDefault("password", DEFAULT_PASSWORD);
            onView(withId(R.id.edittext_password))
                    .perform(replaceText(password))
                    .check(matches(withText(password)));
            onView(withId(R.id.button_login)).perform(click());
        }
        waitForViewDisplayed(R.id.recyclerview_transform);
    }

    /**
     * Waits for a view to become visible while asynchronous UI work completes.
     *
     * @param viewId resource ID of the view
     */
    protected void waitForViewDisplayed(int viewId) {
        long deadline = SystemClock.elapsedRealtime() + WAIT_TIMEOUT_MS;

        while (SystemClock.elapsedRealtime() < deadline) {
            if (isViewDisplayed(viewId)) {
                return;
            }
            SystemClock.sleep(250);
        }

        onView(withId(viewId)).check(matches(isDisplayed()));
    }

    /**
     * Sends text in the active message channel.
     *
     * @param message text to send
     */
    protected void sendMessage(String message) {
        replaceInto(R.id.edittext_message_input, message);
        onView(withId(R.id.button_send_message)).perform(click());
    }

    /**
     * Waits until text is visible or the test timeout is reached.
     *
     * @param message text that must become visible
     */
    protected void waitForMessage(String message) {
        long deadline = SystemClock.elapsedRealtime() + WAIT_TIMEOUT_MS;

        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                onView(withId(R.id.recyclerview_messages))
                        .check(matches(hasDescendant(withText(message))));
                return;
            } catch (NoMatchingViewException | AssertionError notVisibleYet) {
                SystemClock.sleep(250);
            }
        }

        onView(withId(R.id.recyclerview_messages))
                .check(matches(hasDescendant(withText(message))));
    }

    /**
     * Returns whether a view is currently displayed.
     *
     * @param viewId resource ID of the view
     * @return {@code true} when the view is displayed
     */
    protected boolean isViewDisplayed(int viewId) {
        try {
            onView(withId(viewId)).check(matches(isDisplayed()));
            return true;
        } catch (NoMatchingViewException | AssertionError notVisible) {
            return false;
        }
    }

    /**
     * Reads a required instrumentation argument.
     *
     * @param key argument name
     * @return trimmed argument value
     * @throws AssertionError if the argument is absent or blank
     */
    protected String requiredArg(String key) {
        Bundle arguments = InstrumentationRegistry.getArguments();
        String value = arguments.getString(key);
        if (value == null || value.trim().isEmpty()) {
            throw new AssertionError("Missing instrumentation argument: " + key);
        }
        return value.trim();
    }

    /**
     * Reads an instrumentation argument, using a local test default when it is absent.
     *
     * @param key argument name
     * @param defaultValue fallback value
     * @return trimmed argument value or the fallback
     */
    protected String argumentOrDefault(String key, String defaultValue) {
        String value = InstrumentationRegistry.getArguments().getString(key);
        return value == null || value.trim().isEmpty() ? defaultValue : value.trim();
    }

    /**
     * Replaces text in an edit control and closes the soft keyboard.
     *
     * @param viewId resource ID of the edit control
     * @param text replacement text
     */
    protected void replaceInto(int viewId, String text) {
        onView(withId(viewId)).perform(click(), replaceText(text), closeSoftKeyboard());
    }

    /**
     * Types text in an edit control and closes the soft keyboard.
     *
     * @param viewId resource ID of the edit control
     * @param text text to type
     */
    protected void typeInto(int viewId, String text) {
        onView(withId(viewId)).perform(typeText(text), closeSoftKeyboard());
    }
}
