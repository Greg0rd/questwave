package com.questwave.player.model.workers;

import android.content.Context;

import androidx.documentfile.provider.DocumentFile;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import androidx.work.Data;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import java.util.UUID;
import java.util.function.Consumer;

public class WorkerBuilder {
    private final MutableLiveData<Long> dirSize = new MutableLiveData<>();
    private final Context context;

    public WorkerBuilder(Context context) {
        // The application context: a builder must not keep an Activity alive.
        this.context = context.getApplicationContext();
    }

    public LiveData<Long> calculateDirSize(DocumentFile srcDir) {
        var inputData = new Data.Builder()
                .putString("srcDir", srcDir.getUri().toString())
                .build();

        var workRequest = new OneTimeWorkRequest.Builder(SizeFolderWorker.class)
                .setInputData(inputData)
                .build();

        WorkManager.getInstance(context).enqueue(workRequest);

        // Always report the end of the work: a failed or cancelled calculation
        // posts null, so callers waiting for the size do not wait forever.
        observeUntilFinished(workRequest.getId(), workInfo -> {
            if (workInfo.getState() == WorkInfo.State.SUCCEEDED
                    && !workInfo.getOutputData().equals(Data.EMPTY)) {
                dirSize.postValue(workInfo.getOutputData().getLong("dirSize" , 0L));
            } else {
                dirSize.postValue(null);
            }
        });
        return dirSize;
    }

    /**
     * Calls {@code onFinished} once when the work reaches a final state and then
     * removes the observer, so finished jobs are not kept alive by WorkManager's LiveData.
     */
    private void observeUntilFinished(UUID id, Consumer<WorkInfo> onFinished) {
        var liveData = WorkManager.getInstance(context).getWorkInfoByIdLiveData(id);
        liveData.observeForever(new Observer<>() {
            @Override
            public void onChanged(WorkInfo workInfo) {
                if (workInfo == null || !workInfo.getState().isFinished()) return;
                liveData.removeObserver(this);
                onFinished.accept(workInfo);
            }
        });
    }
}
