package cn.luas.cgyy.reminder

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 一条会被提醒的预约（本地快照，后台不联网） */
data class ReminderItem(
    val occupyId: String,
    val name: String,
    val start: String,
    val end: String,
    val unpaid: Boolean,
    val amount: Double,
    val firedUnpaid: Boolean = false,
    val firedSignOut: Boolean = false,
)

object ReminderStore {
    private const val PREFS = "cgyy"
    private const val KEY = "reminders_json"

    fun load(ctx: Context): List<ReminderItem> {
        val raw = prefs(ctx).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ReminderItem(
                    occupyId = o.optString("occupyId"),
                    name = o.optString("name"),
                    start = o.optString("start"),
                    end = o.optString("end"),
                    unpaid = o.optBoolean("unpaid"),
                    amount = o.optDouble("amount", 0.0),
                    firedUnpaid = o.optBoolean("firedUnpaid"),
                    firedSignOut = o.optBoolean("firedSignOut"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(ctx: Context, items: List<ReminderItem>) {
        val arr = JSONArray()
        items.forEach { it ->
            arr.put(
                JSONObject()
                    .put("occupyId", it.occupyId)
                    .put("name", it.name)
                    .put("start", it.start)
                    .put("end", it.end)
                    .put("unpaid", it.unpaid)
                    .put("amount", it.amount)
                    .put("firedUnpaid", it.firedUnpaid)
                    .put("firedSignOut", it.firedSignOut),
            )
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    fun markFired(ctx: Context, occupyId: String, type: String) {
        val items = load(ctx).map {
            if (it.occupyId != occupyId) it
            else if (type == ReminderScheduler.TYPE_UNPAID) it.copy(firedUnpaid = true)
            else it.copy(firedSignOut = true)
        }
        save(ctx, items)
    }

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
