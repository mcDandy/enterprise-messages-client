package cz.mkdaniel.enterprisemessenger;

import android.Manifest;

import androidx.navigation.fragment.NavHostFragment;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.GrantPermissionRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.rules.ExternalResource;
import org.junit.rules.RuleChain;
import org.junit.rules.TestRule;

import cz.mkdaniel.enterprisemessenger.net.AccountStore;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.Visibility.GONE;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withHint;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * Exercises SettingsFragment rendering and cancel-safe dialog flows without a backend account.
 */
@RunWith(AndroidJUnit4.class)
@MediumTest
public class SettingsFragmentInstrumentedTest {
    private final ActivityScenarioRule<MainActivity> activityRule =
            new ActivityScenarioRule<>(MainActivity.class);
    private String expectedResetMessage;
    private String initialBoundAccount;

    @Rule
    public final TestRule appRule = RuleChain
            .outerRule(new ExternalResource() {
                @Override
                protected void before() {
                    new AccountStore(InstrumentationRegistry.getInstrumentation()
                            .getTargetContext()).clearSession();
                }
            })
            .around(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS))
            .around(activityRule);

    @Before
    public void navigateToSettings() {
        android.content.Context context =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        initialBoundAccount = new AccountStore(context).boundAccount();
        expectedResetMessage = initialBoundAccount.isEmpty()
                ? context.getString(R.string.dialog_reset_identity_body_unbound)
                : context.getString(R.string.dialog_reset_identity_body, initialBoundAccount);

        activityRule.getScenario().onActivity(activity -> {
            NavHostFragment navHost = (NavHostFragment) activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment_content_main);
            assertNotNull(navHost);
            navHost.getNavController().navigate(R.id.nav_settings);
        });
    }

    @Test
    public void loggedOutSettingsHidesCachedProfileValues() {
        onView(withId(R.id.text_settings))
                .check(matches(withText("This is settings fragment")));
        onView(withId(R.id.text_logged_user))
                .check(matches(withText(R.string.text_not_logged_in)));
        onView(withId(R.id.text_display_name))
                .check(matches(withEffectiveVisibility(GONE)));
        onView(withId(R.id.text_username))
                .check(matches(withEffectiveVisibility(GONE)));
        onView(withId(R.id.text_user_id))
                .check(matches(withEffectiveVisibility(GONE)));
        onView(withId(R.id.text_registered_at))
                .check(matches(withEffectiveVisibility(GONE)));
    }

    @Test
    public void displayNameDialogCanBeCancelledWithoutSubmitting() {
        onView(withId(R.id.button_edit_display_name)).perform(scrollTo(), click());

        onView(withText(R.string.dialog_edit_display_name_title))
                .check(matches(isDisplayed()));
        onView(withHint(R.string.hint_display_name)).check(matches(isDisplayed()));
        onView(withText(R.string.action_cancel)).perform(click());

        onView(withId(R.id.text_logged_user))
                .check(matches(withText(R.string.text_not_logged_in)));
    }

    @Test
    public void identityResetRequiresConfirmationAndCanBeCancelled() {
        onView(withId(R.id.button_reset_identity)).perform(scrollTo(), click());

        onView(withText(R.string.dialog_reset_identity_title))
                .check(matches(isDisplayed()));
        onView(withText(expectedResetMessage))
                .check(matches(isDisplayed()));
        onView(withText(R.string.action_cancel)).perform(click());

        assertEquals(initialBoundAccount, new AccountStore(
                InstrumentationRegistry.getInstrumentation().getTargetContext()).boundAccount());
        onView(withId(R.id.text_logged_user))
                .check(matches(withText(R.string.text_not_logged_in)));
    }
}
