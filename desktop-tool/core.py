# -*- coding: utf-8 -*-
"""核心接口客户端：兰州文理学院资源预约系统（hzsun-resm）。

设计要点
--------
* 站点所有业务接口都要求请求头 `x-access-token`（JWT，约 30 分钟有效）。
* 请求参数与响应体都是「随机前缀(13) + base64(内容) + 随机后缀(6)」的混淆格式，
  这里统一用 obf()/deobf() 处理。
* 登录页验证码接口 /sys/getCheckCode 直接把答案以 base64 返回，所以可以全接口登录，
  不需要在页面上识别图片。
* 浏览器只当"传输层"用：在本机起一个 headless Edge，页面停在站点同源地址上，
  所有请求都用 page.evaluate(fetch) 发出去，避免跨域。
"""
from __future__ import annotations

import base64
import json
import queue
import re
import random
import string
import threading
import time
from datetime import datetime, timedelta

CHARS = string.ascii_letters + string.digits


# --------------------------------------------------------------------------- #
# 混淆 / 解混淆
# --------------------------------------------------------------------------- #
def obf(value) -> str:
    """明文 -> 混淆串（随机13 + base64 + 随机6）"""
    return (
        "".join(random.choice(CHARS) for _ in range(13))
        + base64.b64encode(str(value).encode("utf-8")).decode()
        + "".join(random.choice(CHARS) for _ in range(6))
    )


def deobf(value: str) -> str:
    """混淆串 -> 明文（长度不是标准组合时原样返回）"""
    from urllib.parse import unquote

    v = unquote(value or "")
    for pre in (13, 14, 12, 15):
        for suf in (6, 5, 7, 0, 4):
            t = v[pre:len(v) - suf] if suf else v[pre:]
            if not t:
                continue
            try:
                s = base64.b64decode(t + "=" * ((-len(t)) % 4), validate=False).decode("utf-8")
            except Exception:
                continue
            if s and all(c.isprintable() for c in s):
                return s
    return v


def parse_body(raw: str):
    """响应体 -> dict（先按混淆解，失败再当普通 JSON）"""
    if not isinstance(raw, str):
        return None
    raw = raw.strip()
    if raw.startswith("{"):
        try:
            return json.loads(raw)
        except Exception:
            pass
    for pre in (13, 14, 12, 15):
        for suf in (6, 5, 7, 4, 0):
            t = raw[pre:len(raw) - suf] if suf else raw[pre:]
            t = t.replace("\n", "").replace("\\n", "")
            try:
                txt = base64.b64decode(t + "=" * ((-len(t)) % 4), validate=False).decode("utf-8").strip()
            except Exception:
                continue
            if txt.startswith("{") and txt.endswith("}"):
                try:
                    return json.loads(txt)
                except Exception:
                    continue
    return None


# --------------------------------------------------------------------------- #
# 单例引擎：一个后台线程持有 Playwright，串行处理命令
# --------------------------------------------------------------------------- #
class Engine:
    """负责浏览器与接口调用的后台线程。GUI 通过 submit/events 与之通信。"""

    ORIGIN = "https://cgyy.luas.edu.cn"
    BASE = ORIGIN + "/hzsun-resm/"
    LOGIN_PAGE = ORIGIN + "/mobile/static/pages/login.html"

    def __init__(self):
        self.cmds: "queue.Queue[tuple]" = queue.Queue()
        self.events: "queue.Queue[tuple]" = queue.Queue()
        self._thread = threading.Thread(target=self._run, daemon=True)
        self._pw = None
        self._browser = None
        self._ctx = None
        self._page = None
        self.token: str = ""
        self.user: dict = {}
        self._exp: float = 0.0
        self._thread.start()

    # ---------------- 外部 API ----------------
    def submit(self, name: str, **kw):
        self.cmds.put((name, kw))

    def emit(self, kind: str, **kw):
        self.events.put((kind, kw))

    def stop(self):
        self.cmds.put(("__stop__", {}))

    # ---------------- 线程主体 ----------------
    def _run(self):
        while True:
            name, kw = self.cmds.get()
            if name == "__stop__":
                self._shutdown()
                return
            try:
                if name == "login":
                    self._login_flow(**kw)
                elif name == "scrape":
                    self._scrape_flow(**kw)
                elif name == "reload_scope":
                    self.emit("scope", tree=self.list_scope())
            except Exception as exc:  # noqa: BLE001
                self.emit("error", message=f"{type(exc).__name__}: {exc}")

    # ---------------- 浏览器 ----------------
    def _ensure_browser(self):
        if self._page:
            return
        from playwright.sync_api import sync_playwright

        self._pw = sync_playwright().start()
        self._browser = self._pw.chromium.launch(channel="msedge", headless=True,
                                                 args=["--disable-blink-features=AutomationControlled"])
        self._ctx = self._browser.new_context(viewport={"width": 1280, "height": 860})
        self._page = self._ctx.new_page()
        self._page.goto(self.LOGIN_PAGE + "?unionid=&schoolCode=", wait_until="domcontentloaded", timeout=60000)
        self._page.wait_for_timeout(1200)

    def _shutdown(self):
        try:
            if self._browser:
                self._browser.close()
            if self._pw:
                self._pw.stop()
        except Exception:
            pass
        self._page = None
        self._browser = None
        self._pw = None

    def _fetch(self, url: str, token: str | None = None) -> str:
        """同源 GET，返回原始响应文本"""
        self._ensure_browser()
        return self._page.evaluate(
            """async ([u, t]) => {
                const opt = t ? {headers: {'x-access-token': t}} : {};
                const res = await fetch(u, opt);
                return await res.text();
            }""",
            [url, token or ""],
        )

    def _post(self, url: str, payload: dict, token: str | None = None) -> str:
        self._ensure_browser()
        body = obf(json.dumps(payload, ensure_ascii=False))
        return self._page.evaluate(
            """async ([u, b, t]) => {
                const headers = {'Content-Type': 'application/json;charset=UTF-8'};
                if (t) headers['x-access-token'] = t;
                const res = await fetch(u, {method: 'POST', headers, body: b});
                return await res.text();
            }""",
            [url, body, token or ""],
        )

    def _get_json(self, path: str, token: str | None = None) -> dict:
        raw = self._fetch(self.BASE + path, token if token is not None else self.token)
        obj = parse_body(raw)
        if obj is None:
            raise RuntimeError(f"响应无法解析：{raw[:160]}")
        return obj

    def _post_json(self, path: str, payload: dict, token: str | None = None) -> dict:
        raw = self._post(self.BASE + path, payload, token if token is not None else self.token)
        obj = parse_body(raw)
        if obj is None:
            raise RuntimeError(f"响应无法解析：{raw[:160]}")
        return obj

    # ---------------- 登录 ----------------
    def _login_flow(self, user: str, password: str):
        self.emit("log", message="正在获取验证码 …")
        cc = self._get_json("sys/getCheckCode", token="")
        if cc.get("code") != 0:
            raise RuntimeError(f"验证码接口异常：{cc.get('message')}")
        cap = base64.b64decode(cc["result"]["code"]).decode("utf-8")
        key = cc["result"]["key"]
        self.emit("log", message=f"验证码：{cap}（接口直接返回，自动填入）")

        body = {"captcha": cap, "checkKey": key, "password": password, "username": user}
        obj = self._post_json("sys/loginNew", body, token="")
        if obj.get("errCode") != "0000":
            raise RuntimeError(f"登录失败：{obj.get('customMess') or obj.get('errCode')}")
        res = obj["responseResult"]
        self.token = res.get("token") or ""
        self.user = res.get("sysUser") or {}
        exp = 0
        try:
            payload = self.token.split(".")[1]
            payload += "=" * ((-len(payload)) % 4)
            exp = json.loads(base64.urlsafe_b64decode(payload)).get("exp", 0)
        except Exception:
            pass
        self._exp = exp
        self.emit("login_ok", user=self.user, token_exp=exp)
        self.emit("log", message=f"登录成功：{self.user.get('realname') or user}")

    def _relogin_if_needed(self, user: str, password: str):
        if user and password:
            self.emit("log", message="token 失效，正在重新登录 …")
            self._login_flow(user, password)

    # ---------------- 资源枚举 ----------------
    def list_scope(self) -> dict:
        """返回 {类型: [(区域路径, 资源数)]} 供界面展示；同时缓存类型清单"""
        obj = self._post_json("resmanageinfo/queryList", {"type": "type", "typeId": "", "infoId": ""})
        types = [(x["resOrTypeName"], x["resOrTypeId"], x.get("resTotalCount"))
                 for x in (obj.get("responseResult") or [])]
        return {"types": types}

    def list_resources(self, limit: int = 100) -> list[dict]:
        """全量资源（叶子）：queryPageForNew 从根节点翻页，681 条左右"""
        root = None
        obj = self._post_json("resmanageinfo/queryList", {"type": "res", "typeId": "", "infoId": ""})
        for x in obj.get("responseResult") or []:
            root = x
            break
        if not root:
            raise RuntimeError("拿不到根节点")

        root_id, root_name = root["resOrTypeId"], root["resOrTypeName"]
        out, page, total = [], 1, None
        while True:
            p = [
                ("parentResId", obf(root_id)), ("typeId", ""), ("type", obf("0")), ("id", obf(root_id)),
                ("name", obf(root_name)), ("resName", obf(root_name)), ("enterType", "res"),
                ("from", "index"), ("fullScreen", ""),
                ("limit", obf(str(limit))), ("offset", obf(str(page))),
                ("queryDate", obf("2026-01-01 00:00:00")), ("queryTime", obf("2027-01-01 00:00:00")),
                ("resTypeId", ""), ("status", ""), ("t", str(int(time.time() * 1000))),
            ]
            obj = self._get_json("resourceTypeStatus/queryPageForNew?" +
                                 "&".join(f"{k}={v}" for k, v in p))
            if obj.get("errCode") != "0000":
                raise RuntimeError(f"资源列表接口异常：{obj.get('customMess')}")
            rr = obj.get("responseResult") or {}
            rows = rr.get("rows") or []
            total = rr.get("total")
            out.extend(rows)
            if not rows or (total is not None and len(out) >= int(total)) or page > 200:
                break
            page += 1
        # 去重（按 resId）
        seen, uniq = set(), []
        for r in out:
            rid = r.get("resId")
            if rid and rid not in seen:
                seen.add(rid)
                uniq.append(r)
        return uniq

    # ---------------- 预约数据 ----------------
    def occupancy_for(self, res_ids: list[str], start: str, end: str) -> dict[str, list]:
        """批量取占用记录：一次 evaluate 里并发 fetch"""
        self._ensure_browser()
        urls = []
        for rid in res_ids:
            urls.append(
                self.BASE + "sub/occupy/queryResUseOccupyByResId?"
                f"id={obf(rid)}&startDateStr={obf(start)}&endDateStr={obf(end)}"
                f"&t={int(time.time() * 1000)}"
            )
        raws = self._page.evaluate(
            """async ([urls, t]) => {
                const out = [];
                const one = async (u) => {
                    try {
                        const res = await fetch(u, {headers: {'x-access-token': t}});
                        return await res.text();
                    } catch (e) { return ''; }
                };
                const CHUNK = 6;
                for (let i = 0; i < urls.length; i += CHUNK) {
                    const part = await Promise.all(urls.slice(i, i + CHUNK).map(one));
                    out.push(...part);
                }
                return out;
            }""",
            [urls, self.token],
        )
        result = {}
        for rid, raw in zip(res_ids, raws):
            obj = parse_body(raw)
            result[rid] = (obj or {}).get("responseResult") or []
        return result

    def lock_for(self, res_ids: list[str], start: str, end: str) -> dict[str, list]:
        self._ensure_browser()
        urls = [
            self.BASE + "resUseLockTime/queryLockTime?"
            f"infoId={obf(rid)}&startTime={obf(start)}&endTime={obf(end)}&t={int(time.time() * 1000)}"
            for rid in res_ids
        ]
        raws = self._page.evaluate(
            """async ([urls, t]) => {
                const one = async (u) => { try {
                    const res = await fetch(u, {headers: {'x-access-token': t}});
                    return await res.text(); } catch (e) { return ''; } };
                const out = [];
                for (let i = 0; i < urls.length; i += 6) {
                    out.push(...await Promise.all(urls.slice(i, i + 6).map(one)));
                }
                return out;
            }""",
            [urls, self.token],
        )
        return {rid: (parse_body(raw) or {}).get("responseResult") or []
                for rid, raw in zip(res_ids, raws)}

    # ---------------- 锁定规则解析 ----------------
    WEEK_CN = "一二三四五六日"

    @staticmethod
    def _lock_weeks(rec) -> list[int]:
        return [int(x) for x in re.split(r"[,，\s]+", str(rec.get("lockWeek") or "")) if x.isdigit()]

    def _lock_spans(self, rec, start_dt: datetime, end_dt: datetime) -> list[tuple]:
        """锁定规则落在 [start_dt, end_dt] 内的实际时段列表"""
        s_date, e_date = rec.get("lockStartDate"), rec.get("lockEndDate") or rec.get("lockStartDate")
        st = (rec.get("lockStartTime") or "00:00")[:5]
        et = (rec.get("lockEndTime") or "23:59")[:5]
        try:
            d0 = datetime.strptime(s_date, "%Y-%m-%d")
            d1 = datetime.strptime(e_date, "%Y-%m-%d")
            h1, m1 = int(st[:2]), int(st[3:5])
            h2, m2 = int(et[:2]), int(et[3:5])
        except Exception:
            return []
        out = []
        weeks = self._lock_weeks(rec)
        if weeks:
            d = max(d0, start_dt.replace(hour=0, minute=0, second=0, microsecond=0))
            d_limit = min(d1, end_dt)
            while d <= d_limit:
                if (d.weekday() + 1) in weeks:
                    a = d.replace(hour=h1, minute=m1)
                    b = d.replace(hour=h2, minute=m2)
                    if b <= a:
                        b += timedelta(days=1)
                    if b > start_dt and a < end_dt:
                        out.append((a, b))
                d += timedelta(days=1)
        else:
            a = d0.replace(hour=h1, minute=m1)
            b = d1.replace(hour=h2, minute=m2)
            if b <= a:
                b += timedelta(days=1)
            if b > start_dt and a < end_dt:
                out.append((a, b))
        return out

    def _lock_desc(self, rec) -> str:
        times = f"{rec.get('lockStartTime')}-{rec.get('lockEndTime')}"
        rng = f"{rec.get('lockStartDate')}~{rec.get('lockEndDate')}"
        reason = rec.get("lockReason") or "未注明"
        weeks = self._lock_weeks(rec)
        if weeks:
            head = "、".join(f"周{self.WEEK_CN[w - 1]}" for w in weeks if 1 <= w <= 7)
        else:
            head = "指定日期"
        return f"{head} {times}（{rng}，原因：{reason}）"

    # ---------------- 抓取主流程 ----------------
    def _scrape_flow(self, user: str = "", password: str = "", days: int = 3,
                     start: str | None = None, end: str | None = None,
                     with_locks: bool = False, limit_types: list[str] | None = None):
        t0 = time.time()
        # token 提前过期就重新登录
        if self._exp and time.time() > self._exp - 120 and user and password:
            self._relogin_if_needed(user, password)
        self.emit("log", message="枚举资源 …")
        resources = self.list_resources()
        if limit_types:
            want = set(limit_types)
            resources = [r for r in resources
                         if (r.get("resTypeName") or "") in want
                         or (not r.get("resTypeName")
                             and any(t in (r.get("location") or "") for t in want))]
        total = len(resources)
        self.emit("log", message=f"共 {total} 个资源")
        self.emit("progress", value=0, total=total, label=f"0/{total}")

        if not start or not end:
            start = (start or datetime.now().strftime("%Y-%m-%d 00:00:00"))
            end = (end or (datetime.now() + timedelta(days=days)).strftime("%Y-%m-%d 00:00:00"))
        self.emit("log", message=f"时间窗：{start} ~ {end}")

        occ_all: dict[str, list] = {}
        lock_all: dict[str, list] = {}
        batch = 24
        for i in range(0, total, batch):
            chunk = [r["resId"] for r in resources[i:i + batch]]
            got = self.occupancy_for(chunk, start, end)
            occ_all.update(got)
            done = min(i + batch, total)
            self.emit("progress", value=done, total=total, label=f"{done}/{total}")
            if done % 120 == 0 or done == total:
                self.emit("log", message=f"已抓取 {done}/{total}")

        # 没有占用记录的场地，再查一次锁定规则，用来区分「无人预约」和「已锁定」
        empty_ids = [r["resId"] for r in resources if not occ_all.get(r["resId"])]
        if empty_ids:
            self.emit("log", message=f"核对 {len(empty_ids)} 个空闲场地的锁定配置 …")
            for i in range(0, len(empty_ids), 24):
                lock_all.update(self.lock_for(empty_ids[i:i + 24], start, end))

        rows = []
        for r in resources:
            rid = r["resId"]
            recs = occ_all.get(rid) or []
            if recs:
                for rec in recs:
                    rows.append({
                        "类型": r.get("resTypeName") or "",
                        "场地": r.get("resName") or "",
                        "位置": r.get("location") or "",
                        "日期": (rec.get("occupyTimeStart") or "")[:10],
                        "开始": (rec.get("occupyTimeStart") or "")[11:16],
                        "结束": (rec.get("occupyTimeEnd") or "")[11:16],
                        "状态": "已预约",
                        "预约人": rec.get("realName") or "",
                        "账号": rec.get("userName") or "",
                        "单位/班级": rec.get("orgName") or "",
                        "备注": "",
                        "类型码": rec.get("occupyType") or "",
                        "记录ID": rec.get("occupyId") or "",
                    })
            else:
                sdt = datetime.strptime(start, "%Y-%m-%d %H:%M:%S")
                edt = datetime.strptime(end, "%Y-%m-%d %H:%M:%S")
                spans, descs = [], []
                for rec in lock_all.get(rid) or []:
                    sp = self._lock_spans(rec, sdt, edt)
                    if sp:
                        spans.extend(sp)
                        descs.append(self._lock_desc(rec))
                if spans:
                    spans.sort()
                    a, b = spans[0]
                    rows.append({
                        "类型": r.get("resTypeName") or "",
                        "场地": r.get("resName") or "",
                        "位置": r.get("location") or "",
                        "日期": f"{a:%Y-%m-%d}", "开始": f"{a:%H:%M}", "结束": f"{b:%H:%M}",
                        "状态": "已锁定",
                        "预约人": "", "账号": "", "单位/班级": "",
                        "备注": "锁定规则：" + "；".join(descs),
                        "类型码": "", "记录ID": "",
                    })
                else:
                    d1, d2 = start[:10], end[:10]
                    rows.append({
                        "类型": r.get("resTypeName") or "",
                        "场地": r.get("resName") or "",
                        "位置": r.get("location") or "",
                        "日期": d1 if d1 == d2 else f"{d1}~{d2}",
                        "开始": start[11:16], "结束": end[11:16],
                        "状态": "无人预约",
                        "预约人": "", "账号": "", "单位/班级": "",
                        "备注": "所选时间窗内无预约",
                        "类型码": "", "记录ID": "",
                    })
        booked = sum(1 for x in rows if x["状态"] == "已预约")
        locked = len({x["场地"] + "|" + x["位置"] for x in rows if x["状态"] == "已锁定"})
        free = len({x["场地"] + "|" + x["位置"] for x in rows if x["状态"] == "无人预约"})
        self.emit("log", message=f"场地 {len(resources)} 个：已预约 {booked} 条记录，"
                                 f"已锁定 {locked} 个，无人预约 {free} 个，用时 {time.time() - t0:.1f}s")
        self.emit("done", rows=rows, resources=resources,
                  locks=lock_all if with_locks else {}, elapsed=time.time() - t0,
                  window=(start, end))
