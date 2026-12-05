package cn.luas.cgyy.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 业务仓库：登录、资源清单、某类场地某天的占用快照。
 * 网络请求在 [pool] 中并发执行，调用方需在 IO 线程上使用。
 */
object Repo {
    @Volatile
    var token: String = ""
        private set

    @Volatile
    var userName: String = ""
        private set

    @Volatile
    var userId: String = ""
        private set

    private var account: String = ""
    private var password: String = ""

    private const val TAG = "CGYY"
    private val pool = Executors.newFixedThreadPool(6)
    private val DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** 兼容 "8:00" / "08:00" / "08:00:00" 等写法 */
    private fun parseHM(raw: String): LocalTime? {
        val m = Regex("(\\d{1,2}):(\\d{2})").find(raw.trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val mi = m.groupValues[2].toIntOrNull() ?: return null
        return runCatching { LocalTime.of(h, mi) }.getOrNull()
    }

    @Volatile
    private var cachedResources: List<ResItem> = emptyList()

    @Volatile
    private var cachedAt: Long = 0L

    @Volatile
    private var cacheFile: File? = null

    /** 由 App 启动时调用，用于把资源清单缓存到磁盘，避免每次冷启动都翻页。 */
    fun attach(ctx: Context) {
        if (cacheFile != null) return
        cacheFile = File(ctx.filesDir, "resources.json")
        loadCached()
    }

    private fun loadCached() {
        val f = cacheFile ?: return
        if (!f.exists()) return
        runCatching {
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val arr = root.getJSONArray("items")
            val list = mutableListOf<ResItem>()
            for (i in 0 until arr.length()) {
                val x = arr.getJSONObject(i)
                list.add(ResItem(x.getString("id"), x.getString("name"), x.optString("type"), x.optString("loc")))
            }
            if (list.isNotEmpty()) {
                cachedResources = list
                cachedAt = root.optLong("at", 0L)
            }
        }.onFailure { Log.w(TAG, "cache load failed: ${it.message}") }
    }

    private fun persist() {
        val f = cacheFile ?: return
        runCatching {
            val arr = JSONArray()
            cachedResources.forEach { r ->
                arr.put(
                    JSONObject().put("id", r.id).put("name", r.name)
                        .put("type", r.type).put("loc", r.location),
                )
            }
            f.writeText(JSONObject().put("at", cachedAt).put("items", arr).toString(), Charsets.UTF_8)
        }.onFailure { Log.w(TAG, "cache save failed: ${it.message}") }
    }

    fun login(acc: String, pwd: String): UserSession {
        val cc = Api.getJson("sys/getCheckCode", token = "")
        if (cc.optInt("code", -1) != 0) throw ApiException(cc.optString("message", "验证码获取失败"))
        val r = cc.getJSONObject("result")
        val captcha = String(
            android.util.Base64.decode(r.getString("code"), android.util.Base64.DEFAULT),
            Charsets.UTF_8,
        )
        val body = JSONObject()
            .put("captcha", captcha)
            .put("checkKey", r.getString("key"))
            .put("password", pwd)
            .put("username", acc)
        val obj = Api.postJson("sys/loginNew", body, token = "")
        if (obj.optString("errCode") != "0000") {
            throw ApiException(obj.optString("customMess", "登录失败").ifBlank { "登录失败" })
        }
        val res = obj.getJSONObject("responseResult")
        token = res.optString("token")
        val sysUser = res.optJSONObject("sysUser")
        userId = sysUser?.optString("userId").orEmpty().ifBlank { acc }
        userName = sysUser?.optString("realname").orEmpty().ifBlank { acc }
        account = acc
        password = pwd
        return UserSession(token, userName)
    }

    fun logout() {
        token = ""
        userName = ""
        userId = ""
        account = ""
        password = ""
        cachedResources = emptyList()
        cachedAt = 0L
    }

    @Synchronized
    private fun relogin() {
        if (account.isBlank() || password.isBlank()) throw TokenExpiredException()
        token = ""
        login(account, password)
    }

    /** 统一的业务调用：401 自动重登一次，其他错误码抛异常。 */
    private fun call(block: (String) -> JSONObject): JSONObject {
        var obj = block(token)
        if (obj.optString("errCode") == "401") {
            relogin()
            obj = block(token)
            if (obj.optString("errCode") == "401") throw TokenExpiredException()
        }
        val code = obj.optString("errCode")
        if (code != "0000") {
            throw ApiException(obj.optString("customMess", "接口异常（$code）").ifBlank { "接口异常（$code）" })
        }
        return obj
    }

    private fun enc(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    /** 资源类型清单：名称 -> 资源数 */
    fun types(): List<Pair<String, Int>> {
        val obj = call { t ->
            Api.postJson(
                "resmanageinfo/queryList",
                JSONObject().put("type", "type").put("typeId", "").put("infoId", ""),
                t,
            )
        }
        val arr = obj.optJSONArray("responseResult") ?: return emptyList()
        val out = mutableListOf<Pair<String, Int>>()
        for (i in 0 until arr.length()) {
            val x = arr.getJSONObject(i)
            val name = x.optString("resOrTypeName")
            if (name.isNotBlank()) out.add(name to x.optInt("resTotalCount"))
        }
        return out
    }

    /** 全站资源清单（约 680 条），内存缓存 6 小时。 */
    fun allResources(force: Boolean = false): List<ResItem> {
        val fresh = System.currentTimeMillis() - cachedAt < 6 * 3600_000L
        if (!force && cachedResources.isNotEmpty() && fresh) return cachedResources

        val rootObj = call { t ->
            Api.postJson(
                "resmanageinfo/queryList",
                JSONObject().put("type", "res").put("typeId", "").put("infoId", ""),
                t,
            )
        }
        val rootArr = rootObj.optJSONArray("responseResult") ?: JSONArray()
        if (rootArr.length() == 0) throw ApiException("拿不到资源根节点")
        val root = rootArr.getJSONObject(0)
        val rootId = root.getString("resOrTypeId")
        val rootName = root.getString("resOrTypeName")

        val out = LinkedHashMap<String, ResItem>()
        var page = 1
        val today = LocalDate.now()
        while (page <= 40) {
            val q = listOf(
                "parentResId" to Api.obf(rootId),
                "typeId" to "",
                "type" to Api.obf("0"),
                "id" to Api.obf(rootId),
                "name" to Api.obf(rootName),
                "resName" to Api.obf(rootName),
                "enterType" to "res",
                "from" to "index",
                "fullScreen" to "",
                "limit" to Api.obf("300"),
                "offset" to Api.obf(page.toString()),
                "queryDate" to Api.obf("$today 00:00:00"),
                "queryTime" to Api.obf("${today.plusDays(1)} 23:59:59"),
                "resTypeId" to "",
                "status" to "",
                "t" to System.currentTimeMillis().toString(),
            ).joinToString("&") { "${it.first}=${enc(it.second)}" }

            val tPage = System.currentTimeMillis()
            var obj: JSONObject? = null
            var lastErr: Exception? = null
            for (attempt in 1..3) {
                try {
                    obj = call { t -> Api.getJson("resourceTypeStatus/queryPageForNew?$q", t) }
                    break
                } catch (e: Exception) {
                    lastErr = e
                    Log.w(TAG, "page $page attempt $attempt failed: ${e.message}")
                    Thread.sleep(400L * attempt)
                }
            }
            if (obj == null) throw lastErr ?: ApiException("资源清单读取失败")
            val pageObj = obj
            Log.d(TAG, "page $page -> ${pageObj.optJSONObject("responseResult")?.optJSONArray("rows")?.length()} rows in ${System.currentTimeMillis() - tPage}ms")
            val rr = pageObj.optJSONObject("responseResult") ?: break
            val rows = rr.optJSONArray("rows") ?: JSONArray()
            for (i in 0 until rows.length()) {
                val r = rows.getJSONObject(i)
                val id = r.optString("resId")
                if (id.isBlank()) continue
                out[id] = ResItem(
                    id = id,
                    name = r.optString("resName").ifBlank { "未命名场地" },
                    type = r.optString("resTypeName"),
                    location = r.optString("location"),
                )
            }
            val total = rr.optInt("total", 0)
            if (rows.length() == 0 || out.size >= total) break
            page++
        }
        if (out.isEmpty()) throw ApiException("资源清单为空")
        cachedResources = out.values.toList()
        cachedAt = System.currentTimeMillis()
        persist()
        return cachedResources
    }

    /** 某类场地某一天的完整占用快照。 */
    fun day(type: String, date: LocalDate, onProgress: (String) -> Unit = {}): DayResult {
        val t0 = System.currentTimeMillis()
        onProgress("正在读取场地清单…")
        val all = allResources().filter { it.type == type }.sortedWith(
            compareBy({ courtNo(it.name) }, { it.name }),
        )
        Log.d(TAG, "resources ${all.size} in ${System.currentTimeMillis() - t0}ms")
        if (all.isEmpty()) return DayResult(type, date, emptyList(), 0)
        val limited = all.take(40)
        val truncated = all.size - limited.size

        val startStr = "$date 00:00:00"
        val endStr = "${date.plusDays(1)} 00:00:00"
        onProgress("正在读取 ${limited.size} 个场地的时段与占用…")
        // 时段配置与占用记录并行取，避免串行叠加服务器延迟
        val blocksFuture = pool.submit(Callable { blocksFor(limited.first().id, date) })
        val occMap = parallel(limited) { r ->
            runCatching { occupancy(r.id, startStr, endStr) }
                .getOrElse { Log.w(TAG, "occupancy ${r.name} failed: ${it.message}"); emptyList() }
        }
        val blockInfo = blocksFuture.get(120, TimeUnit.SECONDS)
        val blocks = blockInfo.first
        val maxBlocks = blockInfo.second
        Log.d(TAG, "blocks ${blocks.size}, occ done after ${System.currentTimeMillis() - t0}ms")
        val parsedBlocks = blocks.mapNotNull { b ->
            val s = parseHM(b.start) ?: return@mapNotNull null
            val e = parseHM(b.end) ?: return@mapNotNull null
            Triple(b, s, e)
        }
        // 只有仍存在空闲时段的场地才需要再查锁定规则，减少一半请求
        val needLock = limited.filter { r ->
            val orders = occMap[r.id].orEmpty()
            parsedBlocks.any { (_, s, e) ->
                orders.none { it.overlaps(LocalDateTime.of(date, s), LocalDateTime.of(date, e)) }
            }
        }
        onProgress("正在核对 ${needLock.size} 个场地的锁定规则…")
        val lockMap = if (needLock.isEmpty()) emptyMap() else parallel(needLock) { r ->
            runCatching { locks(r.id, startStr, endStr) }
                .getOrElse { Log.w(TAG, "locks ${r.name} failed: ${it.message}"); emptyList() }
        }
        Log.d(TAG, "locks done after ${System.currentTimeMillis() - t0}ms")

        val now = LocalDateTime.now()
        val courts = limited.map { court ->
            val orders = occMap[court.id].orEmpty()
            val rules = lockMap[court.id].orEmpty()
            val slots = mutableListOf<Slot>()
            parsedBlocks.forEach { (_, s, e) ->
                val bStart = LocalDateTime.of(date, s)
                val bEnd = LocalDateTime.of(date, e)
                val label = s.format(HM) to e.format(HM)
                val hit = orders.firstOrNull { it.overlaps(bStart, bEnd) }
                when {
                    hit != null -> slots.add(
                        Slot(label.first, label.second, SlotState.BOOKED, hit.who, hit.account, hit.org),
                    )

                    else -> {
                        val rule = rules.firstOrNull { it.covers(date, bStart, bEnd) }
                        slots.add(
                            when {
                                rule != null -> Slot(label.first, label.second, SlotState.LOCKED, lockNote = rule.describe())
                                bEnd <= now -> Slot(label.first, label.second, SlotState.PAST)
                                else -> Slot(label.first, label.second, SlotState.FREE)
                            },
                        )
                    }
                }
            }
            // 模板时段之外的特殊占用（如临时活动）也补进来
            orders.forEach { o ->
                if (slots.none { it.start == o.start.format(HM) }) {
                    slots.add(
                        Slot(
                            start = o.start.format(HM),
                            end = o.end.format(HM),
                            state = SlotState.BOOKED,
                            who = o.who,
                            account = o.account,
                            org = o.org,
                        ),
                    )
                }
            }
            CourtDay(court, date, slots.sortedBy { it.start })
        }
        return DayResult(type, date, courts, truncated, maxBlocks)
    }

    private fun courtNo(name: String): Int =
        Regex("(\\d+)").find(name)?.value?.toIntOrNull() ?: 9999

    private fun blocksFor(infoId: String, date: LocalDate): Pair<List<TimeBlock>, Int> {
        val list = runCatching {
            val q = "dateTime=${enc(Api.obf(date.format(DATE)))}&infoId=${enc(Api.obf(infoId))}" +
                "&t=${System.currentTimeMillis()}"
            val obj = call { t -> Api.getJson("subManageTimeConfig/selectTimeBlock?$q", t) }
            val arr = obj.optJSONArray("responseResult") ?: JSONArray()
            val out = mutableListOf<TimeBlock>()
            var maxBlocks = 0
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                maxBlocks = maxOf(maxBlocks, item.optInt("maxBlockNum", 0))
                val blocks = item.optJSONArray("resUseTimeBlockInfoList") ?: continue
                for (j in 0 until blocks.length()) {
                    val b = blocks.getJSONObject(j)
                    val s = b.optString("blockStartTime").take(5)
                    val e = b.optString("blockEndTime").take(5)
                    if (s.isNotBlank() && e.isNotBlank() && out.none { it.start == s && it.end == e }) {
                        out.add(TimeBlock(s, e))
                    }
                }
            }
            out to maxBlocks
        }.getOrDefault(emptyList<TimeBlock>() to 0)
        val blocks = if (list.first.isEmpty()) {
            (8 until 22).map { TimeBlock("$it:00", "${it + 1}:00") }
        } else {
            list.first
        }
        return blocks.sortedBy { it.start } to list.second
    }

    private fun occupancy(id: String, start: String, end: String): List<Order> {
        val q = "id=${enc(Api.obf(id))}&startDateStr=${enc(Api.obf(start))}" +
            "&endDateStr=${enc(Api.obf(end))}&t=${System.currentTimeMillis()}"
        val obj = call { t -> Api.getJson("sub/occupy/queryResUseOccupyByResId?$q", t) }
        val arr = obj.optJSONArray("responseResult") ?: return emptyList()
        val out = mutableListOf<Order>()
        for (i in 0 until arr.length()) {
            val x = arr.getJSONObject(i)
            val s = runCatching { LocalDateTime.parse(x.optString("occupyTimeStart"), DT) }.getOrNull() ?: continue
            val e = runCatching { LocalDateTime.parse(x.optString("occupyTimeEnd"), DT) }.getOrNull() ?: continue
            out.add(
                Order(
                    start = s,
                    end = e,
                    who = x.optString("realName").ifBlank { x.optString("userName") },
                    account = x.optString("userName"),
                    org = x.optString("orgName"),
                ),
            )
        }
        return out
    }

    private fun locks(id: String, start: String, end: String): List<LockRule> {
        val q = "infoId=${enc(Api.obf(id))}&startTime=${enc(Api.obf(start))}" +
            "&endTime=${enc(Api.obf(end))}&t=${System.currentTimeMillis()}"
        val obj = call { t -> Api.getJson("resUseLockTime/queryLockTime?$q", t) }
        val arr = obj.optJSONArray("responseResult") ?: return emptyList()
        val out = mutableListOf<LockRule>()
        for (i in 0 until arr.length()) {
            val x = arr.getJSONObject(i)
            val weeks = x.optString("lockWeek")
                .split(',', '，', ' ')
                .mapNotNull { it.trim().toIntOrNull() }
            val st = parseHM(x.optString("lockStartTime"))
                ?: continue
            val et = parseHM(x.optString("lockEndTime"))
                ?: continue
            val sd = runCatching { LocalDate.parse(x.optString("lockStartDate").take(10)) }.getOrNull()
            val ed = runCatching { LocalDate.parse(x.optString("lockEndDate").take(10)) }.getOrNull()
            out.add(
                LockRule(
                    weeks = weeks,
                    startDate = sd,
                    endDate = ed,
                    startTime = st,
                    endTime = et,
                    reason = x.optString("lockReason"),
                ),
            )
        }
        return out
    }

    private fun <T> parallel(items: List<ResItem>, block: (ResItem) -> T): Map<String, T> {
        val futures = items.map { r -> pool.submit(Callable { r.id to block(r) }) }
        val map = HashMap<String, T>()
        futures.forEach { f ->
            val (id, value) = f.get(120, TimeUnit.SECONDS)
            map[id] = value
        }
        return map
    }

    // ---------------- 预约 / 取消 ----------------
    private val rulesCache = java.util.concurrent.ConcurrentHashMap<String, BookingRules>()

    /** 某场地的预约规则（缓存） */
    fun rules(courtId: String): BookingRules = rulesCache.getOrPut(courtId) {
        val obj = call { t ->
            Api.getJson(
                "subManageTimeConfig/queryManageTimeConfigRuleByResId?id=${enc(Api.obf(courtId))}" +
                    "&t=${System.currentTimeMillis()}",
                t,
            )
        }
        val vo = obj.optJSONObject("responseResult")?.optJSONObject("subManageTimeConfigVo")
        BookingRules(
            timeChooseType = vo?.optString("timeChooseType").orEmpty().ifBlank { "1" },
            minAdvanceMin = minutesOf(vo?.optString("useMinTime")),
            maxAdvanceMin = minutesOf(vo?.optString("useMaxTime")),
            earlyCancelMin = minutesOf(vo?.optString("earlyCancelTime")),
        )
    }

    private fun minutesOf(json: String?): Int {
        if (json.isNullOrBlank()) return 0
        return runCatching {
            val o = JSONObject(json)
            o.optInt("day") * 1440 + o.optInt("hours") * 60 + o.optInt("minutes")
        }.getOrDefault(0)
    }

    /** 提交预约，返回 occupyId */
    fun book(court: ResItem, start: String, end: String): String {
        val r = rules(court.id)
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val s = runCatching { LocalDateTime.parse(start, fmt) }
            .getOrElse { throw ApiException("时间格式不对：$start") }
        val now = LocalDateTime.now()
        if (r.minAdvanceMin > 0 && s.isBefore(now.plusMinutes(r.minAdvanceMin.toLong()))) {
            throw ApiException("最早需提前 ${r.minAdvanceMin} 分钟预约")
        }
        if (r.maxAdvanceMin > 0 && s.isAfter(now.plusMinutes(r.maxAdvanceMin.toLong()))) {
            val days = r.maxAdvanceMin / 1440
            throw ApiException(if (days > 0) "只能预约 ${days} 天内的时段" else "超出可预约范围")
        }
        val payload = JSONObject()
            .put(
                "users",
                JSONArray().put(
                    JSONObject()
                        .put("jobNum", account)
                        .put("userId", userId)
                        .put("contact", "")
                        .put("checked", false),
                ),
            )
            .put("jobNum", account)
            .put("userId", userId)
            .put("contact", "")
            .put("applyRemark", "")
            .put("infoId", court.id)
            .put("occupyId", "")
            .put("occupyTimeStart", start)
            .put("occupyTimeEnd", end)
            .put("occupyType", "1")
            .put("resUseType", "0")
            .put("timeChooseType", r.timeChooseType)
            .put("isInvite", "0")
            .put("location", court.location)
            .put("msgLeadTime", JSONArray())
            .put("leaveUsers", JSONArray())
            .put("auditUserIds", JSONArray())
        val obj = call { t -> Api.postJson("sub/occupy/doOccupy", payload, t) }
        val rr = obj.optJSONObject("responseResult") ?: throw ApiException("预约成功但没有返回记录")
        return rr.optString("occupyId")
    }

    /** 取消预约 */
    fun cancel(occupyId: String) {
        feeCache.remove(occupyId)
        val obj = call { t ->
            Api.postJson("sub/occupy/cancelOccupy", JSONObject().put("occupyId", occupyId), t)
        }
        if (obj.optInt("responseResult", 0) == 0) {
            throw ApiException(obj.optString("customMess", "取消失败"))
        }
    }

    /** 我的预约（当前用户、未结束） */
    fun myBookings(): List<MyBooking> {
        if (userId.isBlank()) return emptyList()
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        val now = LocalDateTime.now()

        fun page(offset: Int): Pair<Int, org.json.JSONArray> {
            val q = "limit=${enc(Api.obf("50"))}&offset=${enc(Api.obf(offset.toString()))}" +
                "&userId=${enc(Api.obf(userId))}&t=${System.currentTimeMillis()}"
            val obj = call { t -> Api.getJson("subUseRecord/queryReservationRecord?$q", t) }
            val rr = obj.optJSONObject("responseResult")
            val total = rr?.optInt("total", 0) ?: 0
            return total to (rr?.optJSONArray("rows") ?: JSONArray())
        }

        // 记录按开始时间升序，进行中的预约在最后几页
        val (total, _) = page(1)
        val pageSize = 50
        val pages = ((total + pageSize - 1) / pageSize).coerceAtLeast(1)
        val out = mutableListOf<MyBooking>()
        for (p in listOf(pages, pages - 1).distinct().filter { it >= 1 }) {
            val (_, rows) = page(p)
            for (i in 0 until rows.length()) {
                val x = rows.getJSONObject(i)
                val end = runCatching { LocalDateTime.parse(x.optString("recordTimeEnd"), fmt) }
                    .getOrNull() ?: continue
                if (end.isBefore(now)) continue
                val status = x.optString("recordUseStatus")
                if (status.contains("取消") || status.contains("释放") || status.contains("驳回")) continue
                out.add(
                    MyBooking(
                        occupyId = x.optString("occupyId"),
                        infoId = x.optString("infoId"),
                        name = x.optString("infoName"),
                        start = x.optString("recordTimeStart"),
                        end = x.optString("recordTimeEnd"),
                        status = status,
                        location = x.optString("location"),
                    ),
                )
            }
        }
        return out.sortedBy { it.start }
    }

    // ---------------- 签退 ----------------
    /** 普通用户签退的 signEventMode；2026-12-05 用真实预约验证：mode=2 返回「操作成功」 */
    const val SIGN_OUT_MODE = 2

    data class SignOutResult(val ok: Boolean, val message: String)

    fun signOut(occupyId: String, mode: Int = SIGN_OUT_MODE): SignOutResult {
        val obj = call { t ->
            Api.postJson(
                "sign-manage-event-record/signOut",
                JSONObject().put("occupyId", occupyId).put("signEventMode", mode),
                t,
            )
        }
        val code = obj.optString("errCode")
        val msg = obj.optString("customMess").ifBlank {
            if (code == "0000") "已签退" else "签退失败"
        }
        return SignOutResult(code == "0000", msg)
    }

    // ---------------- 计费规则 / 金额预估 ----------------
    private val chargeCache = java.util.concurrent.ConcurrentHashMap<String, List<ChargeRule>>()

    /** 某场地的计费规则；失败返回空表 */
    fun chargeRules(infoId: String): List<ChargeRule> {
        chargeCache[infoId]?.let { return it }
        val obj = call { t ->
            Api.getJson(
                "chargeManageItemConfig/getByInfoId?infoId=${enc(Api.obf(infoId))}&t=${System.currentTimeMillis()}",
                t,
            )
        }
        val arr = obj.optJSONArray("responseResult") ?: return emptyList()
        // 计费标准按登录账号的人群返回；返回多条时无法确定适用哪一条，宁可不显示金额
        if (arr.length() != 1) return emptyList()
        val out = mutableListOf<ChargeRule>()
        for (i in 0 until arr.length()) {
            val list = arr.getJSONObject(i).optJSONArray("chargeManageTimeConfigVo") ?: continue
            for (j in 0 until list.length()) {
                val c = list.getJSONObject(j)
                val amount = c.optString("chargeAmount").toDoubleOrNull() ?: continue
                val parts = c.optString("chargeTimes").split("~")
                if (parts.size != 2) continue
                val s = parseHM(parts[0]) ?: continue
                val e = parseHM(parts[1]) ?: continue
                val weeks = c.optString("chargeWeek").split(",").mapNotNull { it.trim().toIntOrNull() }
                out.add(ChargeRule(weeks, s, e, amount, c.optString("chargeTimeUnit")))
            }
        }
        chargeCache[infoId] = out
        return out
    }

    /** 按小时计费规则估算所选时段金额；无规则时返回 null */
    fun estimateFee(rules: List<ChargeRule>, date: LocalDate, slots: List<Slot>): Double? {
        if (rules.isEmpty() || slots.isEmpty()) return null
        var total = 0.0
        var matched = false
        slots.forEach { slot ->
            val s = parseHM(slot.start) ?: return@forEach
            val e = parseHM(slot.end) ?: return@forEach
            val minutes = java.time.Duration.between(s, e).toMinutes().coerceAtLeast(0)
            val rule = rules.firstOrNull { r ->
                (r.weeks.isEmpty() || date.dayOfWeek.value in r.weeks) &&
                    !s.isBefore(r.start) && s.isBefore(r.end)
            } ?: return@forEach
            matched = true
            total += if (rule.unit == "2") rule.amount else rule.amount * (minutes / 60.0)
        }
        return if (matched) total else null
    }

    // ---------------- 账单 / 支付 / 退款 ----------------
    private data class FeeEntry(val fee: FeeInfo?, val at: Long)

    private val feeCache = java.util.concurrent.ConcurrentHashMap<String, FeeEntry>()
    private const val FEE_TTL_MS = 15_000L

    /** 批量取账单（我的预约列表用），失败的条目跳过 */
    fun feesFor(bookings: List<MyBooking>, force: Boolean = true): Map<String, FeeInfo> {
        val futures = bookings.map { b ->
            pool.submit(Callable {
                b.occupyId to runCatching { feeInfo(b.infoId, b.occupyId, force) }.getOrNull()
            })
        }
        val out = HashMap<String, FeeInfo>()
        futures.forEach { f ->
            val (id, fee) = f.get(120, TimeUnit.SECONDS)
            if (fee != null) out[id] = fee
        }
        return out
    }

    /** 某次预约对应的账单；免费资源返回 null */
    fun feeInfo(infoId: String, occupyId: String, force: Boolean = false): FeeInfo? {
        val now = System.currentTimeMillis()
        if (!force) {
            feeCache[occupyId]?.let { if (now - it.at < FEE_TTL_MS) return it.fee }
        }
        val obj = runCatching {
            call { t ->
                Api.getJson(
                    "chargeManageUseFee/selectChargeManageUseFeeInfoIdAndUserId" +
                        "?infoId=${enc(Api.obf(infoId))}&occupyId=${enc(Api.obf(occupyId))}" +
                        "&userId=${enc(Api.obf(userId))}&t=${System.currentTimeMillis()}",
                    t,
                )
            }
        }.getOrNull() ?: return null
        val rr = obj.optJSONObject("responseResult")
        if (rr == null) {
            feeCache[occupyId] = FeeEntry(null, now)
            return null
        }
        val modes = mutableListOf<Pair<String, String>>()
        rr.optJSONObject("chargeModeMap")?.let { m ->
            rr.optString("chargeMode").split(",").forEach { code ->
                val label = m.optString(code)
                if (label.isNotBlank()) modes.add(code to label)
            }
        }
        val status = rr.optString("feePayStatus")
        val feeInfo = FeeInfo(
            feeOrderId = rr.optString("feeOrderId"),
            amount = rr.optDouble("feeOrderAmount", 0.0),
            payStatus = status,
            payStatusText = when (status) {
                "0" -> "待支付"
                "1" -> "已支付"
                else -> "未知"
            },
            expired = rr.optString("feeOrderExpiredDate"),
            modes = modes,
            name = rr.optString("infoName"),
            typeName = rr.optString("typeName"),
            timeRange = "${rr.optString("recordTimeStart")} ~ ${rr.optString("recordTimeEnd")}",
        )
        feeCache[occupyId] = FeeEntry(feeInfo, now)
        return feeInfo
    }

    /** 发起支付，返回收银台地址和平台订单号 */
    fun pay(fee: FeeInfo, infoId: String): PayOrder {
        val mode = fee.modes.firstOrNull()?.first ?: "5"
        val payload = JSONObject()
            .put("feeOrderId", fee.feeOrderId)
            .put("payMode", mode)
            .put("productName", fee.name)
            .put("tranType", fee.typeName)
            .put("userNo", account)
            .put("equipmentType", "h5")
            .put("infoId", infoId)
            .put("userId", userId)
        val obj = call { t -> Api.postJson("pay/createOrder", payload, t) }
        val rr = obj.optJSONObject("responseResult") ?: throw ApiException("创建支付单失败")
        val url = rr.optString("cashier_url").ifBlank { rr.optString("return_url") }
        if (url.isBlank()) throw ApiException("没有拿到收银台地址")
        return PayOrder(url, rr.optString("tran_no"))
    }

}
