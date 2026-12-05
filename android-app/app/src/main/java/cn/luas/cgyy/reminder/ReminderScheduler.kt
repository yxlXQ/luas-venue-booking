package cn.luas.cgyy.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import cn.luas.cgyy.data.FeeInfo
import cn.luas.cgyy.data.MyBooking
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object ReminderScheduler {
    const val ACTION_REMIND = "cn.luas.cgyy.REMIND"
    const val TYPE_UNPAID = "unpaid"
    const val TYPE_SIGN_OUT = "sign_out"

    private const val TAG = "Reminder"
    private val DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** 用「我的预约」的最新数据重建提醒；不会联网 */
    fun sync(ctx: Context, bookings: List<MyBooking>, fees: Map<String, FeeInfo>) {
        val old = ReminderStore.load(ctx).associateBy { it.occupyId }
        old.values.forEach { cancel(ctx, it) }

        val items = bookings.mapNotNull { b ->
            val start = parse(b.start) ?: return@mapNotNull null
            val end = parse(b.end) ?: return@mapNotNull null
            if (start == null || end == null) return@mapNotNull null
            val fee = fees[b.occupyId]
            val prev = old[b.occupyId]
            ReminderItem(
                occupyId = b.occupyId,
                name = b.name,
                start = b.start,
                end = b.end,
                unpaid = fee?.unpaid == true,
                amount = fee?.amount ?: 0.0,
                firedUnpaid = prev?.firedUnpaid == true,
                firedSignOut = prev?.firedSignOut == true,
            )
        }
        items.forEach { schedule(ctx, it) }
        ReminderStore.save(ctx, items)
    }

    /** 预约成功时立刻排一条，不依赖用户再打开「我的预约」 */
    fun addOne(
        ctx: Context,
        occupyId: String,
        name: String,
        start: String,
        end: String,
        unpaid: Boolean,
        amount: Double,
    ) {
        val items = ReminderStore.load(ctx).toMutableList()
        items.removeAll { it.occupyId == occupyId }
        val item = ReminderItem(occupyId, name, start, end, unpaid, amount)
        items.add(item)
        schedule(ctx, item)
        ReminderStore.save(ctx, items)
    }

    /** 开机后按本地快照重排 */
    fun rescheduleAll(ctx: Context) {
        val items = ReminderStore.load(ctx)
        items.forEach { schedule(ctx, it) }
    }

    private fun schedule(ctx: Context, item: ReminderItem) {
        val now = LocalDateTime.now()
        val start = parse(item.start) ?: return
        val end = parse(item.end) ?: return

        if (item.unpaid && !item.firedUnpaid) {
            val at = start.minusMinutes(30)
            when {
                now < at -> set(ctx, item, TYPE_UNPAID, at)
                now < start -> set(ctx, item, TYPE_UNPAID, now.plusSeconds(2))
            }
        }
        if (!item.firedSignOut) {
            when {
                now < end -> set(ctx, item, TYPE_SIGN_OUT, end)
                now < end.plusHours(12) -> set(ctx, item, TYPE_SIGN_OUT, now.plusSeconds(2))
            }
        }
    }

    private fun set(ctx: Context, item: ReminderItem, type: String, at: LocalDateTime) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val trigger = at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pi = pendingIntent(ctx, item, type)
        runCatching {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            }
            Log.d(TAG, "scheduled $type ${item.name} at $at")
        }.onFailure { Log.w(TAG, "schedule $type failed: ${it.message}") }
    }

    private fun cancel(ctx: Context, item: ReminderItem) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pendingIntent(ctx, item, TYPE_UNPAID))
        am.cancel(pendingIntent(ctx, item, TYPE_SIGN_OUT))
    }

    private fun pendingIntent(ctx: Context, item: ReminderItem, type: String): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java).apply {
            action = ACTION_REMIND
            putExtra("type", type)
            putExtra("occupyId", item.occupyId)
            putExtra("name", item.name)
            putExtra("start", item.start)
            putExtra("end", item.end)
            putExtra("amount", item.amount)
        }
        val code = ((item.occupyId.hashCode() * 31 + type.hashCode()) and 0x7fffffff)
        return PendingIntent.getBroadcast(
            ctx, code, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun parse(raw: String): LocalDateTime? =
        runCatching { LocalDateTime.parse(raw.trim(), DT) }.getOrNull()
}
