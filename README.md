# 兰文理资源预约 · LUAS Venue Booking

兰州文理学院（LUAS）场馆资源预约系统的第三方客户端，两个部分：

- **android-app** — 安卓客户端（Kotlin + Jetpack Compose），登录、查占用、预约、取消、账单与支付。
- **desktop-tool** — Windows 桌面工具（Python + tkinter），按时间窗批量抓取全站占用并导出 Excel / CSV。

数据全部直连学校系统 `cgyy.luas.edu.cn` 自身的接口，不经过任何第三方服务器，也不上传、不收集任何数据。

> ⚠️ **本项目是非官方第三方工具，与兰州文理学院官方没有任何关系。**
> 未获学校授权、委托或认可，不代表学校立场。请先阅读 [完整免责声明](DISCLAIMER.md)。

**下载安装**：[lanwenli-reservation-2.9.apk](dist/lanwenli-reservation-2.9.apk)（Android 8.0+，release 签名，SHA-256 见 [dist/SHA256SUMS.txt](dist/SHA256SUMS.txt)）

> Release 附件上传受网络影响时，安装包以仓库 `dist/` 为准。

| 登录 | 场馆占用 | 区域筛选 |
| :--: | :--: | :--: |
| ![](android-app/screenshots/01-login.png) | ![](android-app/screenshots/02-occupancy.png) | ![](android-app/screenshots/03-region-filter.png) |

## 功能

### Android 客户端

- **登录**：学号/工号 + 密码，接口返回的图形验证码自动填入，可记住账号密码。
- **筛选**：场地类型 → 区域（三楼 / 一楼 / 全部）→ 日期（今天 / 明天 / 后天）→ 时段（全天 / 上午 / 下午 / 晚上 / 自定义）。
- **场地列表**：每张卡片一条时段条（绿=可约、红=已约、黄=锁定、灰=过期），显示开放时段与可约段数。
- **场地详情**：逐时段显示；已预约显示预约人、单位/班级；已锁定显示锁定规则。
- **预约**：多选相邻时段自动合并成一次预约；提交前按场地规则校验提前量、可约天数、开放块。
- **我的预约**：支付状态徽标（待支付 / 已支付 / 无账单），一键取消，取消已支付预约由系统退款。
- **签退**：进行中的预约可签退，本次使用结束、场地释放。
- **账单与支付**：显示金额、截止时间，可拉起易校园收银台或浏览器支付，回到 App 自动刷新状态。
- **本地提醒**：待支付（开始前 30 分钟）与签退提醒，用 `AlarmManager` 排程，不后台轮询。

详见 [android-app/README.md](android-app/README.md)。

### 桌面工具

- **登录**：账号密码 + 接口验证码自动填入，右上角显示登录人。
- **时间窗**：任意起止时间（精确到分钟），服务端按区间返回占用。
- **限定类型**：可只抓某几类场地，全站 681 个资源约 20~30 秒。
- **识别锁定**：空闲场地会再查一次锁定规则，命中标「已锁定」并写明规则。
- **导出**：Excel 三张表（预约明细 / 按预约人汇总 / 按场地汇总）或 CSV，空闲场地也保留行。

示例文件：[desktop-tool/samples/示例导出.xlsx](desktop-tool/samples/示例导出.xlsx)（人物与账号均为虚构）。

详见 [desktop-tool/README.md](desktop-tool/README.md)。

## 快速开始

### Android

需要 JDK 17、Android SDK 35。已验证：Gradle 8.9 + AGP 8.7.3 + Kotlin 2.1.21 + Compose BOM 2025.04.01。

```bash
cd android-app
gradle assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

也可以直接用 Android Studio 打开 `android-app/`，首次会提示配置 SDK 与 Gradle。

### 桌面工具

```bash
pip install -r desktop-tool/requirements.txt
python -m playwright install msedge      # 用本机 Microsoft Edge 作传输层
python desktop-tool/app.py               # 或双击 desktop-tool/run.bat
```

## 目录结构

```
.
├─ android-app/                 Android 客户端
│  ├─ app/src/main/java/cn/luas/cgyy/
│  │  ├─ data/                  接口、混淆编解码、数据模型
│  │  ├─ ui/                    Compose 页面
│  │  └─ reminder/              本地提醒
│  └─ screenshots/              脱敏后的界面截图
└─ desktop-tool/                Windows 桌面抓取工具
   ├─ app.py                    tkinter 界面
   ├─ core.py                   接口客户端
   └─ samples/                  示例导出（虚构数据）
```

## 免责声明

**本项目与兰州文理学院官方无任何关系**：不是学校发布的软件，未获授权、委托或背书；项目名称与文档中的「兰州文理学院」字样仅用于说明所对接的系统，不宣称任何官方身份。完整条款见 [DISCLAIMER.md](DISCLAIMER.md)，要点如下：

- **仅限本人账号**的正常查询与预约；禁止使用他人账号、批量采集或传播他人的预约记录与个人信息。
- 本项目**没有服务端**，不上传、不收集任何数据；登录凭据只存在本机。
- 不提供、也不鼓励任何绕过访问控制、伪造令牌或批量枚举他人数据的功能。
- 接口未公开文档化，随时可能变更或失效，不保证长期可用。
- 预约、支付、退款**以学校系统和服务商的实际记录为准**；因使用本工具产生的任何后果由使用者自行承担。
- 软件按 MIT 许可证「按现状」提供，不附带任何担保。
- 权利人如认为本项目不当使用其名称、标识或素材，请开 Issue 联系，核实后即修改或下架。

## License

[MIT](LICENSE)
