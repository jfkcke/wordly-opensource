package com.example.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import com.example.model.ModelId
import java.util.UUID

class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_PAUSE) {
            val workIdRaw = intent.getStringExtra(EXTRA_WORK_ID) ?: return
            val modelId = ModelId.fromStored(intent.getStringExtra(EXTRA_MODEL_ID))
            runCatching {
                PauseSignalStore.markPauseRequested(modelId)
                WorkManager.getInstance(context).cancelWorkById(UUID.fromString(workIdRaw))
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.example.wordly.ACTION_PAUSE_DOWNLOAD"
        const val EXTRA_WORK_ID = "extra_work_id"
        const val EXTRA_MODEL_ID = "extra_model_id"
    }
}
