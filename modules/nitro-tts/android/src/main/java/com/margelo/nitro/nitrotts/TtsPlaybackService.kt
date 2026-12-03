package com.margelo.nitro.nitrotts

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat

internal class TtsPlaybackService : Service() {
    private lateinit var mediaNotification: TtsMediaNotification
    private var removeSnapshotListener: (() -> Unit)? = null
    private var wakeLock: PowerManager.WakeLock? = null

    // Keep the CPU awake while speaking or waiting for the next chapter, so the
    // JS side can load it with the screen off. Released when paused or idle.
    private fun updateWakeLock(state: TtsPlaybackState) {
        val needed = state == TtsPlaybackState.PLAYING ||
            state == TtsPlaybackState.LOADING
        if (needed) {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "LNReader:TtsPlayback",
                )
            }
            if (wakeLock?.isHeld == false) {
                // Safety timeout in case the service is killed without cleanup.
                wakeLock?.acquire(6 * 60 * 60 * 1000L)
            }
        } else if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }
    }

    override fun onCreate() {
        super.onCreate()
        mediaNotification = TtsMediaNotification(this)
        val snapshot = TtsPlaybackStore.snapshot()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                mediaNotification.build(snapshot),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, mediaNotification.build(snapshot))
        }
        updateWakeLock(snapshot.state)
        removeSnapshotListener = TtsPlaybackStore.addSnapshotListener { next ->
            updateWakeLock(next.state)
            mediaNotification.notify(next)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> TtsPlaybackStore.play()
            ACTION_PAUSE -> TtsPlaybackStore.pause()
            ACTION_STOP -> TtsPlaybackStore.stop()
            ACTION_PREVIOUS -> TtsPlaybackStore.skipPrevious()
            ACTION_NEXT -> TtsPlaybackStore.skipNext()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        removeSnapshotListener?.invoke()
        removeSnapshotListener = null
        if (wakeLock?.isHeld == true) wakeLock?.release()
        wakeLock = null
        mediaNotification.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        internal const val NOTIFICATION_ID = 1001
        internal const val ACTION_PLAY = "com.lnreader.TTS_PLAY"
        internal const val ACTION_PAUSE = "com.lnreader.TTS_PAUSE"
        internal const val ACTION_STOP = "com.lnreader.TTS_STOP"
        internal const val ACTION_PREVIOUS = "com.lnreader.TTS_PREVIOUS"
        internal const val ACTION_NEXT = "com.lnreader.TTS_NEXT"

        fun start(context: Context) {
            val intent = Intent(context, TtsPlaybackService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TtsPlaybackService::class.java))
        }

    }
}
