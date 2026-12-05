package cn.luas.cgyy

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import cn.luas.cgyy.ui.BrandBlue
import cn.luas.cgyy.ui.InkSoft
import cn.luas.cgyy.ui.PageBg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import cn.luas.cgyy.data.CourtDay
import cn.luas.cgyy.data.Repo
import cn.luas.cgyy.data.UserSession
import cn.luas.cgyy.ui.CgyyTheme
import cn.luas.cgyy.ui.DetailScreen
import cn.luas.cgyy.ui.HomeScreen
import cn.luas.cgyy.ui.LoginScreen
import cn.luas.cgyy.ui.MyBookingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repo.attach(applicationContext)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.WHITE,
                android.graphics.Color.WHITE,
            ),
        )
        cn.luas.cgyy.reminder.NotificationHelper.ensureChannel(this)
        setContent {
            CgyyTheme {
                App()
            }
        }
    }
}

@Composable
private fun App() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("cgyy", android.content.Context.MODE_PRIVATE) }
    var session by remember { mutableStateOf<UserSession?>(null) }
    var detail by remember { mutableStateOf<CourtDay?>(null) }
    var detailMaxBlocks by remember { mutableIntStateOf(0) }
    var showBookings by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var autoLoginDone by remember { mutableStateOf(false) }
    var showPermDialog by remember { mutableStateOf(false) }
    var showDisclaimer by remember { mutableStateOf(!prefs.getBoolean("disclaimer_ack", false)) }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    LaunchedEffect(session) {
        if (session != null && Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("notif_asked", false)) {
            val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) showPermDialog = true
        }
    }

    // 有「记住账号密码」时自动登录，避免从易校园返回后被杀进程又停在登录页
    LaunchedEffect(Unit) {
        if (autoLoginDone) return@LaunchedEffect
        val acc = prefs.getString("account", "").orEmpty()
        val pwd = prefs.getString("password", "").orEmpty()
        val remember = prefs.getBoolean("remember", false)
        if (remember && acc.isNotBlank() && pwd.isNotBlank()) {
            runCatching { withContext(Dispatchers.IO) { Repo.login(acc, pwd) } }
                .onSuccess { session = it }
        }
        autoLoginDone = true
    }

    val current = session
    when {
        current == null && !autoLoginDone -> Box(Modifier.fillMaxSize().background(PageBg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = BrandBlue, strokeWidth = 3.dp)
                Text("正在登录…", fontSize = 13.sp, color = InkSoft, modifier = Modifier.padding(top = 12.dp))
            }
        }
        current == null -> LoginScreen(prefs) { session = it }
        else -> Box(Modifier.fillMaxSize()) {
            HomeScreen(
                user = current,
                onOpen = { c, maxBlocks ->
                    detail = c
                    detailMaxBlocks = maxBlocks
                },
                onLogout = { session = null; detail = null; showBookings = false },
                onOpenBookings = { showBookings = true },
                reloadSignal = reload,
            )
            val opened = detail
            if (opened != null) {
                DetailScreen(
                    court = opened,
                    maxBlocks = detailMaxBlocks,
                    onBack = { detail = null },
                    onBooked = {
                        detail = null
                        reload++
                    },
                )
            }
            if (showBookings) {
                MyBookingsScreen(onBack = { showBookings = false })
            }
        }
    }

    if (showDisclaimer) {
        AlertDialog(
            onDismissRequest = {
                showDisclaimer = false
                prefs.edit().putBoolean("disclaimer_ack", true).apply()
            },
            title = { Text("免责声明") },
            text = {
                Text(
                    "本应用是个人开发的非官方客户端，与兰州文理学院官方没有任何关系，" +
                        "未获学校授权、委托或认可。\n\n" +
                        "仅限使用本人账号查询与预约。预约、支付、退款以学校系统的实际记录为准，" +
                        "因使用本应用产生的后果由使用者自行承担。\n\n" +
                        "请勿采集、留存或传播他人的预约信息与个人信息。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDisclaimer = false
                    prefs.edit().putBoolean("disclaimer_ack", true).apply()
                }) { Text("我知道了") }
            },
        )
    }

    if (showPermDialog) {        AlertDialog(
            onDismissRequest = {
                showPermDialog = false
                prefs.edit().putBoolean("notif_asked", true).apply()
            },
            title = { Text("开启通知") },
            text = { Text("预约成功、待支付会发通知提醒；不允许也能正常查询和预约。") },
            confirmButton = {
                TextButton(onClick = {
                    showPermDialog = false
                    prefs.edit().putBoolean("notif_asked", true).apply()
                    if (Build.VERSION.SDK_INT >= 33) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }) { Text("允许") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPermDialog = false
                    prefs.edit().putBoolean("notif_asked", true).apply()
                }) { Text("暂不") }
            },
        )
    }
}
