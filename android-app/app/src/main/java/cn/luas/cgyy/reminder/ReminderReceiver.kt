package cn.luas.cgyy.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import cn.luas.cgyy.MainActivity
import cn.luas.cgyy.R

object NotificationHelper {
    private const val CHANNEL = "reminders"

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "预约提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "待支付与签退提醒"
            },
        )
    }

    fun post(ctx: Context, type: String, name: String, start: String, end: String, amount: Double) {
        ensureChannel(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val (title, text) = if (type == ReminderScheduler.TYPE_UNPAID) {
            "待支付提醒" to "「$name」$start 未支付 ¥%.2f，请在开始前完成支付".format(amount)
        } else {
            "签退提醒" to "「$name」$end 已结束，请及时签退"
        }
        val open = PendingIntent.getActivity(
            ctx,
            0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching {
            nm.notify((System.currentTimeMillis() and 0xffff).toInt(), n)
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val type = intent.getStringExtra("type") ?: return
        val occupyId = intent.getStringExtra("occupyId") ?: return
        ReminderStore.markFired(context, occupyId, type)
        NotificationHelper.post(
            ctx = context,
            type = type,
            name = intent.getStringExtra("name").orEmpty(),
            start = intent.getStringExtra("start").orEmpty(),
            end = intent.getStringExtra("end").orEmpty(),
            amount = intent.getDoubleExtra("amount", 0.0),
        )
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            ReminderScheduler.rescheduleAll(context)
        }
    }
}
