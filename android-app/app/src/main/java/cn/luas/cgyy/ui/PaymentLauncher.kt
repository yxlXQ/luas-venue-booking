package cn.luas.cgyy.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val YIXIAOYUAN_PACKAGES = listOf(
    "cn.com.yunma.yischool.app",
    "cn.com.yunma.school.app",
    "com.yunma.yischool",
    "cn.com.yunma.yischool",
)

/** 尝试打开易校园 App，返回是否成功 */
fun openYixiaoyuan(ctx: Context): Boolean {
    for (pkg in YIXIAOYUAN_PACKAGES) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: continue
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(intent) }.isSuccess) return true
    }
    return false
}

/**
 * 尝试用易校园 App 的支付协议直接打开这笔账单。
 * 协议来自收银台页面: native://app.yunmazhihui.com/?ope=pay&amount=..&tran_no=..&type=..
 */
/**
 * 直接把收银台页面塞进易校园的 WebView 打开。
 * 实测易校园注册了 `pay.xiaofubao.com://school?url=` 这个 scheme（SplashActivity 接收，
 * 转发给内部 WebActivity），所以外部 App 可以把任意 URL 递进它的 WebView —— 这正是
 * 让账单直接在易校园环境里打开支付页的关键。
 */
fun openYixiaoyuanCashier(ctx: Context, cashierUrl: String): Boolean {
    if (!isYixiaoyuanInstalled(ctx)) return false
    val enc = java.net.URLEncoder.encode(cashierUrl, "UTF-8")
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("pay.xiaofubao.com://school?url=$enc"))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    YIXIAOYUAN_PACKAGES.firstOrNull {
        runCatching { ctx.packageManager.getLaunchIntentForPackage(it) }.getOrNull() != null
    }?.let { intent.setPackage(it) }
    return runCatching { ctx.startActivity(intent) }.isSuccess
}

fun openYixiaoyuanPay(ctx: Context, amount: Double, tranNo: String): Boolean {
    // 说明：收银台里的 native://app.yunmazhihui.com/?ope=pay... 是 App 内 WebView 的 JS 桥，
    // 不是系统级 scheme（易校园只注册了 yischool/yunma 等，且不带支付参数），
    // 因此这里直接拉起易校园 App，让用户在 App 内完成这笔缴费。
    if (!isYixiaoyuanInstalled(ctx)) return false
    return openYixiaoyuan(ctx)
}

fun isYixiaoyuanInstalled(ctx: Context): Boolean =
    YIXIAOYUAN_PACKAGES.any { pkg ->
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess
    }

/** 用系统浏览器打开收银台 */
fun openInBrowser(ctx: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    ctx.startActivity(intent)
}

/** 打开易校园后的操作指引 */
@Composable
fun YixiaoyuanGuideDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("在易校园里完成缴费", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text("易校园已打开，请按下面路径找到这笔账单：", fontSize = 13.sp, color = InkSoft)
                Spacer(androidx.compose.ui.Modifier.height(8.dp))
                Text("① 首页点「资源预约」", fontSize = 13.sp, color = Ink)
                Text("② 进入「我的预约」", fontSize = 13.sp, color = Ink)
                Text("③ 找到待支付账单，完成支付", fontSize = 13.sp, color = Ink)
                Spacer(androidx.compose.ui.Modifier.height(8.dp))
                Text(
                    "付款后回到本应用，在「我的预约」点右上角刷新即可看到已支付。",
                    fontSize = 11.5.sp,
                    color = InkSoft,
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("知道了") } },
    )
}
