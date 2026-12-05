package cn.luas.cgyy.data

import android.util.Base64
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlin.random.Random

/** 业务/网络异常，message 直接展示给用户。 */
class ApiException(message: String) : Exception(message)

/** 登录态失效且无法自动重登。 */
class TokenExpiredException : Exception("登录状态已失效，请重新登录")

/**
 * 兰州文理学院资源预约系统（hzsun-resm）的 HTTP 客户端。
 *
 * 站点把请求参数和响应体包成「13 位随机串 + Base64 + 6 位随机串」，
 * 登录验证码接口直接返回明文答案，所以可以全接口完成登录。
 */
object Api {
    private const val BASE = "https://cgyy.luas.edu.cn/hzsun-resm/"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private const val CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

    private fun rand(n: Int) = buildString(n) {
        repeat(n) { append(CHARS[Random.nextInt(CHARS.length)]) }
    }

    /** 明文 -> 混淆串 */
    fun obf(value: String): String =
        rand(13) + Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP) + rand(6)

    fun getJson(path: String, token: String? = null): JSONObject {
        val raw = send(path, null, token)
        return parse(raw) ?: throw ApiException("响应无法解析：${raw.take(120)}")
    }

    fun postJson(path: String, body: JSONObject, token: String? = null): JSONObject {
        val raw = send(path, obf(body.toString()), token)
        return parse(raw) ?: throw ApiException("响应无法解析：${raw.take(120)}")
    }

    private fun send(path: String, body: String?, token: String?): String {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 45000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/json, text/plain, */*")
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            conn.setRequestProperty("Referer", "https://cgyy.luas.edu.cn/mobile/static/pages/login.html")
            if (!token.isNullOrEmpty()) conn.setRequestProperty("x-access-token", token)
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = readText(stream?.readBytes() ?: ByteArray(0))
            if (code !in 200..299) throw ApiException("网络请求失败（HTTP $code）")
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun readText(bytes: ByteArray): String =
        if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            GZIPInputStream(bytes.inputStream()).bufferedReader().use { it.readText() }
        } else {
            String(bytes, Charsets.UTF_8)
        }

    /** 响应体 -> JSONObject：先按明文 JSON 解，失败再按混淆格式解。 */
    fun parse(raw: String): JSONObject? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) runCatching { return JSONObject(trimmed) }

        var s = trimmed
        if (s.startsWith("\"") && s.endsWith("\"")) {
            runCatching {
                val v = JSONTokener(s).nextValue()
                if (v is String) s = v
            }
        }
        s = s.replace("\\n", "").replace("\n", "")
        for (pre in intArrayOf(13, 14, 12, 15)) {
            for (suf in intArrayOf(6, 5, 7, 4, 0)) {
                if (s.length <= pre + suf) continue
                val core = if (suf == 0) s.substring(pre) else s.substring(pre, s.length - suf)
                val txt = runCatching {
                    String(Base64.decode(core, Base64.DEFAULT), Charsets.UTF_8)
                }.getOrNull() ?: continue
                if (txt.trimStart().startsWith("{")) runCatching { return JSONObject(txt) }
            }
        }
        return null
    }
}
