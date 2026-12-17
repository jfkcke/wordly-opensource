package com.example.ime

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat

data class ReadinessSnapshot(
    val micGranted: Boolean = false,
    val imeEnabled: Boolean = false,
    val imeSelected: Boolean = false,
)

object ImeStatusHelper {

    fun snapshot(context: Context): ReadinessSnapshot = ReadinessSnapshot(
        micGranted = isMicGranted(context),
        imeEnabled = isWordlyImeEnabled(context),
        imeSelected = isWordlyImeSelected(context),
    )

    fun isMicGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun isWordlyImeEnabled(context: Context): Boolean {
        val imm = context.getSystemService(InputMethodManager::class.java) ?: return false
        val expectedComponent = ComponentName(context, WordlyImeService::class.java)
        return imm.enabledInputMethodList.any { info ->
            info.packageName == context.packageName ||
                info.component == expectedComponent
        }
    }

    fun isWordlyImeSelected(context: Context): Boolean {
        val currentDefault = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD,
            )
        }.getOrNull().orEmpty()
        if (currentDefault.isEmpty()) return false
        val component = ComponentName.unflattenFromString(currentDefault)
        return component?.packageName == context.packageName ||
            currentDefault.startsWith("${context.packageName}/")
    }

    fun openInputMethodSettings(context: Context) {
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun showInputMethodPicker(context: Context) {
        context.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }
}
