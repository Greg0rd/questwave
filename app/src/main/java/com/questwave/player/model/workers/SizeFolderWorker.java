package com.questwave.player.model.workers;

import static com.questwave.player.helpers.utils.DirUtil.dirSize;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.documentfile.provider.DocumentFile;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.anggrayudi.storage.file.DocumentFileCompat;

public class SizeFolderWorker extends Worker {
    private final DocumentFile srcDir = DocumentFileCompat.fromUri(getApplicationContext(), Uri.parse(getInputData().getString("srcDir")));

    public SizeFolderWorker(@NonNull Context context ,
                            @NonNull WorkerParameters workerParams) {
        super(context , workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        if (srcDir == null) {
            return Result.failure();
        }

        // doWork() already runs on a WorkManager thread; no extra pool is needed.
        try {
            return Result.success(new Data.Builder()
                    .putLong("dirSize" , dirSize(srcDir))
                    .build());
        } catch (RuntimeException e) {
            Log.d(this.getClass().getSimpleName() , "Error: " , e);
            return Result.failure();
        }
        return Result.success();
    }
}
