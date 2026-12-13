package com.dparadox.bondcam.runtime

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ServiceController @Inject constructor(@ApplicationContext private val context: Context) {

    fun start(uploadsOnly: Boolean = false) {
        ContextCompat.startForegroundService(
            context,
            Intent(context, RecordingService::class.java).putExtra(RecordingService.EXTRA_UPLOADS_ONLY, uploadsOnly),
        )
    }

    fun stop() {
        context.startService(Intent(context, RecordingService::class.java).setAction(RecordingService.ACTION_STOP))
    }

    fun stopIntent(): PendingIntent = PendingIntent.getService(
        context, 1,
        Intent(context, RecordingService::class.java).setAction(RecordingService.ACTION_STOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
