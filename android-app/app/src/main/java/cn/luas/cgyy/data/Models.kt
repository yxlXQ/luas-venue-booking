package cn.luas.cgyy.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class UserSession(val token: String, val realName: String)

data class ResItem(
    val id: String,
    val name: String,
    val type: String,
    val location: String,
)

data class TimeBlock(val start: String, val end: String)

/** 计费规则（来自 chargeManageItemConfig） */
data class ChargeRule(
    val weeks: List<Int>,
    val start: LocalTime,
    val end: LocalTime,
    val amount: Double,
    val unit: String,
)

enum class SlotState { BOOKED, LOCKED, FREE, PAST }

data class Slot(
    val start: String,
    val end: String,
    val state: SlotState,
    val who: String = "",
    val account: String = "",
    val org: String = "",
    val lockNote: String = "",
) {
    val label: String get() = "$start-$end"
}

data class CourtDay(
    val court: ResItem,
    val date: LocalDate,
    val slots: List<Slot>,
) {
    val booked: Int get() = slots.count { it.state == SlotState.BOOKED }
    val locked: Int get() = slots.count { it.state == SlotState.LOCKED }
    val free: Int get() = slots.count { it.state == SlotState.FREE }
    val openHours: String
        get() {
            if (slots.isEmpty()) return "—"
            val windows = mutableListOf<Pair<String, String>>()
            slots.sortedBy { it.start }.forEach { s ->
                val last = windows.lastOrNull()
                if (last != null && last.second == s.start) {
                    windows[windows.size - 1] = last.first to s.end
                } else {
                    windows.add(s.start to s.end)
                }
            }
            return windows.joinToString("、") { "${it.first}-${it.second}" }
        }
    val nextFree: Slot? get() = slots.firstOrNull { it.state == SlotState.FREE }
}

data class DayResult(
    val type: String,
    val date: LocalDate,
    val courts: List<CourtDay>,
    val truncated: Int = 0,
    /** 单次预约最多可选几个时段块（0=未知） */
    val maxBlocks: Int = 0,
) {
    val booked: Int get() = courts.sumOf { it.booked }
    val locked: Int get() = courts.sumOf { it.locked }
    val free: Int get() = courts.sumOf { it.free }
}

/** 预约规则（来自 subManageTimeConfig） */
data class BookingRules(
    val timeChooseType: String,   // 1=自由时段 2=时段块
    val minAdvanceMin: Int,       // 最早提前多少分钟
    val maxAdvanceMin: Int,       // 最远提前多少分钟
    val earlyCancelMin: Int,      // 开始前多久不可取消
)

/** 我的预约记录 */
data class MyBooking(
    val occupyId: String,
    val infoId: String,
    val name: String,
    val start: String,
    val end: String,
    val status: String,
    val location: String,
)

/** 支付单：收银台地址 + 平台订单号 */
data class PayOrder(
    val cashierUrl: String,
    val tranNo: String,
)

/** 预约账单（收费资源才有） */
data class FeeInfo(
    val feeOrderId: String,
    val amount: Double,
    val payStatus: String,
    val payStatusText: String,
    val expired: String,
    val modes: List<Pair<String, String>>,
    val name: String,
    val typeName: String,
    val timeRange: String,
) {
    val unpaid: Boolean get() = payStatus == "0"
    val paid: Boolean get() = payStatus == "1"
}

/** 一条占用记录（已预约） */
data class Order(
    val start: LocalDateTime,
    val end: LocalDateTime,
    val who: String,
    val account: String,
    val org: String,
) {
    fun overlaps(a: LocalDateTime, b: LocalDateTime) = start < b && end > a
}

/** 一条锁定规则（周期性或单日） */
data class LockRule(
    val weeks: List<Int>,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val reason: String,
) {
    private val WEEK_CN = "一二三四五六日"

    fun covers(date: LocalDate, slotStart: LocalDateTime, slotEnd: LocalDateTime): Boolean {
        startDate?.let { if (date.isBefore(it)) return false }
        endDate?.let { if (date.isAfter(it)) return false }
        if (weeks.isNotEmpty() && (date.dayOfWeek.value !in weeks)) return false
        val a = LocalDateTime.of(date, startTime)
        var b = LocalDateTime.of(date, endTime)
        if (!b.isAfter(a)) b = b.plusDays(1)
        return a < slotEnd && b > slotStart
    }

    fun describe(): String {
        val head = if (weeks.isEmpty()) "指定日期"
        else weeks.sorted().joinToString("、") { "周" + WEEK_CN.getOrElse(it - 1) { '?' } }
        val range = "${startDate ?: ""}~${endDate ?: ""}"
        val reasonText = reason.ifBlank { "未注明" }
        val fmt = DateTimeFormatter.ofPattern("HH:mm")
        return "$head ${startTime.format(fmt)}-${endTime.format(fmt)}（$range，原因：$reasonText）"
    }
}
