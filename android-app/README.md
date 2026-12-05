# 兰文理资源预约（Android）

兰州文理学院资源预约系统（cgyy.luas.edu.cn）的安卓客户端：**登录 → 选场地、日期、时段 → 看占用 → 直接预约 / 取消预约 → 支付账单 / 申请退款**。
接口全部走系统自己的 `/hzsun-resm` 接口，与桌面工具 [desktop-tool](../desktop-tool/) 同源。

> **非官方客户端**：与兰州文理学院无隶属、授权或合作关系，详见 [免责声明](../DISCLAIMER.md)。

| 登录 | 场馆占用 | 区域筛选 |
|---|---|---|
| ![](screenshots/01-login.png) | ![](screenshots/02-occupancy.png) | ![](screenshots/03-region-filter.png) |

## UI 设计

界面按 Cal.com 式的克制风格重构：白底 + 近黑文字 + 细分隔线，只保留一个品牌蓝做强调色，去掉大面积色块和重阴影。

- **颜色**：画布 `#F7F7F8`、卡片纯白、发丝线 `#E9E9EB`、正文 `#1C1C1E`、次要 `#6E6E73`；状态色收敛为绿/琥珀/红三档
- **字体**：系统字体，标题 24/28 粗体、正文 13-15、说明 11-12，字距略微收紧
- **圆角与边框**：卡片 14-16、胶囊 9、按钮 12-14；统一 1dp 描边替代 elevation
- **组件**：顶部白底标题栏、灰底分段日期控件、黑白选择胶囊、描边卡片、时间轴式时段行、底部选择操作条
- **交互**：选中态用浅蓝底 + 蓝描边；首页双按返回退出；所有弹窗支持返回键关闭
- **文案克制**：去掉区块说明、教学段落、重复计数和页脚提示；层级、间距和按钮本身表达操作。仅保留表单标签、状态标签和「支付截止 / 取消后不可恢复」这类后果提示
- **筛选**：类型 → 区域（三楼 / 一楼 / 全部区域）→ 日期 → 时段；汇总条可点「全部场地 / 可约场地 / 已约场地 / 锁定场地」只看对应状态的场地
- **自定义时段**：用应用内「选择时段」弹窗（开始/结束各 30 分钟步进），替代系统时钟选择器
- **连续空闲**：时段下面可选「不限 / 1-N 小时」，N 同时受所选时段长度和单次最多可选时段数（`maxBlockNum`）限制；详情页多选也按同一上限封顶，达到上限后按钮显示「已达上限 N 段」

## 提醒

- **待支付提醒**：未支付的预约在开始前 30 分钟发通知
- **签退提醒**：预约结束时间到点后发通知，提醒签退
- 用本地快照 + `AlarmManager` 排程，不后台轮询、不联网；打开「我的预约」或预约成功时重建提醒，取消/支付后自动撤销
- 精确闹钟不可用时退化为系统窗口（可能晚几分钟），重启后由 `BOOT_COMPLETED` 恢复
- 需要通知权限（登录后弹窗申请），拒绝则只排程不展示

## 权限

首次登录后弹一次「开启通知」说明：允许则申请系统通知权限（`POST_NOTIFICATIONS`，Android 13+），用于预约成功/待支付提醒；拒绝不影响查询和预约，也不会反复弹。其余权限（网络、网络状态）为安装时自动授予。

## 功能

- **登录**：学号/工号 + 密码；图形验证码由接口返回，自动填入。可勾选「记住账号密码」。
- **场地类型**：会议室 5 · 座位 629 · 健身场 10 · 篮球场 2 · 羽毛球场 16 · 乒乓球场 19。
- **区域分组**：按系统里的位置分组，例如羽毛球场分成「体育馆 · 专业比赛厅（三楼）」12 个和「体育馆 · 羽毛球厅（一楼）」4 个。
- **日期**：今天 / 明天 / 后天。
- **时段筛选**：全天 / 上午 08-12 / 下午 12-18 / 晚上 18-22，或「自定义」选任意起止时间（24 小时制）；只影响展示，不发额外请求。
- **场地列表**：按场地号自然排序；每张卡片一条彩色时段条（绿=可约、红=已约、黄=锁定、灰=过期），并显示开放时段、可约段数、下一空闲时间。
- **场地详情**：逐时段显示；已预约显示姓名、单位/班级、账号；已锁定显示锁定规则。
- **预约**：点空闲时段可以多选，相邻时段自动合并为一次预约（例如 12:00-14:00 连续两段），底部条显示「已选 N 段 / 起止时间」→ 确认（场地、日期、时段、预约人）→ 提交成功后有成功提示，首页自动刷新占用。非相邻的时段不能拼成一次预约。
  - 提交前按场地规则校验：最早提前多久、最远几天内、时段是否在开放块内。
- **我的预约**：列出当前账号未结束的预约，每条记录直接显示**支付状态徽标**（`待支付 ¥6.00` / `已支付` / `无账单`），可一键取消（二次确认），取消后列表自动刷新；每条记录可打开「账单 / 支付」。
- **签退**：进行中的预约可「签退」，二次确认后调用 `sign-manage-event-record/signOut`，成功后本次使用结束、场地释放。
  - 账单状态不永久缓存：本地只保留 15 秒，进入列表/下拉刷新都会强制向服务端重新取；从易校园支付页返回时（`ON_RESUME`）自动刷新一次。
  - 若 App 在后台被系统杀掉，重新打开时会用记住的账号密码自动登录，不再停在登录页。
- **账单与支付**：收费资源预约成功后自动生成账单，App 显示金额、支付状态和截止时间；点「去支付」后选择「打开易校园」或「浏览器打开」。
  - 选「打开易校园」会把这笔账单的收银台页面直接交给易校园的 WebView 打开（易校园注册了 `pay.xiaofubao.com://school?url=<编码后的URL>` 这类深链，SplashActivity 接收后转发给内部 WebActivity），实测直达收银台，页面里直接有「易钱包支付 / 易享卡 / 立即支付」。
  - 若易校园未安装或深链不可用，回退为打开易校园首页 + 缴费路径指引，再不行才用浏览器。
  - 收银台 JS 里的 `native://app.yunmazhihui.com/?ope=pay...` 是易校园 WebView 的内部 JS 桥，不是系统 scheme，所以没有采用协议跳转，改为直接拉起 App。
- **退款**：不需要单独入口；取消已支付的预约时，系统会自动退款。
- **返回逻辑**：统一由页面自己接管返回键——有弹窗时先关弹窗，没有弹窗时返回上一页；首页连按两次返回才退出。
- **分享**：把当前筛选结果汇总成文字发出去。
- **缓存**：资源清单缓存 6 小时并落盘，第二次打开不再翻页。

## 环境与构建

已验证组合：JDK 17 + Android SDK 35 + Gradle 8.9 + AGP 8.7.3 + Kotlin 2.1.21 + Compose BOM 2025.04.01。

```bash
cd android-app
gradle assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

也可以用 Android Studio 直接打开 `android-app/`。

> 首次构建前在 `local.properties` 里写好 `sdk.dir`（指向本机 Android SDK），或让 Android Studio 自动生成。
> 项目路径含中文时，`gradle.properties` 里的 `android.overridePathCheck=true` 是必需的。

### 构建正式版（签名）

发布包用仓库外的 `android-app/keystore.properties` 签名（已 gitignore，不入库）：

```
storeFile=D:/keys/release.jks
storePassword=******
keyAlias=luas
keyPassword=******
```

```bash
cd android-app
gradle assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

没有 `keystore.properties` 时，release 产物是不签名的 `app-release-unsigned.apk`。

> `keystore.properties` 按 ISO-8859-1 解析，`storeFile` 请用**纯 ASCII 路径**，中文路径会被读成乱码而找不到文件。
> 同理，构建目录含中文时部分 JVM 工具链会转义路径出错，遇到 `source file or directory not found` 属此类，换个 ASCII 目录构建即可。

安装到手机（debug 签名，装前需在系统设置里允许未知来源应用）：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 使用

1. 输入学校系统账号密码，点「登录」。首次要拉资源清单，服务器慢时约 30~90 秒，界面会显示「正在读取…」。
2. 选类型 / 区域 / 日期 / 时段。
3. 想预约：点场地 → 在空闲时段点「预约」→「确认预约」。
4. 想取消：顶栏日历图标进「我的预约」→「取消预约」。
5. 顶栏其余按钮：刷新、分享、退出登录。

## 实现要点

- 查询接口：`sys/getCheckCode`、`sys/loginNew`、`resmanageinfo/queryList`、`resourceTypeStatus/queryPageForNew`、`subManageTimeConfig/selectTimeBlock`、`sub/occupy/queryResUseOccupyByResId`、`resUseLockTime/queryLockTime`。
- 预约接口：`subManageTimeConfig/queryManageTimeConfigRuleByResId`（规则）、`sub/occupy/doOccupy`（提交）、`sub/occupy/cancelOccupy`（取消）、`subUseRecord/queryReservationRecord`（我的预约，按 `userId` 分页取最后几页）。
- 签退接口：`sign-manage-event-record/signOut`（`occupyId` + `signEventMode=2`）。
- 支付接口：`chargeManageUseFee/selectChargeManageUseFeeInfoIdAndUserId`（账单）、`pay/createOrder`（返回 `cashier_url`）、`pay/getOrder`（查询支付结果）、`pay/refundOrder`（退款，由取消预约触发，App 不单独调用）。收费规则来自 `chargeManageItemConfig/getByInfoId`。
- `doOccupy` 的请求体按系统页面实际参数组装：`users`、`jobNum`、`userId`、`infoId`、`occupyTimeStart/End`、`occupyType=1`、`resUseType=0`、`timeChooseType`（1 自由时段 / 2 时段块）、`isInvite`、`location` 等。
- 所有 GET 参数都按系统要求做「13 位随机 + Base64 + 6 位随机」混淆；响应可能是明文 JSON、混淆串或 gzip。
- `x-access-token` 失效（`errCode=401`）自动重登一次。
- 并发 6 线程；时段配置与占用并行取；只为仍有空闲的场地查锁定规则。

## 已知限制

- 只支持**直接预约**（提交即成功）。若某资源配置了审批流，本应用不会走 `doOccupyForAud`。
- 系统限制仍然生效：最早提前时间、最远预约天数、开始前多久不能取消；不符合时会把服务端的提示原样显示。
- 连续预约按服务端实际规则执行：实测一次提交 12:00-14:00（两个时段块）可以成功，账单按小时累计（周末 6 元/时 → 12 元）。
- 只能管理自己账号的预约；系统只保留当前与临近约 3 天的占用。
- 「已锁定」能看到规则（周几、时间段、原因），但接口不返回是谁锁的。
- 座位类有 629 个，为速度只显示前 40 个；其余类型全量显示。
- 校园服务器时快时慢，单个请求偶尔要几十秒，界面会显示进度并在失败时给「重试」。
- 支付在易校园侧完成，App 只负责拉起页面/App 和刷新状态；支付结果以服务端为准。
- 支付窗口由系统控制（实测创建支付单后约 20 分钟截止），超时需重新发起。
- 退款实际扣款/退款分支尚未用真钱跑通（接口已接通、参数已确认），首次使用请先用小额账单验证。
- 直达收银台依赖易校园 SplashActivity 的深链转发行为（易校园 7.9.2 实测可用）；该行为不是官方文档化的开放能力，升级后可能失效，失效时自动回退到「打开易校园首页 + 路径指引」。
- 最后一步「立即支付 → 确定」必须由本人点，且易校园对这笔账单是免密扣款；App 不会替用户确认。
- 易校园包名以 `cn.com.yunma.school.app` 实测为准（也兼容 `cn.com.yunma.yischool.app` 等候选）。

## 目录

```
android-app/
├─ app/src/main/java/cn/luas/cgyy/
│  ├─ MainActivity.kt          入口、页面切换
│  ├─ data/Api.kt              HTTP、混淆编解码
│  ├─ data/Models.kt           数据模型、时段/锁定规则/预约记录
│  ├─ data/Repo.kt             登录、资源清单、占用快照、预约/取消/我的预约
│  └─ ui/{Theme,Components,LoginScreen,HomeScreen,DetailScreen,MyBookingsScreen}.kt
├─ app/src/main/res/           主题、图标、字符串
├─ screenshots/                实机截图（模拟器 Android 14，已脱敏）
├─ build.gradle.kts / settings.gradle.kts / gradle.properties
```

## 安全说明

- 首次启动会弹一次免责声明（确认后不再出现）；登录页底部常驻「非官方客户端 · 与兰州文理学院官方无关」。

- 账号密码存在应用私有目录的 SharedPreferences 里（仅本机可读，未额外加密）；不勾选「记住账号密码」就只存账号。
- 预约会直接在你的学校账号下产生记录，取消限制由系统决定，请确认时段后再提交。
