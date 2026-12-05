# -*- coding: utf-8 -*-
"""兰州文理学院 · 预约信息抓取工具（GUI）

用法：python app.py
"""
from __future__ import annotations

import csv
import os
import queue
import re
import time
import tkinter as tk
from collections import Counter, defaultdict
from datetime import datetime, timedelta
from tkinter import filedialog, messagebox, ttk

from core import Engine

APP_DIR = os.path.dirname(os.path.abspath(__file__))
COLS = [("类型", 80), ("场地", 140), ("日期", 130), ("开始", 60), ("结束", 60),
        ("状态", 80), ("预约人", 90), ("账号", 120), ("单位/班级", 190), ("备注", 260)]

# 场地号排序：优先取名称里的阿拉伯数字，其次中文数字，都没有就排在同名组末尾
_CN_NUM = {"一": 1, "二": 2, "三": 3, "四": 4, "五": 5, "六": 6, "七": 7, "八": 8, "九": 9, "十": 10}


def venue_key(name: str):
    m = re.search(r"\d+", name or "")
    if m:
        return (0, int(m.group()), name or "")
    for ch, val in _CN_NUM.items():
        if ch in (name or ""):
            return (0, val, name)
    return (1, 0, name or "")

# 登录后会用服务端返回的类型清单替换；这是登录前的占位
DEFAULT_TYPES = ["会议室", "座位", "健身场", "篮球场", "羽毛球场", "乒乓球场"]


class App:
    def __init__(self, root: tk.Tk):
        self.root = root
        root.title("兰州文理学院 · 资源预约信息抓取工具")
        root.geometry("1180x760")
        root.minsize(980, 620)

        self.engine = Engine()
        self.rows: list[dict] = []
        self.resources: list[dict] = []
        self.window = ("", "")
        self.logged_in = False

        self._build_ui()
        self.root.after(120, self._poll_events)

    # ------------------------------------------------------------------ UI
    def _build_ui(self):
        style = ttk.Style()
        try:
            style.theme_use("vista")
        except Exception:
            pass

        # 顶部标题
        head = ttk.Frame(self.root, padding=(12, 10, 12, 4))
        head.pack(fill="x")
        ttk.Label(head, text="预约信息抓取工具", font=("Microsoft YaHei UI", 15, "bold")).pack(side="left")
        self.state_lbl = ttk.Label(head, text="未登录", foreground="#b45309")
        self.state_lbl.pack(side="right")

        # 登录区
        box = ttk.LabelFrame(self.root, text=" 登录 ", padding=10)
        box.pack(fill="x", padx=12, pady=6)

        ttk.Label(box, text="账号").grid(row=0, column=0, padx=(0, 6))
        self.ent_user = ttk.Entry(box, width=20)
        self.ent_user.grid(row=0, column=1, padx=(0, 14))
        ttk.Label(box, text="密码").grid(row=0, column=2, padx=(0, 6))
        self.ent_pwd = ttk.Entry(box, width=20, show="*")
        self.ent_pwd.grid(row=0, column=3, padx=(0, 14))
        self.btn_login = ttk.Button(box, text="登 录", command=self.on_login, width=10)
        self.btn_login.grid(row=0, column=4)
        self.lbl_captcha = ttk.Label(box, text="验证码由系统自动获取", foreground="#6b7280")
        self.lbl_captcha.grid(row=0, column=5, padx=(14, 0))

        # 选项区
        opt = ttk.LabelFrame(self.root, text=" 抓取设置 ", padding=10)
        opt.pack(fill="x", padx=12, pady=6)

        # —— 第 1 行：起止日期 + 时间 ——
        self.cmb_start_date = ttk.Combobox(opt, width=15, state="normal")
        self.cmb_end_date = ttk.Combobox(opt, width=15, state="normal")
        self.cmb_start_time = ttk.Combobox(opt, width=7, state="normal")
        self.cmb_end_time = ttk.Combobox(opt, width=7, state="normal")
        self._initialise_window()
        for cb in (self.cmb_start_date, self.cmb_start_time, self.cmb_end_date, self.cmb_end_time):
            cb.bind("<<ComboboxSelected>>", self._refresh_window_options)
            cb.bind("<ButtonPress-1>", self._refresh_window_options, add="+")
            cb.bind("<FocusOut>", self._refresh_window_options, add="+")

        ttk.Label(opt, text="开始").grid(row=0, column=0, padx=(0, 4), sticky="w")
        self.cmb_start_date.grid(row=0, column=1, padx=(0, 4))
        self.cmb_start_time.grid(row=0, column=2, padx=(0, 12))
        ttk.Label(opt, text="结束").grid(row=0, column=3, padx=(0, 4), sticky="w")
        self.cmb_end_date.grid(row=0, column=4, padx=(0, 4))
        self.cmb_end_time.grid(row=0, column=5, padx=(0, 12))

        ttk.Button(opt, text="今天", width=6,
                   command=lambda: self._set_preset("today")).grid(row=0, column=6, padx=(0, 4))
        ttk.Button(opt, text="明天", width=6,
                   command=lambda: self._set_preset("tomorrow")).grid(row=0, column=7, padx=(0, 4))
        ttk.Button(opt, text="近3天", width=6,
                   command=lambda: self._set_preset("3days")).grid(row=0, column=8, padx=(0, 8))
        ttk.Label(opt, text="日期可下拉选，也能手输 YYYY-MM-DD",
                  foreground="#6b7280").grid(row=0, column=9, sticky="w")

        # —— 第 2 行：锁定开关 + 限定类型 ——
        ttk.Label(opt, text="空闲场地会自动核对锁定规则，区分「已锁定 / 无人预约」",
                  foreground="#6b7280").grid(row=2, column=0, columnspan=10, pady=(6, 0), sticky="w")
        ttk.Label(opt, text="限定类型").grid(row=1, column=3, pady=(8, 0), padx=(0, 4), sticky="w")
        self.btn_types = ttk.Menubutton(opt, text="全部类型", width=30)
        self.btn_types.grid(row=1, column=4, columnspan=2, pady=(8, 0), sticky="w")
        self.menu_types = tk.Menu(self.btn_types, tearoff=0)
        self.btn_types.configure(menu=self.menu_types)
        self.var_types: dict[str, tk.BooleanVar] = {}
        self._build_type_menu(DEFAULT_TYPES)
        ttk.Button(opt, text="清空", width=6,
                   command=lambda: self._set_all_types(False)).grid(row=1, column=6, pady=(8, 0), padx=(0, 4))
        ttk.Button(opt, text="全选", width=6,
                   command=lambda: self._set_all_types(True)).grid(row=1, column=7, pady=(8, 0), padx=(0, 8))
        ttk.Label(opt, text="不勾选=全站抓取", foreground="#6b7280").grid(row=1, column=8, columnspan=2,
                                                                    pady=(8, 0), sticky="w")

        # 操作按钮
        bar = ttk.Frame(self.root, padding=(12, 2))
        bar.pack(fill="x")
        self.btn_go = ttk.Button(bar, text="开始抓取", command=self.on_scrape, width=12)
        self.btn_go.pack(side="left")
        self.btn_xlsx = ttk.Button(bar, text="导出 Excel", command=self.on_export_xlsx, width=12, state="disabled")
        self.btn_xlsx.pack(side="left", padx=8)
        self.btn_csv = ttk.Button(bar, text="导出 CSV", command=self.on_export_csv, width=12, state="disabled")
        self.btn_csv.pack(side="left")
        self.lbl_stat = ttk.Label(bar, text="", foreground="#374151")
        self.lbl_stat.pack(side="right")

        # 进度
        prog = ttk.Frame(self.root, padding=(12, 4))
        prog.pack(fill="x")
        self.bar = ttk.Progressbar(prog, mode="determinate")
        self.bar.pack(fill="x")
        self.lbl_prog = ttk.Label(prog, text="就绪", foreground="#6b7280")
        self.lbl_prog.pack(anchor="w")

        # 结果 + 日志
        paned = ttk.Panedwindow(self.root, orient="vertical")
        paned.pack(fill="both", expand=True, padx=12, pady=(4, 12))

        table_wrap = ttk.Frame(paned)
        self.tree = ttk.Treeview(table_wrap, columns=[c[0] for c in COLS], show="headings", height=16)
        for name, width in COLS:
            self.tree.heading(name, text=name)
            self.tree.column(name, width=width, anchor="w", stretch=False)
        ysb = ttk.Scrollbar(table_wrap, orient="vertical", command=self.tree.yview)
        xsb = ttk.Scrollbar(table_wrap, orient="horizontal", command=self.tree.xview)
        self.tree.configure(yscrollcommand=ysb.set, xscrollcommand=xsb.set)
        self.tree.grid(row=0, column=0, sticky="nsew")
        ysb.grid(row=0, column=1, sticky="ns")
        xsb.grid(row=1, column=0, sticky="ew")
        table_wrap.rowconfigure(0, weight=1)
        table_wrap.columnconfigure(0, weight=1)
        self.tree.tag_configure("odd", background="#f9fafb")
        paned.add(table_wrap, weight=4)

        log_wrap = ttk.Frame(paned)
        self.txt = tk.Text(log_wrap, height=8, wrap="word", font=("Consolas", 9))
        lsb = ttk.Scrollbar(log_wrap, orient="vertical", command=self.txt.yview)
        self.txt.configure(yscrollcommand=lsb.set)
        self.txt.grid(row=0, column=0, sticky="nsew")
        lsb.grid(row=0, column=1, sticky="ns")
        log_wrap.rowconfigure(0, weight=1)
        log_wrap.columnconfigure(0, weight=1)
        paned.add(log_wrap, weight=1)

        self.ent_user.insert(0, os.environ.get("RES_APP_USER", ""))
        self.ent_pwd.insert(0, os.environ.get("RES_APP_PWD", ""))
        self.log("提示：验证码由接口直接返回，无需手动输入。")

    # ------------------------------------------------------------- 日期/时间
    @staticmethod
    def _date_label(dt) -> str:
        wd = "一二三四五六日"[dt.weekday()]
        return f"{dt:%Y-%m-%d} 周{wd}"

    @staticmethod
    def _ceil30(dt: datetime) -> datetime:
        """向上取整到最近的 30 分钟（用于"不能选过去"的下限）"""
        if dt.minute == 0 and dt.second == 0:
            return dt.replace(microsecond=0)
        if dt.minute < 30:
            return dt.replace(minute=30, second=0, microsecond=0)
        return dt.replace(minute=0, second=0, microsecond=0) + timedelta(hours=1)

    @property
    def _base_times(self) -> list[str]:
        ts = [f"{h:02d}:{m:02d}" for h in range(24) for m in (0, 30)] + ["23:59"]
        return sorted(set(ts))

    def _initialise_window(self):
        """首次填充：开始=最近的整半点，结束=3 天后 23:59"""
        earliest = self._ceil30(datetime.now())
        self._refresh_window_options(default_start=earliest,
                                     default_end=(earliest + timedelta(days=3)).replace(hour=23, minute=59))

    def _refresh_window_options(self, event=None, default_start=None, default_end=None):
        """按"不能选过去 / 结束不能早于开始"刷新下拉候选，并纠正当前值"""
        now = datetime.now()
        earliest = self._ceil30(now)
        base = self._base_times

        # ---------- 开始 ----------
        self.cmb_start_date["values"] = [self._date_label(earliest + timedelta(days=i)) for i in range(0, 31)]
        try:
            s = self._parse_dt(self.cmb_start_date.get(), self.cmb_start_time.get())
        except Exception:
            s = default_start or earliest
        if s < earliest:
            s = default_start or earliest
        start_opts = [t for t in base
                      if self._parse_dt(s.strftime("%Y-%m-%d"), t) >= earliest]
        if not start_opts:   # 今天已无可选时间 → 落到明天 00:00
            s = (s + timedelta(days=1)).replace(hour=0, minute=0)
            start_opts = base
        self.cmb_start_time["values"] = start_opts
        if s.strftime("%H:%M") not in start_opts:
            s = self._parse_dt(s.strftime("%Y-%m-%d"), start_opts[0])
        self.cmb_start_date.set(self._date_label(s))
        self.cmb_start_time.set(s.strftime("%H:%M"))

        # ---------- 结束 ----------
        self.cmb_end_date["values"] = [self._date_label(s + timedelta(days=i)) for i in range(0, 31)]
        try:
            e = self._parse_dt(self.cmb_end_date.get(), self.cmb_end_time.get())
        except Exception:
            e = default_end or (s + timedelta(days=3))
        if e <= s:
            e = default_end if (default_end and default_end > s) else (s + timedelta(hours=2))
        end_opts = [t for t in base
                    if self._parse_dt(e.strftime("%Y-%m-%d"), t) > s]
        if not end_opts:     # 开始已是当天 23:59 → 结束落到次日
            e = (e + timedelta(days=1)).replace(hour=23, minute=59)
            end_opts = base
        self.cmb_end_time["values"] = end_opts
        if e.strftime("%H:%M") not in end_opts:
            e = self._parse_dt(e.strftime("%Y-%m-%d"), end_opts[0])
        self.cmb_end_date.set(self._date_label(e))
        self.cmb_end_time.set(e.strftime("%H:%M"))

    def _set_preset(self, kind: str):
        """快捷预设：今天 / 明天 / 近3天（开始不早于现在，结束取 23:59）"""
        now = datetime.now()
        earliest = self._ceil30(now)
        if kind == "today":
            start, end = earliest, now.replace(hour=23, minute=59, second=0, microsecond=0)
            if end <= start:
                start = end = (now + timedelta(days=1)).replace(hour=0, minute=0, second=0, microsecond=0)
        elif kind == "tomorrow":
            start = end = (now + timedelta(days=1)).replace(hour=0, minute=0, second=0, microsecond=0)
            end = end.replace(hour=23, minute=59)
        else:  # 3days
            start = earliest
            end = (now + timedelta(days=3)).replace(hour=23, minute=59, second=0, microsecond=0)
        self.cmb_start_date.set(self._date_label(start))
        self.cmb_start_time.set(start.strftime("%H:%M"))
        self.cmb_end_date.set(self._date_label(end))
        self.cmb_end_time.set(end.strftime("%H:%M"))
        self._refresh_window_options(default_start=start, default_end=end)

    @staticmethod
    def _parse_dt(date_val: str, time_val: str):
        d = (date_val or "").strip()[:10]
        t = (time_val or "00:00").strip()
        if len(t) == 5 and t[2] == ":":
            t = t + ":00"
        return datetime.strptime(f"{d} {t}", "%Y-%m-%d %H:%M:%S")

    def _read_window(self):
        """读取界面上的起止时间，非法则抛 ValueError"""
        start = self._parse_dt(self.cmb_start_date.get(), self.cmb_start_time.get())
        end = self._parse_dt(self.cmb_end_date.get(), self.cmb_end_time.get())
        if start < self._ceil30(datetime.now()):
            raise ValueError("开始时间不能早于现在")
        if end <= start:
            raise ValueError("结束时间必须晚于开始时间")
        if (end - start) > timedelta(days=90):
            raise ValueError("时间跨度太大（超过 90 天），请缩小范围")
        return start.strftime("%Y-%m-%d %H:%M:%S"), end.strftime("%Y-%m-%d %H:%M:%S")

    # ------------------------------------------------------------- 类型下拉

    # ------------------------------------------------------------- 类型下拉
    def _build_type_menu(self, names: list[str]):
        """重建类型多选下拉菜单，保留原有勾选状态"""
        prev = {k: v.get() for k, v in self.var_types.items()}
        self.menu_types.delete(0, "end")
        self.var_types = {}
        for name in names:
            var = tk.BooleanVar(value=prev.get(name, False))
            self.var_types[name] = var
            self.menu_types.add_checkbutton(label=name, variable=var,
                                            command=self._refresh_type_label)
        if not names:
            self.menu_types.add_command(label="（登录后自动加载）", state="disabled")
        self._refresh_type_label()

    def _set_all_types(self, flag: bool):
        for var in self.var_types.values():
            var.set(flag)
        self._refresh_type_label()

    def _refresh_type_label(self):
        chosen = [k for k, v in self.var_types.items() if v.get()]
        if not chosen:
            text = "全部类型"
        elif len(chosen) <= 2:
            text = "、".join(chosen)
        else:
            text = "、".join(chosen[:2]) + f" 等 {len(chosen)} 项"
        self.btn_types.configure(text=text)

    def _selected_types(self) -> list[str] | None:
        chosen = [k for k, v in self.var_types.items() if v.get()]
        return chosen or None

    # ------------------------------------------------------------- 日志/进度
    def log(self, msg: str):
        self.txt.insert("end", f"[{datetime.now():%H:%M:%S}] {msg}\n")
        self.txt.see("end")

    # ------------------------------------------------------------- 事件轮询
    def _poll_events(self):
        try:
            while True:
                kind, data = self.engine.events.get_nowait()
                if kind == "log":
                    self.log(data["message"])
                elif kind == "login_ok":
                    self.on_login_ok(data)
                elif kind == "progress":
                    self.bar.configure(maximum=data["total"], value=data["value"])
                    self.lbl_prog.configure(text=data["label"])
                elif kind == "done":
                    self.on_scrape_done(data)
                elif kind == "error":
                    self.log("错误：" + data["message"])
                    messagebox.showerror("出错了", data["message"])
                    self._busy(False)
                elif kind == "scope":
                    types = (data.get("tree") or {}).get("types") or []
                    names = [t[0] for t in types if t[0]]
                    if names:
                        self._build_type_menu(names)
                        self.log("已加载类型：" + "、".join(names))
        except queue.Empty:
            pass
        self.root.after(120, self._poll_events)

    # ------------------------------------------------------------- 动作
    def _busy(self, busy: bool, login: bool = False):
        if login:
            self.btn_login.configure(state="disabled" if busy else "normal")
            return
        st = "disabled" if busy else "normal"
        self.btn_go.configure(state=st)
        self.btn_login.configure(state=st)
        if busy:
            self.btn_xlsx.configure(state="disabled")
            self.btn_csv.configure(state="disabled")

    def on_login(self):
        user = self.ent_user.get().strip()
        pwd = self.ent_pwd.get().strip()
        if not user or not pwd:
            messagebox.showwarning("缺少信息", "请输入账号和密码")
            return
        self._busy(True, login=True)
        self.state_lbl.configure(text="登录中 …", foreground="#b45309")
        self.engine.submit("login", user=user, password=pwd)

    def on_login_ok(self, data):
        self.logged_in = True
        u = data.get("user") or {}
        name = u.get("realname") or u.get("username") or "已登录"
        org = u.get("orgName") or ""
        self.state_lbl.configure(text=f"已登录：{name}", foreground="#047857")
        self._busy(False)
        self.log(f"账号：{u.get('username')}  姓名：{name}  {('单位：' + org) if org else ''}")
        self.engine.submit("reload_scope")

    def on_scrape(self):
        if not self.logged_in:
            messagebox.showwarning("未登录", "请先登录")
            return
        try:
            start, end = self._read_window()
        except Exception as exc:  # noqa: BLE001
            messagebox.showwarning("时间格式有误", f"{exc}\n\n日期请用 YYYY-MM-DD，时间用 时:分")
            return
        types = self._selected_types()
        self._busy(True)
        self.bar.configure(value=0, maximum=1)
        self.lbl_prog.configure(text="准备中 …")
        self.log(f"开始抓取 … 时间窗 {start} ~ {end}")
        self.engine.submit(
            "scrape",
            user=self.ent_user.get().strip(),
            password=self.ent_pwd.get().strip(),
            start=start,
            end=end,
            limit_types=types or None,
        )

    def on_scrape_done(self, data):
        self.rows = self._sort_rows(data["rows"], data["resources"])
        self.resources = data["resources"]
        self.window = data["window"]
        self._fill_table(self.rows)
        n = len(self.rows)
        booked = sum(1 for r in self.rows if r.get("状态") == "已预约")
        locked = len({(r["场地"], r["位置"]) for r in self.rows if r.get("状态") == "已锁定"})
        free = len({(r["场地"], r["位置"]) for r in self.rows if r.get("状态") == "无人预约"})
        people = len({r["预约人"] for r in self.rows if r["预约人"]})
        self.lbl_stat.configure(
            text=f"场地 {len(self.resources)} 个 · 已预约 {booked} 条 · 已锁定 {locked} 个 · "
                 f"无人预约 {free} 个 · 预约人 {people} 位")
        self.bar.configure(value=self.bar["maximum"])
        self.lbl_prog.configure(text=f"完成，用时 {data['elapsed']:.1f}s")
        self.btn_xlsx.configure(state="normal" if n else "disabled")
        self.btn_csv.configure(state="normal" if n else "disabled")
        self._busy(False)
        self.log(f"抓取完成：场地 {len(self.resources)} 个，已预约 {booked} 条，已锁定 {locked} 个，无人预约 {free} 个")

    def _sort_rows(self, rows, resources):
        """按 类型 → 场地号 → 日期 → 开始时间 排序"""
        type_order = {}
        for r in resources:
            t = r.get("resTypeName") or ""
            type_order.setdefault(t, len(type_order))

        def key(r):
            return (type_order.get(r.get("类型", ""), 999),
                    venue_key(r.get("场地", "")),
                    r.get("日期") or "9999-99-99",
                    r.get("开始") or "99:99")

        return sorted(rows, key=key)

    def _fill_table(self, rows):
        self.tree.delete(*self.tree.get_children())
        for i, r in enumerate(rows):
            self.tree.insert("", "end", values=(
                r.get("类型", ""), r.get("场地", ""), r.get("日期", ""),
                r.get("开始", ""), r.get("结束", ""), r.get("状态", ""),
                r.get("预约人", ""), r.get("账号", ""), r.get("单位/班级", ""), r.get("备注", ""),
            ), tags=("odd",) if i % 2 else ())

    # ------------------------------------------------------------- 导出
    def _default_name(self, ext):
        d = self.window[0][:10] if self.window[0] else datetime.now().strftime("%Y-%m-%d")
        return f"预约信息_{d}.{ext}"

    def on_export_csv(self):
        if not self.rows:
            return
        path = filedialog.asksaveasfilename(
            title="保存 CSV", defaultextension=".csv",
            initialdir=APP_DIR, initialfile=self._default_name("csv"),
            filetypes=[("CSV 文件", "*.csv")])
        if not path:
            return
        cols = ["类型", "场地", "位置", "日期", "开始", "结束", "状态", "预约人", "账号", "单位/班级", "备注"]
        with open(path, "w", encoding="utf-8-sig", newline="") as f:
            w = csv.DictWriter(f, fieldnames=cols, extrasaction="ignore")
            w.writeheader()
            w.writerows(self.rows)
        self.log(f"已导出 CSV：{path}")
        messagebox.showinfo("完成", "CSV 已保存")

    def on_export_xlsx(self):
        if not self.rows:
            return
        path = filedialog.asksaveasfilename(
            title="保存 Excel", defaultextension=".xlsx",
            initialdir=APP_DIR, initialfile=self._default_name("xlsx"),
            filetypes=[("Excel 工作簿", "*.xlsx")])
        if not path:
            return
        try:
            build_xlsx(path, self.rows, self.resources, self.window)
        except Exception as exc:  # noqa: BLE001
            messagebox.showerror("导出失败", str(exc))
            return
        self.log(f"已导出 Excel：{path}")
        messagebox.showinfo("完成", "Excel 已保存")


# --------------------------------------------------------------------------- #
# Excel 导出
# --------------------------------------------------------------------------- #
def build_xlsx(path, rows, resources, window):
    from openpyxl import Workbook
    from openpyxl.styles import Alignment, Border, Font, PatternFill, Side

    head_fill = PatternFill("solid", fgColor="1F4E79")
    thin = Side(style="thin", color="D9D9D9")
    bd = Border(left=thin, right=thin, top=thin, bottom=thin)

    def style_head(ws):
        for c in ws[1]:
            c.font = Font(bold=True, color="FFFFFF")
            c.fill = head_fill
            c.alignment = Alignment(horizontal="center", vertical="center")
        ws.freeze_panes = "A2"

    wb = Workbook()
    ws = wb.active
    ws.title = "预约明细"
    cols = ["类型", "场地", "位置", "日期", "开始", "结束", "状态", "预约人", "账号", "单位/班级", "备注"]
    ws.append(cols)
    for r in rows:
        ws.append([r.get(c, "") for c in cols])
    style_head(ws)
    ws.auto_filter.ref = f"A1:K{ws.max_row}"
    for col, wd in zip("ABCDEFGHIJK", [10, 20, 30, 16, 8, 8, 10, 12, 16, 26, 40]):
        ws.column_dimensions[col].width = wd
    for row in ws.iter_rows(min_row=2, max_row=ws.max_row):
        for c in row:
            c.border = bd

    ws2 = wb.create_sheet("按预约人汇总")
    ws2.append(["预约人", "账号", "单位/班级", "次数", "涉及场地", "明细"])
    agg = defaultdict(list)
    for r in rows:
        if r.get("状态") != "已预约":
            continue
        agg[(r["预约人"], r["账号"], r["单位/班级"])].append(r)
    for (who, sid, org), lst in sorted(agg.items(), key=lambda x: -len(x[1])):
        detail = "；".join(f"{x['日期']} {x['开始']}-{x['结束']} {x['场地']}" for x in
                          sorted(lst, key=lambda y: (y["日期"], y["开始"])))
        ws2.append([who, sid, org, len(lst), len({x["场地"] for x in lst}), detail])
    style_head(ws2)
    for col, wd in zip("ABCDEF", [12, 18, 30, 8, 10, 90]):
        ws2.column_dimensions[col].width = wd
    for row in ws2.iter_rows(min_row=2, max_row=ws2.max_row):
        for c in row:
            c.border = bd
        row[5].alignment = Alignment(wrap_text=True, vertical="top")

    ws3 = wb.create_sheet("按场地汇总")
    ws3.append(["类型", "场地", "位置", "预约数", "预约人(去重)", "时段"])
    by_res = defaultdict(list)
    for r in rows:
        if r.get("状态") == "已预约":
            by_res[(r["类型"], r["场地"], r["位置"])].append(r)
    # 没人预约的场地也要出现在汇总里
    for res in resources:
        k = (res.get("resTypeName") or "", res.get("resName") or "", res.get("location") or "")
        by_res.setdefault(k, [])
    type_order = {}
    for res in resources:
        t = res.get("resTypeName") or ""
        type_order.setdefault(t, len(type_order))
    for (typ, name, loc), lst in sorted(
            by_res.items(),
            key=lambda kv: (type_order.get(kv[0][0], 999), venue_key(kv[0][1]), -len(kv[1]))):
        bookable = [x for x in lst if True]
        if bookable:
            spans = "；".join(f"{x['日期']} {x['开始']}-{x['结束']}" for x in
                              sorted(bookable, key=lambda y: (y["日期"], y["开始"])))
        else:
            locked = [x for x in rows
                      if x.get("场地") == name and x.get("位置") == loc and x.get("状态") == "已锁定"]
            spans = (locked[0].get("备注") or "（已锁定）") if locked else "（无人预约）"
        ws3.append([typ, name, loc, len(bookable), len({x["预约人"] for x in bookable}), spans])
    style_head(ws3)
    for col, wd in zip("ABCDEF", [12, 22, 34, 8, 12, 90]):
        ws3.column_dimensions[col].width = wd
    for row in ws3.iter_rows(min_row=2, max_row=ws3.max_row):
        for c in row:
            c.border = bd
        row[5].alignment = Alignment(wrap_text=True, vertical="top")

    ws4 = wb.create_sheet("说明")
    info = [
        ["数据来源", "cgyy.luas.edu.cn/hzsun-resm 资源预约系统接口"],
        ["时间窗", f"{window[0]} ~ {window[1]}"],
        ["生成时间", datetime.now().strftime("%Y-%m-%d %H:%M:%S")],
        ["资源总数", len(resources)],
        ["预约记录", len(rows)],
        ["字段说明", "预约人=realName；账号=userName；单位/班级=orgName；日期+开始/结束=占用区间"],
        ["注意", "记录为接口返回的原始占用记录，一段可跨多个小时段；已过期时段系统返回空"],
    ]
    for r in info:
        ws4.append(r)
    ws4.column_dimensions["A"].width = 12
    ws4.column_dimensions["B"].width = 90
    for row in ws4.iter_rows(min_row=1, max_row=ws4.max_row):
        row[0].font = Font(bold=True)
        row[1].alignment = Alignment(wrap_text=True, vertical="top")

    wb.save(path)


def main():
    root = tk.Tk()
    app = App(root)

    def _close():
        try:
            app.engine.stop()
        finally:
            root.destroy()

    root.protocol("WM_DELETE_WINDOW", _close)
    root.mainloop()


if __name__ == "__main__":
    main()
