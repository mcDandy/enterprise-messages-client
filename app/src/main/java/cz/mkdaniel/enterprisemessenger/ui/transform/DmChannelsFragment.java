package cz.mkdaniel.enterprisemessenger.ui.transform;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

import cz.mkdaniel.enterprisemessenger.R;
import cz.mkdaniel.enterprisemessenger.databinding.FragmentDmChannelsBinding;
import cz.mkdaniel.enterprisemessenger.net.ServerConnectionManager;

/**
 * Aggregated view of Direct Message (DM) channels across virtual servers.
 */
public class DmChannelsFragment extends Fragment {

    private FragmentDmChannelsBinding binding;
    private DmChannelsViewModel viewModel;
    private DmChannelAdapter adapter;
    private final Handler pollHandler = new Handler(Looper.getMainLooper());
    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (isResumed() && viewModel != null) {
                viewModel.loadDmChannels();
            }
            pollHandler.postDelayed(this, 3_000L);
        }
    };

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        binding = FragmentDmChannelsBinding.inflate(inflater, container, false);
        viewModel = new ViewModelProvider(requireActivity()).get(DmChannelsViewModel.class);

        adapter = new DmChannelAdapter(new OnDmClickListener() {
            @Override
            public void onDmClicked(DmChannelItem dmItem) {
                Bundle args = new Bundle();
                args.putLong("serverId", dmItem.getServerId());
                args.putString("roomId", dmItem.getRoomId());
                args.putString("roomName", dmItem.getPeerName() != null && !dmItem.getPeerName().isEmpty() ? dmItem.getPeerName() : dmItem.getRoomName());
                NavController navController = NavHostFragment.findNavController(DmChannelsFragment.this);
                navController.navigate(R.id.action_dm_to_messages, args);
            }

            @Override
            public void onDmLongClicked(DmChannelItem dmItem) {
                showDmOptionsDialog(dmItem);
            }
        });

        binding.recyclerviewDmChannels.setAdapter(adapter);

        binding.fabStartDm.setOnClickListener(v -> showStartDmDialog());

        viewModel.getItems().observe(getViewLifecycleOwner(), items -> {
            adapter.submitList(items);
        });

        viewModel.getErrorMessage().observe(getViewLifecycleOwner(), msg -> {
            if (msg != null && !msg.isEmpty()) {
                Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show();
                viewModel.clearErrorMessage();
            }
        });

        viewModel.loadDmChannels();
        return binding.getRoot();
    }

    @Override
    public void onResume() {
        super.onResume();
        pollHandler.postDelayed(pollRunnable, 3_000L);
    }

    @Override
    public void onPause() {
        super.onPause();
        pollHandler.removeCallbacks(pollRunnable);
    }

    private void showStartDmDialog() {
        final EditText input = new EditText(requireContext());
        input.setHint("Enter User ID");
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Start Direct Message")
                .setView(input)
                .setPositiveButton("Start", (dialog, which) -> {
                    String text = input.getText().toString().trim();
                    try {
                        long targetUserId = Long.parseLong(text);
                        viewModel.startDm(targetUserId, new ServerConnectionManager.Callback<>() {
                            @Override
                            public void onResult(DmChannelItem dmItem) {
                                viewModel.loadDmChannels();
                                Bundle args = new Bundle();
                                args.putLong("serverId", dmItem.getServerId());
                                args.putString("roomId", dmItem.getRoomId());
                                args.putString("roomName", dmItem.getPeerName() != null && !dmItem.getPeerName().isEmpty() ? dmItem.getPeerName() : dmItem.getRoomName());
                                NavController navController = NavHostFragment.findNavController(DmChannelsFragment.this);
                                navController.navigate(R.id.action_dm_to_messages, args);
                                Toast.makeText(requireContext(), "DM channel ready", Toast.LENGTH_SHORT).show();
                            }

                            @Override
                            public void onFailure(String error) {
                                Toast.makeText(requireContext(), error, Toast.LENGTH_LONG).show();
                            }
                        });
                    } catch (NumberFormatException e) {
                        Toast.makeText(requireContext(), "Invalid User ID", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void showDmOptionsDialog(DmChannelItem dmItem) {
        final String deleteLabel = getString(R.string.action_delete);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(dmItem.getPeerName() != null && !dmItem.getPeerName().isEmpty() ? dmItem.getPeerName() : dmItem.getRoomName())
                .setItems(new String[]{deleteLabel}, (dialog, which) -> {
                    if (which == 0) {
                        showDeleteDmConfirmationDialog(dmItem);
                    }
                })
                .show();
    }

    private void showDeleteDmConfirmationDialog(DmChannelItem dmItem) {
        long channelId = ServerConnectionManager.parseChannelId(dmItem.getRoomId());
        String displayName = dmItem.getPeerName() != null && !dmItem.getPeerName().isEmpty() ? dmItem.getPeerName() : dmItem.getRoomName();
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.dialog_delete_channel_title)
                .setMessage(getString(R.string.dialog_delete_channel_message, displayName))
                .setPositiveButton(R.string.action_delete, (dialog, which) -> {
                    viewModel.deleteChannel(channelId, new ServerConnectionManager.Callback<>() {
                        @Override
                        public void onResult(Void result) {
                            if (!isAdded()) return;
                            Toast.makeText(requireContext(), "Conversation deleted", Toast.LENGTH_SHORT).show();
                            viewModel.loadDmChannels();
                        }

                        @Override
                        public void onFailure(String error) {
                            if (!isAdded()) return;
                            Toast.makeText(requireContext(), error, Toast.LENGTH_LONG).show();
                        }
                    });
                })
                .setNegativeButton(R.string.action_cancel, (dialog, which) -> dialog.dismiss())
                .show();
    }

    private static class DmChannelAdapter extends ListAdapter<DmChannelItem, DmViewHolder> {
        private final OnDmClickListener listener;

        protected DmChannelAdapter(OnDmClickListener listener) {
            super(new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull DmChannelItem oldItem, @NonNull DmChannelItem newItem) {
                    return oldItem.getServerId() == newItem.getServerId() && oldItem.getRoomId().equals(newItem.getRoomId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull DmChannelItem oldItem, @NonNull DmChannelItem newItem) {
                    return oldItem.getRoomName().equals(newItem.getRoomName())
                            && oldItem.getPeerName().equals(newItem.getPeerName())
                            && oldItem.hasNewMessages() == newItem.hasNewMessages();
                }
            });
            this.listener = listener;
        }

        @NonNull
        @Override
        public DmViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_room, parent, false);
            return new DmViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull DmViewHolder holder, int position) {
            DmChannelItem item = getItem(position);
            String displayName = item.getPeerName() != null && !item.getPeerName().isEmpty() ? item.getPeerName() : item.getRoomName();
            holder.textView.setText(displayName);
            holder.itemView.setOnClickListener(v -> listener.onDmClicked(item));
            holder.itemView.setOnLongClickListener(v -> {
                listener.onDmLongClicked(item);
                return true;
            });
        }
    }

    private static class DmViewHolder extends RecyclerView.ViewHolder {
        private final TextView textView;

        public DmViewHolder(@NonNull View itemView) {
            super(itemView);
            textView = itemView.findViewById(R.id.textview_room_name);
        }
    }

    interface OnDmClickListener {
        void onDmClicked(DmChannelItem item);
        void onDmLongClicked(DmChannelItem item);
    }
}
