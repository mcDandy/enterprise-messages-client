package cz.mkdaniel.enterprisemessenger.ui.auth;

import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import cz.mkdaniel.enterprisemessenger.R;
import cz.mkdaniel.enterprisemessenger.databinding.FragmentLoginBinding;
import cz.mkdaniel.enterprisemessenger.net.AccountStore;
import cz.mkdaniel.enterprisemessenger.net.LocalNetworkPermission;
import cz.mkdaniel.enterprisemessenger.net.ServerConnectionManager;

/**
 * Presents the sign-in form and submits account credentials.
 *
 */
public class LoginFragment extends Fragment {

    private FragmentLoginBinding binding;

    /**
     * Handles the create view event.
     *
     * @param inflater the layout inflater used to create the view
     * @param container the parent view that will contain the created view
     * @param savedInstanceState the saved instance state to restore, or null when creating the screen for the first time
     * @return the on create view result
     */
    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentLoginBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    /**
     * Handles the view created event.
     *
     * @param view the view to create, inspect, or update
     * @param savedInstanceState the saved instance state to restore, or null when creating the screen for the first time
     */
    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        NavController navController = NavHostFragment.findNavController(this);

        binding.buttonLogin.setOnClickListener(v -> performLogin(navController));

        binding.buttonGoToRegister.setOnClickListener(v -> navController.navigate(R.id.action_login_to_register));
    }

    /**
     * Validates the sign-in form and submits the credentials.
     *
     * @param navController the navigation controller used after the operation
     */
    private void performLogin(NavController navController) {
        String username = binding.edittextUsername.getText() != null ? binding.edittextUsername.getText().toString().trim() : "";
        String password = binding.edittextPassword.getText() != null ? binding.edittextPassword.getText().toString().trim() : "";

        if (TextUtils.isEmpty(username) || TextUtils.isEmpty(password)) {
            showError(getString(R.string.error_empty_fields));
            return;
        }

        if (!LocalNetworkPermission.mayConnect(requireContext(), ServerConnectionManager.WS_HOST)) {
            LocalNetworkPermission.checkAndRequest(requireActivity(), ServerConnectionManager.WS_HOST);
            showError(getString(R.string.error_local_network_denied));
            return;
        }

        // One device, one identity. The key pair in the KeyStore was handed to the server as one
        // account's public key, so signing in as somebody else would pair that account with keys it
        // does not own: it gets in, then fails to send or read anything. Switching accounts is an
        // explicit action in Settings, where the identity is deleted along with the keys.
        final AccountStore accountStore = new AccountStore(requireContext());
        if (!accountStore.isBoundTo(username)) {
            showError(getString(R.string.error_device_bound_to_other_account, accountStore.boundAccount()));
            return;
        }

        hideError();
        setLoading(true);

        // There is no address to pick: login() and connect() always talk to the deployment address
        // from @string/server_ip, and the session records that address as the token's issuer so a
        // later launch never offers the token to a server the user did not sign in to.
        ServerConnectionManager connectionManager = ServerConnectionManager.getInstance(requireContext());
        new Thread(() -> {
            String token = connectionManager.login(username, password);
            if (isAdded() && getActivity() != null) {
                getActivity().runOnUiThread(() -> {
                    if (!isAdded()) return;
                    setLoading(false);
                    if (!token.isEmpty()) {
                        // The password ends its life here: login() already stored the token it
                        // returned (sealed, with its expiry), and nothing persists the password.
                        new AccountStore(requireContext())
                                .saveSession(username, token, connectionManager.deployBaseUrl(), 0L);

                        // The numeric user id is what lets the app recognise itself in a virtual
                        // server's member list, so the server list can tell an administrator from a
                        // plain member. Best-effort: the screens re-fetch it when it is still absent.
                        connectionManager.fetchUserId(new ServerConnectionManager.Callback<>() {
                            /**
                             * Handles the successful result of the asynchronous operation.
                             *
                             * @param userId the user ID returned by the server
                             */
                            @Override
                            public void onResult(Long userId) {
                                Log.d("LoginFragment", "Cached user id " + userId);
                            }

                            /**
                             * Handles a failure from the asynchronous operation.
                             *
                             * @param error the error message explaining the failure
                             */
                            @Override
                            public void onFailure(String error) {
                                Log.w("LoginFragment", "Could not read the user id: " + error);
                            }
                        });

                        cz.mkdaniel.enterprisemessenger.net.MessengerForegroundService.start(requireContext());
                        connectionManager.connect();
                        NavOptions navOptions = new NavOptions.Builder()
                                .setPopUpTo(R.id.nav_login, true)
                                .build();
                        navController.navigate(R.id.nav_transform, null, navOptions);
                    } else {
                        showError(getString(R.string.error_login_failed));
                    }
                });
            }
        }).start();
    }

    /**
     * Sets the loading.
     *
     * @param loading whether a load operation is in progress
     */
    private void setLoading(boolean loading) {
        if (binding == null) return;
        binding.progressbarLogin.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.buttonLogin.setEnabled(!loading);
        binding.buttonGoToRegister.setEnabled(!loading);
        binding.edittextUsername.setEnabled(!loading);
        binding.edittextPassword.setEnabled(!loading);
    }

    /**
     * Shows the error.
     *
     * @param message the message to process
     */
    private void showError(String message) {
        if (binding == null) return;
        binding.textError.setText(message);
        binding.textError.setVisibility(View.VISIBLE);
    }

    /**
     * Hides the error.
     *
     */
    private void hideError() {
        if (binding == null) return;
        binding.textError.setVisibility(View.GONE);
    }

    /**
     * Handles the destroy view event.
     *
     */
    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
