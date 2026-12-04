package cz.mkdaniel.enterprisemessenger.ui.transform;

import android.app.Application;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.ArrayList;
import java.util.List;

import cz.mkdaniel.enterprisemessenger.net.ServerConnectionManager;

/**
 * ViewModel for managing aggregated Direct Message channels.
 */
public class DmChannelsViewModel extends AndroidViewModel {

    private final MutableLiveData<List<DmChannelItem>> mItems;
    private final MutableLiveData<String> mErrorMessage;

    public DmChannelsViewModel(@NonNull Application application) {
        super(application);
        mItems = new MutableLiveData<>();
        mErrorMessage = new MutableLiveData<>();
    }

    public LiveData<List<DmChannelItem>> getItems() {
        return mItems;
    }

    public LiveData<String> getErrorMessage() {
        return mErrorMessage;
    }

    public void clearErrorMessage() {
        mErrorMessage.setValue(null);
    }

    public void loadDmChannels() {
        ServerConnectionManager.getInstance(getApplication()).fetchAggregatedDmChannels(
                new ServerConnectionManager.Callback<>() {
                    @Override
                    public void onResult(List<DmChannelItem> dmChannels) {
                        // No carry-over of the unread flag from the list being replaced: it now
                        // comes from the server's own read cursors, so keeping the old value would
                        // leave a conversation badged after it had been opened and read.
                        mItems.setValue(dmChannels == null ? new ArrayList<>() : dmChannels);
                    }

                    @Override
                    public void onFailure(String error) {
                        mErrorMessage.setValue(error);
                    }
                });
    }

    public void startDm(long targetUserId, ServerConnectionManager.Callback<DmChannelItem> callback) {
        ServerConnectionManager.getInstance(getApplication()).findOrCreateDmChannel(targetUserId, callback);
    }
}
