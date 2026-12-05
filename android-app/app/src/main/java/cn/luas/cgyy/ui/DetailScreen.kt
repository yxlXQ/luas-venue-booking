package cn.luas.cgyy.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.luas.cgyy.data.ChargeRule
import cn.luas.cgyy.data.CourtDay
import cn.luas.cgyy.data.FeeInfo
import cn.luas.cgyy.data.PayOrder
import cn.luas.cgyy.data.Repo
import cn.luas.cgyy.reminder.ReminderScheduler
import cn.luas.cgyy.data.Slot
import cn.luas.cgyy.data.SlotState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DetailScreen(
    court: CourtDay,
    onBack: () -> Unit,
    onBooked: () -> Unit,
    maxBlocks: Int = 0,
) {
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var selected by remember { mutableStateOf<List<Slot>>(emptyList()) }
    var confirmRange by remember { mutableStateOf<Pair<Slot, Slot>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var bookError by remember { mutableStateOf<String?>(null) }
    var showSuccess by remember { mutableStateOf(false) }
    var bookedFee by remember { mutableStateOf<FeeInfo?>(null) }
    var payBusy by remember { mutableStateOf(false) }
    var payError by remember { mutableStateOf<String?>(null) }
    var cashierOpened by remember { mutableStateOf(false) }
    var pendingPay by remember { mutableStateOf<PayOrder?>(null) }
    var showGuide by remember { mutableStateOf(false) }
    var chargeRules by remember { mutableStateOf<List<ChargeRule>>(emptyList()) }

    LaunchedEffect(court.court.id) {
        chargeRules = runCatching {
            withContext(Dispatchers.IO) { Repo.chargeRules(court.court.id) }
        }.getOrDefault(emptyList())
    }

    val estimate = remember(selected, chargeRules, court.date) {
        Repo.estimateFee(chargeRules, court.date, selected)
    }

    BackHandler {
        when {
            confirmRange != null -> if (!busy) confirmRange = null
            pendingPay != null -> pendingPay = null
            showGuide -> showGuide = false
            showSuccess -> {
                showSuccess = false
                bookedFee = null
                cashierOpened = false
                onBooked()
            }
            else -> onBack()
        }
    }

    fun toggle(slot: Slot) {
        val exists = selected.any { it.start == slot.start }
        if (!exists && maxBlocks > 0 && selected.size >= maxBlocks) return
        val next = (if (exists) selected.filterNot { it.start == slot.start } else selected + slot)
            .sortedBy { it.start }
        val contiguous = next.zipWithNext().all { (a, b) -> a.end == b.start }
        selected = if (contiguous) next else listOf(slot)
    }

    Column(Modifier.fillMaxSize().background(Canvas)) {
        ScreenHeader(
            title = court.court.name,
            subtitle = court.date.fullCn(),
            onBack = onBack,
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                AppCard {
                    Column(Modifier.padding(14.dp)) {
                        Row {
                            InfoStat("${court.free}", "空闲", Success, Modifier.weight(1f))
                            InfoStat("${court.booked}", "已约", Danger, Modifier.weight(1f))
                            InfoStat("${court.locked}", "锁定", Warn, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                        Spacer(Modifier.height(10.dp))
                        Text(court.openHours, fontSize = 12.sp, color = InkSecondary)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            if (court.court.location.isNotBlank()) areaShort(court.court.location) else "",
                            fontSize = 11.5.sp,
                            color = InkTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            item { SectionLabel("时段明细") }

            items(court.slots) { slot ->
                SlotRow(
                    slot = slot,
                    selected = selected.any { it.start == slot.start },
                    onToggle = if (slot.state == SlotState.FREE) {
                        { toggle(slot) }
                    } else null,
                )
            }

            if (court.slots.isEmpty()) {
                item {
                    Text("该场地当天没有可显示的时段", fontSize = 12.5.sp, color = InkTertiary, modifier = Modifier.padding(8.dp))
                }
            }
        }

        val first = selected.firstOrNull()
        val last = selected.lastOrNull()
        if (first != null && last != null) {
            SelectionBar(
                count = selected.size,
                range = "${first.start}-${last.end}",
                limit = maxBlocks,
                amount = estimate,
                onClear = { selected = emptyList() },
                onBook = { bookError = null; confirmRange = first to last },
            )
        }
    }

    val target = confirmRange
    if (target != null) {
        val first = target.first
        val last = target.second
        AlertDialog(
            onDismissRequest = { if (!busy) confirmRange = null },
            shape = RoundedCornerShape(20.dp),
            containerColor = Surface,
            title = { Text("确认预约", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text(court.court.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Spacer(Modifier.height(4.dp))
                    Text("${court.date.fullCn()}  ${first.start}-${last.end}", fontSize = 13.sp, color = InkSecondary)
                    Spacer(Modifier.height(6.dp))
                    Text("连续 ${selected.size} 段 · 预约人 ${Repo.userName}", fontSize = 12.sp, color = InkSecondary)
                    if (estimate != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (estimate <= 0.0) "免费" else "金额 ¥%.2f".format(estimate),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (estimate <= 0.0) Success else Ink,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("提交后可在「我的预约」里取消；临近开始可能无法取消。", fontSize = 11.5.sp, color = InkTertiary)
                    if (bookError != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(bookError!!, fontSize = 12.5.sp, color = Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        bookError = null
                        scope.launch {
                            val start = "${court.date} ${first.start}:00"
                            val end = "${court.date} ${last.end}:00"
                            val result = runCatching {
                                withContext(Dispatchers.IO) { Repo.book(court.court, start, end) }
                            }
                            val occupyId = result.getOrNull()
                            if (occupyId == null) {
                                busy = false
                                bookError = result.exceptionOrNull()?.message ?: "预约失败"
                            } else {
                                bookedFee = runCatching {
                                    withContext(Dispatchers.IO) { Repo.feeInfo(court.court.id, occupyId) }
                                }.getOrNull()
                                ReminderScheduler.addOne(
                                    ctx = ctx,
                                    occupyId = occupyId,
                                    name = court.court.name,
                                    start = start,
                                    end = end,
                                    unpaid = bookedFee?.unpaid == true,
                                    amount = bookedFee?.amount ?: 0.0,
                                )
                                busy = false
                                confirmRange = null
                                selected = emptyList()
                                showSuccess = true
                            }
                        }
                    },
                ) {
                    if (busy) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp), color = Accent)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("确认预约", color = Accent)
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { confirmRange = null }) { Text("取消", color = InkSecondary) }
            },
        )
    }

    val pending = pendingPay
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { pendingPay = null },
            shape = RoundedCornerShape(20.dp),
            containerColor = Surface,
            title = { Text("选择支付方式", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "该笔账单在浏览器收银台可能提示「没有可用的支付方式」，用易校园 App 支付更稳定。",
                    fontSize = 12.5.sp,
                    color = InkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingPay = null
                    val amount = bookedFee?.amount ?: 0.0
                    if (openYixiaoyuanCashier(ctx, pending.cashierUrl)) {
                        // 直达收银台
                    } else if (openYixiaoyuanPay(ctx, amount, pending.tranNo)) {
                        showGuide = true
                    } else {
                        payError = "未检测到易校园 App，已用浏览器打开"
                        openInBrowser(ctx, pending.cashierUrl)
                    }
                }) { Text("打开易校园", color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingPay = null
                    openInBrowser(ctx, pending.cashierUrl)
                }) { Text("浏览器打开", color = InkSecondary) }
            },
        )
    }

    if (showGuide) {
        YixiaoyuanGuideDialog { showGuide = false }
    }

    if (showSuccess) {
        val fee = bookedFee
        AlertDialog(
            onDismissRequest = {
                showSuccess = false
                bookedFee = null
                cashierOpened = false
                onBooked()
            },
            shape = RoundedCornerShape(20.dp),
            containerColor = Surface,
            title = { Text("预约成功", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text("${court.court.name} ${court.date.cnDate()} 的时段已预约成功。", fontSize = 13.sp, color = InkSecondary)
                    if (fee != null && fee.amount > 0) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "本次费用 ¥%.2f（%s）".format(fee.amount, fee.payStatusText),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (fee.unpaid) Warn else Success,
                        )
                        if (fee.unpaid && fee.expired.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text("请于 ${fee.expired} 前完成支付", fontSize = 11.5.sp, color = InkTertiary)
                        }
                        if (cashierOpened) {
                            Spacer(Modifier.height(6.dp))
                            Text("已发起支付，完成后可在「我的预约」刷新状态。", fontSize = 11.5.sp, color = InkTertiary)
                        }
                        if (payError != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(payError!!, fontSize = 12.sp, color = Danger)
                        }
                    }
                }
            },
            confirmButton = {
                if (fee != null && fee.unpaid && fee.amount > 0 && !cashierOpened) {
                    TextButton(
                        enabled = !payBusy,
                        onClick = {
                            payBusy = true
                            payError = null
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { Repo.pay(fee, court.court.id) } }
                                    .onSuccess { order ->
                                        payBusy = false
                                        cashierOpened = true
                                        pendingPay = order
                                    }
                                    .onFailure { e ->
                                        payBusy = false
                                        payError = e.message ?: "发起支付失败"
                                    }
                            }
                        },
                    ) {
                        if (payBusy) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp), color = Accent)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("去支付", color = Accent)
                    }
                } else {
                    TextButton(onClick = {
                        showSuccess = false
                        bookedFee = null
                        cashierOpened = false
                        onBooked()
                    }) { Text(if (fee != null && fee.unpaid && fee.amount > 0) "稍后支付" else "知道了", color = Accent) }
                }
            },
            dismissButton = {
                if (fee != null && fee.unpaid && fee.amount > 0 && !cashierOpened) {
                    TextButton(onClick = {
                        showSuccess = false
                        bookedFee = null
                        onBooked()
                    }) { Text("稍后支付", color = InkSecondary) }
                }
            },
        )
    }
}

@Composable
private fun InfoStat(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color, letterSpacing = (-0.4).sp)
        Text(label, fontSize = 11.sp, color = InkTertiary)
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    range: String,
    limit: Int,
    amount: Double?,
    onClear: () -> Unit,
    onBook: () -> Unit,
) {
    Surface(color = Surface) {
        Column {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (limit > 0 && count >= limit) "已选 $count 段 · 已达上限 $limit 段" else "已选 $count 段",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                    )
                    Text(range, fontSize = 11.5.sp, color = InkTertiary)
                }
                if (amount != null) {
                    Text(
                        if (amount <= 0.0) "免费" else "¥%.2f".format(amount),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (amount <= 0.0) Success else Ink,
                        letterSpacing = (-0.3).sp,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                TextButton(onClick = onClear) { Text("清空", color = InkSecondary) }
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = onBook,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White),
                ) { Text("预约", fontSize = 14.sp) }
            }
        }
    }
}

@Composable
private fun SlotRow(slot: Slot, selected: Boolean, onToggle: (() -> Unit)?) {
    Surface(
        color = if (selected) AccentSoft else Surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) AccentSoft else Surface)
            .border(1.dp, if (selected) Accent else Hairline, RoundedCornerShape(14.dp))
            .then(if (onToggle != null) Modifier.clickable { onToggle() } else Modifier),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(slot.state.color()),
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        slot.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                        modifier = Modifier.width(100.dp),
                    )
                    Tag(slot.state.label(), slot.state.color(), slot.state.background())
                    Spacer(Modifier.width(10.dp))
                    when (slot.state) {
                        SlotState.BOOKED -> Text(
                            slot.who,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        SlotState.FREE -> Text(
                            if (selected) "已选" else "可预约",
                            fontSize = 12.5.sp,
                            color = if (selected) Accent else Success,
                        )

                        SlotState.PAST -> Text("已过期", fontSize = 12.5.sp, color = InkTertiary)
                        SlotState.LOCKED -> Text("不可预约", fontSize = 12.5.sp, color = Warn)
                    }
                }
                if (slot.state == SlotState.BOOKED && (slot.org.isNotBlank() || slot.account.isNotBlank())) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        listOfNotNull(slot.org.ifBlank { null }, slot.account.ifBlank { null }).joinToString(" · "),
                        fontSize = 11.sp,
                        color = InkTertiary,
                    )
                }
                if (slot.state == SlotState.LOCKED && slot.lockNote.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(slot.lockNote, fontSize = 11.sp, color = InkTertiary)
                }
            }
            if (onToggle != null) {
                Text(
                    if (selected) "✓" else "＋",
                    fontSize = 18.sp,
                    color = if (selected) Accent else InkTertiary,
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .padding(end = 14.dp),
                )
            }
        }
    }
}
