package cn.luas.cgyy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.luas.cgyy.data.SlotState
import java.time.LocalDate

fun SlotState.color(): Color = when (this) {
    SlotState.BOOKED -> Danger
    SlotState.LOCKED -> Warn
    SlotState.FREE -> Success
    SlotState.PAST -> InkTertiary
}

fun SlotState.label(): String = when (this) {
    SlotState.BOOKED -> "已预约"
    SlotState.LOCKED -> "已锁定"
    SlotState.FREE -> "可预约"
    SlotState.PAST -> "已过期"
}

fun SlotState.background(): Color = when (this) {
    SlotState.BOOKED -> DangerSoft
    SlotState.LOCKED -> WarnSoft
    SlotState.FREE -> SuccessSoft
    SlotState.PAST -> MutedSoft
}

/** 页面顶栏：白底、细分隔线、左标题右操作 */
@Composable
fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Surface(color = Surface) {
        Column(Modifier.statusBarsPadding()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onBack() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("‹", fontSize = 26.sp, color = Ink, fontWeight = FontWeight.Medium)
                    }
                    Column(Modifier.padding(start = 4.dp).weight(1f)) {
                        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink, maxLines = 1)
                        if (subtitle != null) {
                            Text(subtitle, fontSize = 11.5.sp, color = InkSecondary, maxLines = 1)
                        }
                    }
                } else {
                    Column(Modifier.weight(1f)) {
                        Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Ink, letterSpacing = (-0.3).sp)
                        if (subtitle != null) {
                            Text(subtitle, fontSize = 12.sp, color = InkSecondary, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, content = actions)
            }
            Box(Modifier.fillMaxWidth().size(1.dp).background(Hairline))
        }
    }
}

/** 白底描边卡片，替代重阴影 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    shape: Int = 16,
    content: @Composable () -> Unit,
) {
    Surface(
        color = Surface,
        shape = RoundedCornerShape(shape.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, Hairline, RoundedCornerShape(shape.dp)),
        content = content,
    )
}

/** 选择胶囊 */
@Composable
fun Pill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) Ink else Surface
    val fg = if (selected) Color.White else InkSecondary
    Box(
        modifier
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .border(1.dp, if (selected) Ink else Hairline, RoundedCornerShape(9.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(text, fontSize = 12.5.sp, color = fg, maxLines = 1)
    }
}

/** 小标签 */
@Composable
fun Tag(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text, color = fg, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** 数值 + 说明 */
@Composable
fun StatCell(value: String, label: String, fg: Color, bg: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(value, color = fg, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
        Text(label, color = fg.copy(alpha = 0.8f), fontSize = 11.sp, modifier = Modifier.padding(top = 1.dp))
    }
}

@Composable
fun Dot(color: Color, size: Int = 8) {
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(50))
            .background(color),
    )
}

@Composable
fun SectionLabel(text: String, trailing: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 12.sp, color = InkSecondary, fontWeight = FontWeight.SemiBold)
        if (trailing != null) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                Text(trailing, fontSize = 11.sp, color = InkTertiary)
            }
        }
    }
}

fun LocalDate.cnWeekday(): String = "周" + "一二三四五六日"[dayOfWeek.value - 1]

fun LocalDate.cnDate(): String = "${monthValue}月${dayOfMonth}日"

fun LocalDate.fullCn(): String = "${year}年${monthValue}月${dayOfMonth}日 ${cnWeekday()}"
