package com.example.utils

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R

/**
 * Fires an EPG program reminder notification safely across Android 6.0 (API 23) through Android 15.
 */
class ProgramReminderWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    override fun doWork(): Result {
        val channelId = inputData.getString(KEY_CHANNEL_ID).orEmpty()
        val channelName = inputData.getString(KEY_CHANNEL_NAME).orEmpty().ifBlank { "Canlı Kanal" }
        val programTitle = inputData.getString(KEY_PROGRAM_TITLE).orEmpty().ifBlank { "Program başlıyor" }
        val notifId = inputData.getString(KEY_REMINDER_ID)?.hashCode() ?: channelName.hashCode()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                return Result.success()
            }
        }

        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return Result.success()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID_REMINDERS,
                "Program Hatırlatıcıları",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Seçtiğiniz TV programları başlamadan önce bildirim gönderir."
            }
            nm.createNotificationChannel(channel)
        }

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_REMINDER_CHANNEL_ID, channelId)
        }
        val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(applicationContext, notifId, openIntent, pendingFlags)

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID_REMINDERS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("$channelName • Başlamak üzere")
            .setContentText(programTitle)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        nm.notify(notifId, notification)
        return Result.success()
    }

    companion object {
        const val CHANNEL_ID_REMINDERS = "program_reminders_channel"
        const val KEY_REMINDER_ID = "reminder_id"
        const val KEY_CHANNEL_ID = "channel_id"
        const val KEY_CHANNEL_NAME = "channel_name"
        const val KEY_PROGRAM_TITLE = "program_title"
        const val EXTRA_REMINDER_CHANNEL_ID = "extra_reminder_channel_id"
    }
}
