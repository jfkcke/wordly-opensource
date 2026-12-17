package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.example.data.TokenKeystoreManager
import com.example.data.WordlyPreferences
import com.example.download.HuggingFaceClient
import com.example.download.ModelDownloadController
import com.example.engine.EngineSelector

class WordlyApplication : Application() {

    lateinit var container: WordlyAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        createDownloadNotificationChannel(this)
        container = WordlyAppContainer(this)
    }

    private fun createDownloadNotificationChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channelId = context.getString(R.string.download_notification_channel_id)
        val existing = manager.getNotificationChannel(channelId)
        if (existing == null) {
            val channel = NotificationChannel(
                channelId,
                context.getString(R.string.download_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.download_notification_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }
}

class WordlyAppContainer(context: Context) {
    private val appContext = context.applicationContext
    val preferences = WordlyPreferences(appContext)
    val tokenKeystore = TokenKeystoreManager(preferences)
    val huggingFaceClient = HuggingFaceClient(tokenKeystore)
    val downloadController = ModelDownloadController(appContext, preferences, huggingFaceClient)
    val engineSelector = EngineSelector(appContext)
}
