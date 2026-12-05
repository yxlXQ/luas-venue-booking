package cn.luas.cgyy.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import cn.luas.cgyy.data.CourtDay
import cn.luas.cgyy.data.DayResult
import cn.luas.cgyy.data.Repo
import cn.luas.cgyy.data.SlotState
import cn.luas.cgyy.data.UserSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

private const val STATUS_ALL = "ALL"
private const val STATUS_FREE = "FREE"
private const val STATUS_BOOKED = "BOOKED"
private const val STATUS_LOCKED = "LOCKED"

@Composable
fun HomeScreen(
    user: UserSession,
    onOpen: (CourtDay, Int) -> Unit,
    onLogout: () -> Unit,
    onOpenBookings: () -> Unit,
    reloadSignal: Int,
) {
    val ctx = LocalContext.current
    var lastBackAt by remember { mutableStateOf(0L) }
    BackHandler {
        val now = System.currentTimeMillis()
        if (now - lastBackAt < 2000) {
            (ctx as? android.app.Activity)?.finish()
        } else {
            lastBackAt = now
            Toast.makeText(ctx, "再按一次退出应用", Toast.LENGTH_SHORT).show()
        }
    }

    var types by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    var selectedType by rememberSaveable { mutableStateOf("羽毛球场") }
    var selectedArea by rememberSaveable { mutableStateOf<String?>(null) }
    var dayOffset by rememberSaveable { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<DayResult?>(null) }
    var loading by remember { mutableStateOf(true) }
    var hint by remember { mutableStateOf("正在读取场地清单…") }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var startMin by rememberSaveable { mutableIntStateOf(0) }
    var endMin by rememberSaveable { mutableIntStateOf(24 * 60) }
    var statusFilter by rememberSaveable { mutableStateOf(STATUS_ALL) }
    var minStreak by rememberSaveable { mutableIntStateOf(0) }

    val date = remember(dayOffset) { LocalDate.now().plusDays(dayOffset.toLong()) }
    val areas = remember(result) { result?.courts?.map { it.court.location }?.distinct().orEmpty() }

    LaunchedEffect(selectedType) {
        selectedArea = null
        statusFilter = STATUS_ALL
    }
    LaunchedEffect(areas) {
        if (selectedArea != null && selectedArea !in areas) selectedArea = null
    }

    val view = remember(result, startMin, endMin, selectedArea) {
        result?.let { r ->
            r.copy(
                courts = r.courts
                    .filter { selectedArea == null || it.court.location == selectedArea }
                    .mapNotNull { it.within(startMin, endMin) },
            )
        }
    }
    val rangeHours = ((endMin - startMin) / 60).coerceIn(1, 24)
    val maxStreak = remember(view, rangeHours) {
        val cap = view?.maxBlocks?.takeIf { it > 0 } ?: rangeHours
        minOf(rangeHours, cap)
    }
    LaunchedEffect(maxStreak) {
        if (minStreak > maxStreak) minStreak = maxStreak
    }
    val streakFiltered = remember(view, minStreak) {
        when {
            view == null -> null
            minStreak <= 0 -> view
            else -> view.copy(courts = view.courts.filter { it.maxFreeStreakHours() >= minStreak })
        }
    }
    LaunchedEffect(minStreak) {
        if (minStreak > 0) statusFilter = STATUS_ALL
    }
    val shown = remember(streakFiltered, statusFilter) {
        when (statusFilter) {
            STATUS_FREE -> streakFiltered?.copy(courts = streakFiltered.courts.filter { it.free > 0 })
            STATUS_BOOKED -> streakFiltered?.copy(courts = streakFiltered.courts.filter { it.booked > 0 })
            STATUS_LOCKED -> streakFiltered?.copy(courts = streakFiltered.courts.filter { it.locked > 0 })
            else -> streakFiltered
        }
    }
    val groups = remember(shown, selectedArea) { groupByArea(shown?.courts.orEmpty()) }

    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { Repo.types() } }
            .onSuccess { list ->
                if (list.isNotEmpty()) {
                    types = list
                    if (list.none { it.first == selectedType }) selectedType = list.first().first
                }
            }
    }

    LaunchedEffect(selectedType, dayOffset, tick, reloadSignal) {
        loading = true
        error = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                Repo.day(selectedType, LocalDate.now().plusDays(dayOffset.toLong())) { hint = it }
            }
            result = loaded
            if (types.isNotEmpty()) {
                types = types.map { (name, count) ->
                    if (name == selectedType) name to loaded.courts.size else name to count
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result = null
            val msg = e.message.orEmpty()
            error = if (msg.isBlank() || msg.contains("timeout", true) || msg.contains("timed out", true)) {
                "网络超时：服务器响应较慢，请重试"
            } else {
                msg.ifBlank { "读取失败" }
            }
        }
        loading = false
    }

    fun share() {
        val r = shown ?: return
        val text = buildString {
            appendLine("兰文理场馆占用 · ${r.date.fullCn()} · ${r.type}")
            r.courts.forEach { c ->
                appendLine("${c.court.name}：空闲 ${c.free} · 已约 ${c.booked} · 锁定 ${c.locked}（${c.openHours}）")
            }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        ctx.startActivity(Intent.createChooser(intent, "分享占用情况"))
    }

    Column(Modifier.fillMaxSize().background(Canvas)) {
        ScreenHeader(
            title = "场馆占用",
            subtitle = "兰州文理学院 · ${user.realName}",
            actions = {
                IconButton(onClick = onOpenBookings) {
                    Icon(Icons.Default.DateRange, "我的预约", tint = Ink)
                }
                IconButton(onClick = { tick++ }) {
                    Icon(Icons.Default.Refresh, "刷新", tint = Ink)
                }
                IconButton(onClick = { share() }) {
                    Icon(Icons.Default.Share, "分享", tint = Ink)
                }
                IconButton(onClick = { Repo.logout(); onLogout() }) {
                    Icon(Icons.Default.ExitToApp, "退出登录", tint = Ink)
                }
            },
        )

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                FilterPanel(
                    types = types,
                    selectedType = selectedType,
                    onSelectType = { selectedType = it },
                    areas = areas,
                    selectedArea = selectedArea,
                    onSelectArea = { selectedArea = it },
                    dayOffset = dayOffset,
                    onSelectDay = { dayOffset = it },
                    date = date,
                    startMin = startMin,
                    endMin = endMin,
                    onTimeRange = { s, e -> startMin = s; endMin = e },
                    minStreak = minStreak,
                    maxStreak = maxStreak,
                    onStreak = { minStreak = it },
                )
            }

            if (view != null && minStreak == 0) {
                item {
                    val base = streakFiltered ?: view!!
                    SummaryStrip(
                        courts = base.courts.size,
                        freeCourts = base.courts.count { it.free > 0 },
                        bookedCourts = base.courts.count { it.booked > 0 },
                        lockedCourts = base.courts.count { it.locked > 0 },
                        selected = statusFilter,
                        onSelect = { statusFilter = it },
                        showFree = minStreak <= 0,
                    )
                }
                if (view!!.truncated > 0) {
                    item {
                        Text(
                            "该类共 ${view!!.courts.size + view!!.truncated} 个场地，仅显示前 ${view!!.courts.size} 个",
                            fontSize = 11.sp,
                            color = InkTertiary,
                        )
                    }
                }
            }

            when {
                loading -> item { LoadingBlock(hint) }
                error != null -> item { ErrorBlock(error!!) { tick++ } }
                shown?.courts?.isEmpty() == true -> item {
                    EmptyBlock(
                        when {
                            result?.courts?.isEmpty() == true -> "该类型下没有场地"
                            minStreak > 0 -> "没有连续 $minStreak 小时空闲的场地"
                            statusFilter != STATUS_ALL -> "该状态下没有场地"
                            else -> "该时段没有可显示的场地"
                        },
                    )
                }
                else -> {
                    groups.forEach { (area, courts) ->
                        if (selectedArea == null) {
                            item(key = "area-$area") { SectionLabel(areaName(area)) }
                        }
                        items(courts, key = { it.court.id }) { court ->
                            CourtCard(court) { onOpen(court, view?.maxBlocks ?: 0) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterPanel(
    types: List<Pair<String, Int>>,
    selectedType: String,
    onSelectType: (String) -> Unit,
    areas: List<String>,
    selectedArea: String?,
    onSelectArea: (String?) -> Unit,
    dayOffset: Int,
    onSelectDay: (Int) -> Unit,
    date: LocalDate,
    startMin: Int,
    endMin: Int,
    onTimeRange: (Int, Int) -> Unit,
    minStreak: Int,
    maxStreak: Int,
    onStreak: (Int) -> Unit,
) {
    var showTimeDialog by remember { mutableStateOf(false) }
    val presets = listOf(
        Triple("全天", 0, 24 * 60),
        Triple("上午", 8 * 60, 12 * 60),
        Triple("下午", 12 * 60, 18 * 60),
        Triple("晚上", 18 * 60, 22 * 60),
    )
    val isPreset = presets.any { it.second == startMin && it.third == endMin }

    AppCard {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text("场地类型", fontSize = 11.5.sp, color = InkTertiary, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(types) { (name, count) ->
                    Pill(
                        text = "$name $count",
                        selected = name == selectedType,
                        onClick = { onSelectType(name) },
                    )
                }
            }

            if (areas.size > 1) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("区域", fontSize = 11.5.sp, color = InkTertiary, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            Pill("全部区域", selectedArea == null, onClick = { onSelectArea(null) })
                        }
                        items(areas) { area ->
                            Pill(
                                text = areaShort(area),
                                selected = selectedArea == area,
                                onClick = { onSelectArea(area) },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("日期", fontSize = 11.5.sp, color = InkTertiary, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(12.dp))
                Surface(color = MutedSoft, shape = RoundedCornerShape(10.dp)) {
                    Row(Modifier.padding(3.dp)) {
                        listOf(0, 1, 2).forEach { off ->
                            val sel = dayOffset == off
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) Surface else Color.Transparent)
                                    .clickable { onSelectDay(off) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    when (off) { 0 -> "今天"; 1 -> "明天"; else -> "后天" },
                                    fontSize = 12.sp,
                                    color = if (sel) Ink else InkSecondary,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("${date.cnDate()} ${date.cnWeekday()}", fontSize = 12.sp, color = InkSecondary)
            }

            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
            Spacer(Modifier.height(12.dp))

            Text("时段", fontSize = 11.5.sp, color = InkTertiary, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(presets) { (label, s, e) ->
                    Pill(label, startMin == s && endMin == e, onClick = { onTimeRange(s, e) })
                }
                item {
                    Pill(
                        text = if (isPreset) "自定义" else "${fmtMin(startMin)}-${fmtMin(endMin)}",
                        selected = !isPreset,
                        onClick = { showTimeDialog = true },
                    )
                }
            }

            if (maxStreak > 0) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("连续空闲", fontSize = 11.5.sp, color = InkTertiary, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    Box {
                        var expanded by remember { mutableStateOf(false) }
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .border(1.dp, Hairline, RoundedCornerShape(9.dp))
                                .clickable { expanded = true }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (minStreak == 0) "不限" else "$minStreak 小时",
                                fontSize = 12.5.sp,
                                color = if (minStreak == 0) InkSecondary else Ink,
                                fontWeight = if (minStreak == 0) FontWeight.Normal else FontWeight.SemiBold,
                            )
                            Text("  ▾", fontSize = 11.sp, color = InkTertiary)
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            (0..maxStreak).forEach { h ->
                                DropdownMenuItem(
                                    text = { Text(if (h == 0) "不限" else "$h 小时") },
                                    onClick = {
                                        onStreak(h)
                                        expanded = false
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTimeDialog) {
        TimeRangeDialog(
            startMin = startMin,
            endMin = endMin,
            onDismiss = { showTimeDialog = false },
            onConfirm = { s, e ->
                onTimeRange(s, e)
                showTimeDialog = false
            },
        )
    }
}

@Composable
private fun SummaryStrip(
    courts: Int,
    freeCourts: Int,
    bookedCourts: Int,
    lockedCourts: Int,
    selected: String,
    onSelect: (String) -> Unit,
    showFree: Boolean = true,
) {
    AppCard {
        Row(
            Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SummaryItem("全部", "$courts", Ink, selected == STATUS_ALL) { onSelect(STATUS_ALL) }
            Box(Modifier.width(1.dp).height(26.dp).background(Hairline))
            if (showFree) {
                SummaryItem("空闲", "$freeCourts", Success, selected == STATUS_FREE) { onSelect(STATUS_FREE) }
                Box(Modifier.width(1.dp).height(26.dp).background(Hairline))
            }
            SummaryItem("已约", "$bookedCourts", Danger, selected == STATUS_BOOKED) { onSelect(STATUS_BOOKED) }
            Box(Modifier.width(1.dp).height(26.dp).background(Hairline))
            SummaryItem("锁定", "$lockedCourts", Warn, selected == STATUS_LOCKED) { onSelect(STATUS_LOCKED) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SummaryItem(
    label: String,
    value: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MutedSoft else Color.Transparent)
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            value,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            letterSpacing = (-0.4).sp,
        )
        Text(
            label,
            fontSize = 11.sp,
            color = if (selected) Ink else InkTertiary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
}

@Composable
private fun CourtCard(court: CourtDay, onClick: () -> Unit) {
    Surface(
        color = Surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(1.dp, Hairline, RoundedCornerShape(16.dp))
            .clickable { onClick() },
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        court.court.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        court.openHours,
                        fontSize = 11.sp,
                        color = InkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Tag(
                    text = if (court.free > 0) "空闲 ${court.free} 段" else "已满",
                    fg = if (court.free > 0) Success else Danger,
                    bg = if (court.free > 0) SuccessSoft else DangerSoft,
                )
            }
            Spacer(Modifier.height(11.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                court.slots.forEach { slot ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(slot.state.color()),
                    )
                }
                if (court.slots.isEmpty()) {
                    Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(PastBg))
                }
            }
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val next = court.nextFree
                Text(
                    if (next != null) "下一空闲 ${next.start}" else "今日无空闲",
                    fontSize = 11.sp,
                    color = if (next != null) Accent else InkTertiary,
                )
                Spacer(Modifier.weight(1f))
                Text("已约 ${court.booked} · 锁定 ${court.locked}", fontSize = 11.sp, color = InkTertiary)
            }
        }
    }
}

@Composable
private fun LoadingBlock(hint: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(12.dp))
        Text(hint, fontSize = 12.5.sp, color = InkSecondary)
    }
}

@Composable
private fun ErrorBlock(message: String, onRetry: () -> Unit) {
    AppCard {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("读取失败", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Spacer(Modifier.height(6.dp))
            Text(message, fontSize = 12.5.sp, color = InkSecondary, lineHeight = 18.sp)
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onRetry,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink),
            ) { Text("重试") }
        }
    }
}

@Composable
private fun EmptyBlock(message: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, fontSize = 13.sp, color = InkTertiary)
    }
}

@Composable
fun Legend() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(SlotState.FREE, SlotState.BOOKED, SlotState.LOCKED, SlotState.PAST).forEach { st ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(st.color(), 7)
                Spacer(Modifier.width(4.dp))
                Text(st.label(), fontSize = 10.5.sp, color = InkTertiary)
            }
        }
    }
}

private fun fmtMin(total: Int): String = "%02d:%02d".format(total / 60, total % 60)

private fun minuteOf(t: String): Int {
    val m = Regex("(\\d{1,2}):(\\d{2})").find(t) ?: return 0
    return (m.groupValues[1].toIntOrNull() ?: 0) * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
}

private fun CourtDay.within(startMin: Int, endMin: Int): CourtDay? {
    val kept = slots.filter { minuteOf(it.start) < endMin && minuteOf(it.end) > startMin }
    return if (kept.isEmpty()) null else copy(slots = kept)
}

private fun groupByArea(courts: List<CourtDay>): List<Pair<String, List<CourtDay>>> {
    val map = LinkedHashMap<String, MutableList<CourtDay>>()
    courts.forEach { map.getOrPut(it.court.location) { mutableListOf() }.add(it) }
    return map.entries.map { it.key to it.value }
}

private fun areaName(loc: String): String {
    val parts = loc.split(">").filter { it.isNotBlank() }
    return when {
        parts.size >= 2 -> parts.drop(1).joinToString(" · ")
        parts.size == 1 -> parts[0]
        else -> "未标注区域"
    }
}

internal fun areaShort(loc: String): String {
    val last = loc.split(">").lastOrNull().orEmpty()
    val m = Regex("（(.+?)）").find(last)
    return m?.groupValues?.get(1) ?: last
}

@Composable
private fun TimeRangeDialog(
    startMin: Int,
    endMin: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    var s by remember { mutableIntStateOf(startMin) }
    var e by remember { mutableIntStateOf(endMin) }

    fun setStart(v: Int) {
        s = v.coerceIn(0, 23 * 60 + 30)
        if (e <= s) e = (s + 30).coerceAtMost(24 * 60)
    }

    fun setEnd(v: Int) {
        e = v.coerceIn(s + 30, 24 * 60)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        containerColor = Surface,
        title = { Text("选择时段", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        fmtMin(s),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = Ink,
                        letterSpacing = (-0.4).sp,
                    )
                    Text(" – ", fontSize = 20.sp, color = InkTertiary)
                    Text(
                        fmtMin(e),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = Ink,
                        letterSpacing = (-0.4).sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(durationText(e - s), fontSize = 11.5.sp, color = InkTertiary)
                }
                Spacer(Modifier.height(14.dp))
                TimeRow("开始", s, onMinus = { setStart(s - 30) }, onPlus = { setStart(s + 30) })
                Spacer(Modifier.height(8.dp))
                TimeRow("结束", e, onMinus = { setEnd(e - 30) }, onPlus = { setEnd(e + 30) })
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(s, e) }) { Text("确定", color = Accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = InkSecondary) }
        },
    )
}

@Composable
private fun TimeRow(label: String, minutes: Int, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, color = InkTertiary, modifier = Modifier.width(40.dp))
        StepButton("−", onMinus)
        Text(
            fmtMin(minutes),
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = Ink,
            modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        StepButton("＋", onPlus)
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MutedSoft)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 18.sp, color = Ink)
    }
}

private fun durationText(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        m == 0 -> "$h 小时"
        h == 0 -> "$m 分钟"
        else -> "$h 小时 $m 分"
    }
}

private fun CourtDay.maxFreeStreakHours(): Int {
    var best = 0
    var run = 0
    var prevEnd: String? = null
    slots.sortedBy { it.start }.forEach { s ->
        val minutes = minuteOf(s.end) - minuteOf(s.start)
        run = if (s.state == SlotState.FREE) {
            if (prevEnd == s.start) run + minutes else minutes
        } else {
            0
        }
        prevEnd = s.end
        if (run > best) best = run
    }
    return best / 60
}
