package cz.mkdaniel.enterprisemessenger;

import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.Menu;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationView;
import androidx.annotation.NonNull;
import androidx.navigation.NavController;
import androidx.navigation.Navigation;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;
import androidx.appcompat.app.AppCompatActivity;
import cz.mkdaniel.enterprisemessenger.crypto.CryptoManager;
import cz.mkdaniel.enterprisemessenger.databinding.ActivityMainBinding;
import cz.mkdaniel.enterprisemessenger.net.AccountStore;
import cz.mkdaniel.enterprisemessenger.net.LocalNetworkPermission;
import cz.mkdaniel.enterprisemessenger.net.ServerConnectionManager;
import cz.mkdaniel.enterprisemessenger.notification.NotificationHelper;

/**
 * Hosts the main application interface and coordinates top-level navigation.
 *
 */
public class MainActivity extends AppCompatActivity {

    private AppBarConfiguration mAppBarConfiguration;

    /**
     * Channel a notification asked to open, kept until the navigation graph exists to take it.
     * {@link NotificationHelper#NO_CHANNEL} when no deep link is pending.
     */
    private long pendingDeepLinkChannelId = NotificationHelper.NO_CHANNEL;

    /**
     * Handles the create event.
     *
     * @param savedInstanceState the saved instance state to restore, or null when creating the screen for the first time
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Initialize / load Elliptic Curve (EC) KeyPair on first app startup. A keystore that cannot
        // hand out the identity key means this device cannot prove who it is, so the user hears about
        // it - there is no silent software fallback that would quietly change his identity.
        CryptoManager.getInstance(this).initializeKeysAsync(failure ->
                runOnUiThread(() -> Toast.makeText(this,
                        R.string.error_identity_key_unavailable,
                        Toast.LENGTH_LONG).show()));

        // Initialize notification channel and check/request permission for Android 13+
        NotificationHelper.createNotificationChannel(this);
        NotificationHelper.checkAndRequestPermission(this);

        ActivityMainBinding binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        setSupportActionBar(binding.appBarMain.toolbar);

        NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment_content_main);
        assert navHostFragment != null;
        NavController navController = navHostFragment.getNavController();

        NavigationView navigationView = binding.navView;
        if (navigationView != null) {
            mAppBarConfiguration = new AppBarConfiguration.Builder(
                    R.id.nav_transform, R.id.nav_settings, R.id.nav_login)
                    .setOpenableLayout(binding.drawerLayout)
                    .build();
            NavigationUI.setupActionBarWithNavController(this, navController, mAppBarConfiguration);
            NavigationUI.setupWithNavController(navigationView, navController);

            // Update header with logged in user info
            View headerView = navigationView.getHeaderView(0);
            if (headerView != null) {
                TextView subtitleText = headerView.findViewById(R.id.textView);
                if (subtitleText != null) {
                    AccountStore accountStore = new AccountStore(this);
                    if (accountStore.isLoggedIn()) {
                        subtitleText.setText(accountStore.getUsername());
                    } else {
                        subtitleText.setText(R.string.nav_header_subtitle);
                    }
                }
            }
        }

        BottomNavigationView bottomNavigationView = binding.appBarMain.contentMain.bottomNavView;
        if (bottomNavigationView != null) {
            mAppBarConfiguration = new AppBarConfiguration.Builder(
                    R.id.nav_transform)
                    .build();
            NavigationUI.setupActionBarWithNavController(this, navController, mAppBarConfiguration);
            NavigationUI.setupWithNavController(bottomNavigationView, navController);
        }

        navController.addOnDestinationChangedListener((controller, destination, arguments) -> {
            int id = destination.getId();
            if (id == R.id.nav_login || id == R.id.nav_register) {
                if (bottomNavigationView != null) {
                    bottomNavigationView.setVisibility(View.GONE);
                }
                if (getSupportActionBar() != null) {
                    getSupportActionBar().hide();
                }
            } else {
                if (bottomNavigationView != null) {
                    bottomNavigationView.setVisibility(View.VISIBLE);
                }
                if (getSupportActionBar() != null) {
                    getSupportActionBar().show();
                }
            }
        });

        AccountStore accountStore = new AccountStore(this);
        ServerConnectionManager conn = ServerConnectionManager.getInstance(this);

        if (accountStore.isLoggedIn()) {
            cz.mkdaniel.enterprisemessenger.net.MessengerForegroundService.start(this);
        }

        // A cold start from a notification tap: the graph now exists, so the channel it named can
        // finally be opened.
        applyPendingDeepLink();
        consumeDeepLink();

        conn.addListener(new ServerConnectionManager.ConnectionListener() {
            /**
             * Handles a connection-state change reported by the server manager.
             *
             * @param connected whether the connection is active
             * @param serverBaseUrl the base URL of the connected server
             */
            @Override
            public void onConnectionStateChanged(boolean connected, String serverBaseUrl) {
            }

            /**
             * Handles a newly received chat message.
             *
             * @param message the message received or selected
             */
            @Override
            public void onMessageReceived(cz.mkdaniel.enterprisemessenger.ui.message.Message message) {
            }

            /**
             * Handles an error reported by the connection manager.
             *
             * @param errorMessage the error message to display
             */
            @Override
            public void onError(String errorMessage) {
            }

            /**
             * Handles a request to authenticate the current account.
             *
             */
            @Override
            public void onAuthRequired() {
                runOnUiThread(() -> {
                    if (navigationView != null) {
                        View headerView = navigationView.getHeaderView(0);
                        if (headerView != null) {
                            TextView subtitleText = headerView.findViewById(R.id.textView);
                            if (subtitleText != null) {
                                subtitleText.setText(R.string.nav_header_subtitle);
                            }
                        }
                    }
                    NavHostFragment navHost = (NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment_content_main);
                    if (navHost != null) {
                        NavController controller = navHost.getNavController();
                        int currentId = controller.getCurrentDestination() != null ? controller.getCurrentDestination().getId() : 0;
                        if (currentId != R.id.nav_login && currentId != R.id.nav_register) {
                            androidx.navigation.NavOptions navOptions = new androidx.navigation.NavOptions.Builder()
                                    .setPopUpTo(R.id.nav_transform, true)
                                    .build();
                            controller.navigate(R.id.nav_login, null, navOptions);
                        }
                    }
                });
            }
        });

        LocalNetworkPermission.checkAndRequest(this, ServerConnectionManager.WS_HOST);

        if (!accountStore.isLoggedIn()) {
            navController.navigate(R.id.nav_login);
        } else {
            // No address is passed: the app only ever dials the physical server configured through
            // @string/server_ip, and what the user picks in the UI are virtual servers behind it.
            conn.connect();
        }
    }

    /**
     * Handles the request permissions result event.
     *
     * @param requestCode the Android permission request code
     * @param permissions the permissions requested by Android
     * @param grantResults the results corresponding to the requested permissions
     */
    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                          @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode != LocalNetworkPermission.PERMISSION_REQUEST_CODE) {
            return;
        }

        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            ServerConnectionManager.getInstance(this).connect();

            return;
        }

        Toast.makeText(this, R.string.error_local_network_denied, Toast.LENGTH_LONG).show();
    }

    /**
     * Handles the create options menu event.
     *
     * @param menu the options menu to populate
     * @return whether the on create options menu condition holds
     */
    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        boolean result = super.onCreateOptionsMenu(menu);
        NavigationView navView = findViewById(R.id.nav_view);
        if (navView == null) {
            getMenuInflater().inflate(R.menu.overflow, menu);
        }
        return result;
    }

    /**
     * Handles the options item selected event.
     *
     * @param item the item displayed by this row
     * @return whether the on options item selected condition holds
     */
    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.nav_settings) {
            NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
            navController.navigate(R.id.nav_settings);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /**
     * Resumes the deep link a notification requested. Tapping a notification while the activity is
     * already running arrives through {@code onNewIntent} rather than {@code onCreate}, and the
     * graph is only reachable once the NavHostFragment exists, so the target is held and applied
     * here as well as from {@code onCreate}.
     */
    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        consumeDeepLink();
    }

    /**
     * Navigates to the channel a notification named, and clears the request.
     * <p>
     * The channel id alone is enough: {@code roomId} is its string form, and {@code MessagesFragment}
     * reads the channel key from the sealed registry by id, so nothing secret travels in the intent.
     * The virtual server is not known here, so {@code serverId} is left at its default and the chat
     * screen opens without one - it only selects which server the user came from.
     */
    private void consumeDeepLink() {
        final android.content.Intent intent = getIntent();

        if (intent == null || !intent.hasExtra(NotificationHelper.EXTRA_CHANNEL_ID)) {
            return;
        }

        final long channelId = intent.getLongExtra(
                NotificationHelper.EXTRA_CHANNEL_ID, NotificationHelper.NO_CHANNEL);

        // Consumed either way: leaving it set would re-open the same chat over and over.
        intent.removeExtra(NotificationHelper.EXTRA_CHANNEL_ID);
        intent.removeExtra(NotificationHelper.EXTRA_CHANNEL_NAME);

        if (channelId < 0) {
            return;
        }

        final NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment_content_main);

        if (navHostFragment == null) {
            // The graph is not up yet (a cold start from a notification). onCreate applies the link
            // once it is, so the request is kept rather than dropped.
            pendingDeepLinkChannelId = channelId;

            return;
        }

        final NavController navController = navHostFragment.getNavController();

        // A deep link replaces the whole back stack rather than pushing onto wherever the user
        // happens to be, so the back button leaves the app instead of walking through unrelated
        // screens he never visited.
        final Bundle args = new Bundle();
        args.putString("roomId", String.valueOf(channelId));
        args.putString("roomName", intent.getStringExtra(NotificationHelper.EXTRA_CHANNEL_NAME) != null
                ? intent.getStringExtra(NotificationHelper.EXTRA_CHANNEL_NAME)
                : "Channel #" + channelId);

        navController.navigate(R.id.nav_messages, args,
                new androidx.navigation.NavOptions.Builder()
                        .setPopUpTo(R.id.nav_transform, true)
                        .build());

        pendingDeepLinkChannelId = NotificationHelper.NO_CHANNEL;
    }

    /**
     * Applies a deep link that arrived before the navigation graph existed, which is the cold-start
     * case: the process was launched by the notification tap, so {@code onCreate} has to retry once
     * the graph is there.
     */
    private void applyPendingDeepLink() {
        if (pendingDeepLinkChannelId < 0) {
            return;
        }

        final android.content.Intent intent = getIntent();

        if (intent == null) {
            return;
        }

        intent.putExtra(NotificationHelper.EXTRA_CHANNEL_ID, pendingDeepLinkChannelId);
        pendingDeepLinkChannelId = NotificationHelper.NO_CHANNEL;
        consumeDeepLink();
    }

    /**
     * Handles the support navigate up event.
     *
     * @return whether the on support navigate up condition holds
     */
    @Override
    public boolean onSupportNavigateUp() {
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        return NavigationUI.navigateUp(navController, mAppBarConfiguration)
                || super.onSupportNavigateUp();
    }
}
