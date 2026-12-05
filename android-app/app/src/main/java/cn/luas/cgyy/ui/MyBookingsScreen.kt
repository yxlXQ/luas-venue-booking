package cn.luas.cgyy.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import cn.luas.cgyy.data.FeeInfo
import cn.luas.cgyy.data.MyBooking
import cn.luas.cgyy.data.PayOrder
import cn.luas.cgyy.data.Repo
import cn.luas.cgyy.reminder.ReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MyBookingsScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var list by remember { mutableStateOf<List<MyBooking>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var cancelTarget by remember { mutableStateOf<MyBooking?>(null) }
    var busy by remember { mutableStateOf(false) }
    var cancelError by remember { mutableStateOf<String?>(null) }

    var feeTarget by remember { mutableStateOf<MyBooking?>(null) }
    var feeLoading by remember { mutableStateOf(false) }
    var fee by remember { mutableStateOf<FeeInfo?>(null) }
    var feeError by remember { mutableStateOf<String?>(null) }
    var payBusy by remember { mutableStateOf(false) }
    var cashierOpened by remember { mutableStateOf(false) }
    var fees by remember { mutableStateOf<Map<String, FeeInfo>?>(null) }
    var pendingPay by remember { mutableStateOf<PayOrder?>(null) }
    var showGuide by remember { mutableStateOf(false) }
    var signTarget by remember { mutableStateOf<MyBooking?>(null) }
    var signBusy by remember { mutableStateOf(false) }
    var signError by remember { mutableStateOf<String?>(null) }

    BackHandler {
        when {
            signTarget != null -> if (!signBusy) signTarget = null
            cancelTarget != null -> if (!busy) cancelTarget = null
            pendingPay != null -> pendingPay = null
            showGuide -> showGuide = false
            feeTarget != null -> if (!payBusy) feeTarget = null
            else -> onBack()
        }
    }

    val lifecycleOwner = ctx as? LifecycleOwner
    var firstResume by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (firstResume) firstResume = false else tick++
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    fun openFee(item: MyBooking) {
        feeTarget = item
        fee = null
        feeError = null
        cashierOpened = false
        val cached = fees?.get(item.occupyId)
        if (cached != null) {
            fee = cached
            feeLoading = false
            return
        }
        feeLoading = true
        scope.launch {
            val f = runCatching {
                withContext(Dispatchers.IO) { Repo.feeInfo(item.infoId, item.occupyId, force = true) }
            }
            feeLoading = false
            if (f.isSuccess) {
                fee = f.getOrNull()
                if (fee == null) feeError = "这次预约没有账单（免费资源）"
            } else {
                feeError = f.exceptionOrNull()?.message ?: "读取账单失败"
            }
        }
    }

    LaunchedEffect(tick) {
        error = null
        try {
            list = withContext(Dispatchers.IO) { Repo.myBookings() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            list = null
            error = e.message ?: "读取失败"
        }
    }

    LaunchedEffect(list) {
        val items = list.orEmpty()
        val f = if (items.isEmpty()) emptyMap() else {
            runCatching { withContext(Dispatchers.IO) { Repo.feesFor(items, force = true) } }
                .getOrDefault(emptyMap())
        }
        fees = f
        ReminderScheduler.sync(ctx, items, f)
    }

    Column(Modifier.fillMaxSize().background(Canvas)) {
        ScreenHeader(
            title = "我的预约",
            onBack = onBack,
            actions = {
                IconButton(onClick = { tick++ }) {
                    Icon(Icons.Default.Refresh, "刷新", tint = Ink)
                }
            },
        )

        when {
            error != null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("读取失败", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Spacer(Modifier.height(6.dp))
                Text(error!!, fontSize = 12.5.sp, color = InkSecondary)
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { tick++ }) { Text("重试", color = Accent) }
            }

            list == null -> Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
                Spacer(Modifier.height(12.dp))
                Text("正在读取预约记录…", fontSize = 12.5.sp, color = InkSecondary)
            }

            list.orEmpty().isEmpty() -> Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("当前没有进行中的预约", fontSize = 13.sp, color = InkSecondary)
            }

            else -> {
                val data = list.orEmpty()
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(data, key = { it.occupyId }) { item ->
                        BookingCard(
                            item = item,
                            fee = fees?.get(item.occupyId),
                            feeLoading = fees == null,
                            inUse = item.inUse(),
                            onCancel = {
                                cancelError = null
                                cancelTarget = item
                            },
                            onSignOut = {
                                signError = null
                                signTarget = item
                            },
                            onFee = { openFee(item) },
                        )
                    }
                }
            }
        }
    }

    val target = cancelTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) cancelTarget = null },
            shape = RoundedCornerShape(20.dp),
            containerColor = Surface,
            title = { Text("取消预约", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text(target.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Spacer(Modifier.height(4.dp))
                    Text("${target.start} ~ ${target.end.substringAfter(" ")}", fontSize = 12.5.sp, color = InkSecondary)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (fees?.get(target.occupyId)?.paid == true) {
                            "取消后该时段重新开放，已支付金额将自动退回。"
                        } else {
                            "取消后该时段会重新开放。"
                        },
                        fontSize = 11.5.sp,
                        color = InkTertiary,
                    )
                    if (cancelError != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(cancelError!!, fontSize = 12.5.sp, color = Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        cancelError = null
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { Repo.cancel(target.occupyId) } }
                                .onSuccess {
                                    busy = false
                                    cancelTarget = null
                                    tick++
                                }
                                .onFailure {
                                    busy = false
                                    cancelError = it.message ?: "取消失败"
                                }
                        }
                    },
                ) {
                    if (busy) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp), color = Accent)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("确认取消", color = Danger)
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { cancelTarget = null }) { Text("返回", color = InkSecondary) }
            },
        )
    }

    val st = signTarget
    if (st != null) {
        AlertDialog(
            onDismissRequest = { if (!signBusy) signTarget = null },
            shape = RoundedCornerShape(20.dp),
            containerColor = Surface,
            title = { Text("确认签退", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text(st.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Spacer(Modifier.height(4.dp))
                    Text("${st.start} ~ ${st.end.substringAfter(" ")}", fontSize = 12.5.sp, color = InkSecondary)
                    Spacer(Modifier.height(8.dp))
                    Text("签退后本次使用结束，场地释放。", fontSize = 11.5.sp, color = InkTertiary)
                    if (signError != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(signError!!, fontSize = 12.5.sp, color = Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !signBusy,
                    onClick = {
                        signBusy = true
                        signError = null
                        scope.launch {
                            val r = runCatching {
                                withContext(Dispatchers.IO) { Repo.signOut(st.occupyId) }
                            }
                            signBusy = false
                            val result = r.getOrNull()
                            if (result == null) {
                                signError = r.exceptionOrNull()?.message ?: "签退失败"
                            } else if (result.ok) {
                                signTarget = null
                                tick++
                                Toast.makeText(ctx, result.message, Toast.LENGTH_SHORT).show()
                            } else {
                                signError = result.message
                            }
                        }
                    },
                ) {
                    if (signBusy) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp), color = Accent)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("确认签退", color = Accent)
                }
            },
            dismissButton = {
                TextButton(enabled = !signBusy, onClick = { signTarget = null }) { Text("返回", color = InkSecondary) }
            },
        )
    }

    val ft = feeTarget
    if (ft != null) {
        AlertDialog(
            onDismissRequest = { if (!payBusy) feeTarget = null },
            shape = RoundedCornerShape(20.dp),
            containerColor = Surface,
            title = { Text("预约账单", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text(ft.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Spacer(Modifier.height(3.dp))
                    Text("${ft.start} ~ ${ft.end.substringAfter(" ")}", fontSize = 11.5.sp, color = InkTertiary)

                    if (feeLoading) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp), color = Accent)
                            Spacer(Modifier.width(8.dp))
                            Text("正在读取账单…", fontSize = 12.sp, color = InkSecondary)
                        }
                    }

                    if (feeError != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(feeError!!, fontSize = 12.5.sp, color = Danger)
                    }

                    val f = fee
                    if (f != null) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "金额 ¥%.2f · %s".format(f.amount, f.payStatusText),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (f.unpaid) Warn else Success,
                        )
                        if (f.expired.isNotBlank() && f.unpaid) {
                            Spacer(Modifier.height(4.dp))
                            Text("支付截止：${f.expired}", fontSize = 11.5.sp, color = InkTertiary)
                        }
                        if (f.modes.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("支付方式：${f.modes.joinToString("、") { it.second }}", fontSize = 11.5.sp, color = InkTertiary)
                        }
                    }
                }
            },
            confirmButton = {
                val f = fee
                if (f != null && f.unpaid) {
                    TextButton(
                        enabled = !payBusy,
                        onClick = {
                            payBusy = true
                            feeError = null
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { Repo.pay(f, ft.infoId) } }
                                    .onSuccess { order ->
                                        payBusy = false
                                        cashierOpened = true
                                        pendingPay = order
                                    }
                                    .onFailure { e ->
                                        payBusy = false
                                        feeError = e.message ?: "发起支付失败"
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
                    TextButton(onClick = { feeTarget = null }) { Text("关闭", color = InkSecondary) }
                }
            },
            dismissButton = {
                if (fee != null && fee!!.unpaid) {
                    TextButton(onClick = { feeTarget = null }) { Text("稍后支付", color = InkSecondary) }
                }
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

            confirmButton = {
                TextButton(onClick = {
                    pendingPay = null
                    val amount = fee?.amount ?: 0.0
                    if (openYixiaoyuanCashier(ctx, pending.cashierUrl)) {
                        // 直达收银台
                    } else if (openYixiaoyuanPay(ctx, amount, pending.tranNo)) {
                        showGuide = true
                    } else {
                        feeError = "未检测到易校园 App，已用浏览器打开"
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
}

@Composable
private fun BookingCard(
    item: MyBooking,
    fee: FeeInfo?,
    feeLoading: Boolean,
    inUse: Boolean,
    onCancel: () -> Unit,
    onSignOut: () -> Unit,
    onFee: () -> Unit,
) {
    AppCard {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        item.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "${item.start.substring(5, 10)} ${item.start.substring(11, 16)}-${item.end.substring(11, 16)}",
                        fontSize = 12.5.sp,
                        color = InkSecondary,
                    )
                }
                Tag(item.status.ifBlank { "已预约" }, Success, SuccessSoft)
                Spacer(Modifier.width(6.dp))
                when {
                    feeLoading -> Tag("账单…", InkTertiary, MutedSoft)
                    fee == null -> Tag("无账单", InkTertiary, MutedSoft)
                    fee.unpaid -> Tag("待支付 ¥%.2f".format(fee.amount), Warn, WarnSoft)
                    fee.paid -> Tag("已支付", Success, SuccessSoft)
                    else -> Tag(fee.payStatusText, InkTertiary, MutedSoft)
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "账单 / 支付",
                    fontSize = 12.5.sp,
                    color = Accent,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onFee() }
                        .padding(horizontal = 2.dp, vertical = 8.dp),
                )
                Spacer(Modifier.weight(1f))
                if (inUse) {
                    Text(
                        "签退",
                        fontSize = 12.5.sp,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSignOut() }
                            .padding(horizontal = 2.dp, vertical = 8.dp),
                    )
                } else {
                    Text(
                        "取消预约",
                        fontSize = 12.5.sp,
                        color = Danger,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onCancel() }
                            .padding(horizontal = 2.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

private val BOOKING_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

private fun MyBooking.inUse(): Boolean {
    val s = runCatching { LocalDateTime.parse(start, BOOKING_DT) }.getOrNull() ?: return false
    val e = runCatching { LocalDateTime.parse(end, BOOKING_DT) }.getOrNull() ?: return false
    val now = LocalDateTime.now()
    return !now.isBefore(s) && now.isBefore(e)
}
