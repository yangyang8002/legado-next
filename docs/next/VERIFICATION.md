# Legado Next 3.27.3–3.27.5 验证记录

记录日期：2026-12-18（3.27.3）；**3.27.4 增补：2026-12-20（Asia/Shanghai）**。所有结果来自本机实际执行；未执行或仅由开发阶段离线脚本验证的项目
会单独标明，不混入“已通过”。

> 3.27.4 增补：手表专属性能/温控优化、备份恢复降频与阅读圆屏修复，详见 **§4.7**；3.27.4 定向单测
> **16 个测试类、119 tests、0 failures、0 skipped**；**§6 为 3.27.4 交付记录**；§2–§4.6 保留 3.27.3
> 及之前的验证记录。

## 1. 环境

| 项目 | 值 |
| --- | --- |
| 工程 | Windows 构建机（32 GB 内存；本机路径不记录） |
| JDK | Oracle JDK 21.0.12（Gradle 运行环境） |
| Gradle | 9.8.0；UI fork 子模块使用 9.6.0 / 8.14.3 |
| Android SDK | Platform 36 / 37.0 / 37.1 / 37.2；Build-Tools 36.0.0 / 37.0.0 |
| 关键变体 | `appCoreDebug`、`appCoreRelease`（另见 release 记录） |
| 模拟器 | Android 10 AOSP x86_64（API 29，WebView 74.0.3729.185）；Wear OS 5.1 圆屏（384×384@320dpi=192dp）与方屏（360×360） |

> Windows 构建注记：Gradle 缓存与工程不在同一盘符时，Glide KSP 在 Windows 上会报
> `this and base files have different roots`。把 Gradle 缓存放到与工程同盘，并通过
> `GRADLE_USER_HOME` 指向该目录后构建正常。这是 Windows 工具链问题，不改业务代码。

## 2. 编译 / 单测 / APK

### 2.1 编译

- `:app:compileAppCoreDebugKotlin` → **BUILD SUCCESSFUL**（修改后重跑仍成功）。
- `:app:assembleAppCoreDebug` → **BUILD SUCCESSFUL**；生成 `app-app-core-universal-debug.apk`
  （约 86.9 MB，包含 arm64-v8a / armeabi-v7a / x86 / x86_64，能装到模拟器）。
- `:app:assembleAppCoreDebugAndroidTest` → **BUILD SUCCESSFUL**（含旧备份恢复 instrumentation 测试）。
- `:app:assembleAppCoreRelease` → 见第 6 节最终记录。
- 编译告警为仓库既有弃用提示（含 `VisualTransformation` 旧 API、`AppConfig` 弃用等），无本次新增
  compile error；`verifyConfigArchitecture` 任务通过。

### 2.2 定向单测（Robolectric / JUnit）

命令（为便于复现，`--tests` 列出本轮全部新增/修改相关类）：

```powershell
$env:GRADLE_USER_HOME = '<与工程同盘的 Gradle 缓存目录>'
.\gradlew.bat :app:testAppCoreDebugUnitTest `
  --tests "io.legado.app.lib.webdav.*" `
  --tests "io.legado.app.domain.model.WebDavBackupPolicyTest" `
  --tests "io.legado.app.help.storage.WebDavBackupArchiveCompatibilityTest" `
  --tests "io.legado.app.data.repository.BackupSettingsMappingTest" `
  --tests "io.legado.app.feature.backup.*" `
  --tests "io.legado.app.feature.watch.*" `
  --tests "io.legado.app.help.webView.*" `
  --tests "io.legado.app.compat.*" `
  --tests "io.legado.app.ui.about.*" `
  --tests "io.legado.app.feature.NextUiScreenshotTest" `
  -ProbolectricRepoUrl=https://maven.aliyun.com/repository/public `
  --no-configuration-cache
```

结果：**23 个测试类，158 tests，0 failures，0 skipped**（Gradle `BUILD SUCCESSFUL`）。

| 测试类 | 用例数 | 覆盖 |
| --- | ---: | --- |
| `WebDavUploadTest` | 10 | 真实字节进度、重试/退避、取消、非重试 4xx、上传内容；429 带 `Retry-After` 才重试，无该头立即失败避免延长 OpenList 锁 |
| `WebDavRateLimitMessageTest` | 3 | 429 登录锁定提示（5 分钟/延长锁定/账号密码）、404 基础路径提示、429 分类 |
| `WebDavProtocolTest` | 6 | PROPFIND/207/404/鉴权/目录/302 跨源不泄露 Authorization |
| `WebDavApi29CompatibilityTest` | 2 | `@Config(sdk=[29])` 的 check/mkdir/upload/list/download + 302 脱敏 |
| `WebDavBackupPolicyTest` | 8 | 旧版命名、排序、保留策略、不删刚上传文件 |
| `WebDavBackupArchiveCompatibilityTest` | 3 | 真实旧 zip 解包、旧 `bubblePackages.zip`、新旧 zip 布局 |
| `BackupSettingsMappingTest` | 3 | `webDavVersionLimit` 往返、默认 0、键名 |
| `BackupCenterFormatTest` | 10 | 字节/时间/百分比、URL 脱敏与规范化、版本行映射 |
| `BackupCenterViewModelTest` | 13 | 连接/测试、上传进度与防重入、取消+迟到回调、恢复/删除/保留、配置保存 |
| `WatchUploadLayoutPolicyTest` | 10 | 圆屏安全区/居中/内容宽度、192–240dp、极小尺寸、48dp 触控 |
| `WatchUploadViewModelTest` | 16 | 首载/未配置/连接失败、上传阶段/真实字节、取消+迟到、重试、配置校验 |
| `WatchUploadFormatTest` | 6 | 手表字节/时间/百分比/相对时间格式化 |
| `WatchConfigValidationTest` | 6 | 手表配置校验、URL 规则、草稿转换 |
| `WatchLauncherControllerTest` | 10 | 手表主入口+Watch Backup 同时启用/仅禁用备用 Launcher*/失败保护；FEATURE_WATCH / UI_MODE_WATCH / 小屏与圆屏兜底、普通手机不误判 |
| `WatchDisplayScaleTest` | 3 | 手表完整界面密度适配：手机不改、320/480→240、192/233dp 逻辑宽度换算 |
| `WatchDisplayPreferencesTest` | 3 | 首次选择的圆/方屏值往返、大小写/空白容错、损坏值回退 |
| `WebViewBridgeScriptsTest` | 14 | ES5 门禁、Rhino 编译/执行、桥接成功/失败、window 删除、Promise 回退 |
| `WebViewCompatibilityTest` | 9 | Chromium 主版本解析、华为识别、UA 回退、引擎快照 |
| `WebViewDataCleanerTest` | 7 | `app_webview` / `app_hws_webview` 目录清理、失败聚合、超时 |
| `Android10WebViewCompatibilityTest` | 4 | `@Config(sdk=[29])` 兼容工具与脚本语义 |
| `NextUiScreenshotTest` | 8 | 生成备份中心/手表圆方屏设计验收图（非布局断言）；含未配置首页 |
| `AboutBrandingTest` | 3 | 关于页/链接/应用名归属 yangyang8002，同时保留上游 GPL 鸣谢 |
| `AboutViewModelTest`（既有） | 1 | 关于页既有 ViewModel 行为 |

### 2.3 WebView 专项（开发阶段 + Gradle）

- 开发阶段独立 kotlinc + JUnit + Rhino：30 个纯 JVM WebView/脚本测试通过。
- 用 Kotlin 真实渲染的脚本文本，经 acorn 8.15 `ecmaVersion: 5` 解析：6 类脚本全部 ES5 PARSE OK；
  Node `vm` 的原生 Promise / 无 Promise 分支行为测试通过。
- **AOSP Android 10 模拟器（WebView 74.0.3729.185）**：系统 `org.chromium.webview_shell` 加载宿主
  本地测试页，注入实际渲染产物；主测试页 15/15、preload 包装页 7/7，通过且 `page-errors` 为空。
  这是脚本级实测，不是应用内 RSS 页面人工走查。
- Gradle 已实跑 `help.webView.*` 30 个 + `compat.*` 4 个（均为 Robolectric；API 29 配置）。

## 3. Android 10（API 29）实机形态验证

环境：AOSP `legado_a10`，Android 10 / API 29，x86_64，系统 WebView 74.0.3729.185。

1. `adb install -r -t app-app-core-universal-debug.apk` → Success。
2. 启动 `MainActivity` → 首启 Welcome/用户协议 → 同意 → 引导页（Backup & Restore 等）→ 跳过/继续 →
   Me 首页。系统无 FATAL EXCEPTION，应用稳定进入主界面。
3. 实际点击路径：Me → Settings → 滚动 → Backup and Restore → 顶部 **Backup Center** 卡片 →
   Backup Center 未配置态正常渲染（见 `screenshots/a10-backup-center.png`）。
4. 旧备份真实恢复（androidTest）：
   - 安装 `app-app-core-debug-androidTest.apk`。
   - `adb shell am instrument -w -r -e class io.legado.app.help.storage.LegacyBackupRestoreTest io.legato.kazusa.debug.test/androidx.test.runner.AndroidJUnitRunner`
   - 结果：**OK (1 test)**。
   - 测试构造 `backup2024-05-01.zip`（旧版 `config.xml` + 旧版明文 JSON 数组 `servers.json`），实际
     解压并调用 `Restore.restoreLocked`；断言旧服务器 name/url/username/password 进入数据库，
     `webDavDir` / `webDavUrl` 恢复到设置，设备专属 `webDavDeviceName` 不被旧备份覆盖，并在
     `@After` 恢复原值、删除测试服务器。
   - 日志：`app/build/outputs/next-screenshots/legacy-restore-instrumentation.txt`。

## 4. Wear OS 圆屏 / 方屏验证（实际模拟器）

环境：Wear OS 5.1（API 35）模拟器系统镜像（`system-images;android-35-ext15;android-wear;x86_64`），
`legado_wear_round` 384×384@320dpi（192dp，圆屏）与 `legado_wear_square` 360×360（方屏）；
debug universal APK，包名 `io.legato.kazusa.debug`。

### 4.1 安装与桌面入口

- 首次安装后 `resolve-activity` → `MainActivity`（manifest 默认）。
- 用 `monkey -p io.legato.kazusa.debug -c android.intent.category.LAUNCHER 1` 模拟点击桌面图标：
  - 圆屏：top resumed = `WatchUploadActivity`；之后 `resolve-activity` 变为
    `io.legado.app.feature.watch.WatchUploadLauncher`；`disabledComponents` 含 MainActivity，
    `enabledComponents` 含 WatchUploadLauncher。
  - 方屏：同样首次跳到 `WatchUploadActivity`，之后 alias 解析成功；再次通过 launcher 启动后
    top resumed 为 `WatchUploadLauncher`（目标 WatchUploadActivity）。
- 手机端（A10）未受 runtime 切换影响：MainActivity 正常、alias 不会出现。
- 期间发现并修复：仅 `values-watch` 无法影响 manifest `enabled`；以及禁用 MainActivity 时若
  WatchUploadActivity 仍以 MainActivity 为 task root 会整任务关闭。最终通过运行时启用 alias +
  `taskAffinity="${applicationId}.watch"` + 新任务跳转解决，修复后在圆/方屏均复测通过。

### 4.2 圆屏真实 WebDAV 上传端到端

本机启动 WsgiDAV 4.4.1（`--host=0.0.0.0 --port=8123 --root=.../build/e2e-webdav --auth=anonymous`），
Wear 模拟器经 `10.0.2.2:8123` 访问；在 **192dp 圆屏** 的 `WatchUploadActivity` 内用真实 UI 操作：

1. `Set up WebDAV` → 输入 URL `http://10.0.2.2:8123/`、账号 `reader`、密码 `secret`、设备名 `Watch`
   → `Save and test`。
2. 结果：界面显示 **Connected to WebDAV / No cloud backup yet**（对应截图
   `screenshots/wear-round-connected.png`）。
3. 点击 `Back up now` → 界面显示 **Backup uploaded / Cloud now has 1 versions / Done**
   （`screenshots/wear-round-uploaded.png`）。
4. 服务端实际文件：`build/e2e-webdav/legado/` 下出现
   `backup2026-12-18-Watch.zip`，8.1 KB，另有 `bookProgress` / `books` / `background` 目录；
   zip 11 个条目（`bookshelf.json` 类业务 JSON 与 `config.xml` 等原有布局，未出现新增强制条目）。
5. 说明：这是本地 WebDAV 服务实测，不是坚果云/OneDrive/Nextcloud 真实账号；该轮用于验证手表端真实
   配置、测试连接、真实 PUT 上传与成功反馈，同时验证 Android 侧上传后 PROPFIND 校验路径。

### 4.3 首次进入「圆屏 / 方屏选择 → 下一步」实测（3.27.3 更新）

- **圆屏（192dp，384×384）**：卸载重装 debug APK 后首次启动直接进入选择页，UI dump 仅有
  `Choose watch screen / Round / Square / Next`，全部位于 192dp 圆内；截图
  `screenshots/wear-round-shape-setup.png`。
  - 点击 `Square` → 再点 `Round` → 点 `Next`：**直接进入手表首页**（未配置态，不再自动打开 WebDAV
    配置表单）；UI 树为 `WebDAV not set up / You can skip for now. / Back up now / Later`；
    `shared_prefs/watch_upload_display.xml` 写入 `screen_shape=round`、`shape_setup_complete=true`；
    截图 `screenshots/wear-round-unconfigured-home.png` / `screenshots/wear-round-skip-home.png`。
  - 在首页点 `Back up now` 才打开 WebDAV 配置页；配置页切到 `Square` / `Round` 会立即写 pref。
    按返回关闭配置或点 `Skip WebDAV` 回到上面那个未配置首页；强杀并重新启动：**不再出现首次选择页**，
    直接进入该首页（保持所选的圆屏布局）。
  - 本机运行日志与 UI 树确认 `Next` 可点；首次选择页固定用圆屏安全区；`FEATURE_WATCH` 之外增加
    `UI_MODE_TYPE_WATCH`、小屏与圆屏兜底。
- **方屏（180dp，360×360）**：卸载重装后首次启动显示同样的选择页（标题分两行），`Next` 可点；
  点击后进入未配置首页，pref 写入 `screen_shape=square`、`shape_setup_complete=true`；
  截图 `screenshots/wear-square-shape-setup.png`。
- 相关单测：`WatchDisplayPreferencesTest` 3 个、`WatchLauncherControllerTest` 10 个、
  `WatchUploadLayoutPolicyTest` 10 个全部通过。

### 4.4 「跳过 WebDAV」实测（3.27.3 修复）

- 圆屏 192dp（Wear OS 5.1）卸载重装 debug APK：
  1. 首次选择页点 `Next` → 直接进入未配置首页，不再弹出配置表单。UI 树：
     `WebDAV not set up [102,61][308,89]`、`You can skip for now. [63,95][321,120]`、
     `Back up now [111,158][273,191]`、`Later [165,262][220,290]`；四项均在 192dp 圆屏安全区内，
     无需滚动；截图 `screenshots/wear-round-unconfigured-home.png` / `wear-round-skip-home.png`。
  2. 点击 `Later`（中心约 192,276）→ 顶部 Activity 变为 Wear OS `SysUiActivity`（回到表盘）；
     `WatchUploadActivity` 退出，不再要求配置。重新启动 App → 直接进入同一未配置首页（不再出现
     首次选择页，也不弹出 WebDAV 表单）。
  3. 首页点 `Back up now` → 才打开 WebDAV 配置页（顶部 `Skip WebDAV` 仍在）；点击 `Skip WebDAV` →
     回到未配置首页，不写入任何 WebDAV 凭据，`watch_upload_display.xml` 的
     `screen_shape=round`、`shape_setup_complete=true` 保持不变。
- 代码层：`WatchUploadActivity.onShapeSetupNext` 不再调用 `OpenConfig`；`HomePanel` 未配置分支改为
  普通首页（状态行 + 一句可跳过提示 + `Back up now` / `Later`），`Later` 通过 `onExit` 结束当前 Activity；
  配置页 `Skip WebDAV` 仍走 `CloseConfig` 回到此首页。
- 相关既有测试：`WatchUploadViewModelTest` 中 `CloseConfig` 会把 `editingConfig` 置回 false；
  `NextUiScreenshotTest` 新增 `watchRoundUnconfiguredHome` 截图用例。本轮 **158 个定向单测**通过（见第 2 节）。

### 4.5 第三方 OpenList/AList 实测（公开文档不记录站点、账号、凭据或目录）

- 对用户提供的第三方 OpenList 测试站点做过一次真实诊断；本仓库不记录站点域名/地址、账号、凭据、挂载路径或目录。
- 现象与定位：连续 WebDAV 登录失败后返回 HTTP 429（约 5 分钟锁定；OpenList 在 429 分支会续期锁定，期间重试会延长锁定）；
  凭据经 API 登录验证正确。等待锁定期结束后，WebDAV 仍返回 404；属于 OpenList 已知服务端问题
  [OpenListTeam/OpenList#2527](https://github.com/OpenListTeam/OpenList/issues/2527)（非根 `base_path`
  用户访问 `/dav/` 返回 404），不是 App 上传代码或密码错误。因服务端问题未能在该站点完成上传，
  故不把「该站点上传成功」列为已验证项；测试中不公开站点配置。
- 据此 App 侧改动：
  - HTTP 429 文案提示「请求过频或账号密码连续错误触发临时锁定，等待约 5 分钟、不要反复测试以免延长锁定」；
  - HTTP 404 文案提示检查地址/目录以及 OpenList/AList 的「基础路径」与存储挂载路径；
  - 上传重试对 429 仅在服务器返回 `Retry-After` 时按该秒数（上限 30 秒）重试；无该头立即失败，
    避免在 OpenList 锁定期继续请求；网络异常/5xx 重试不变；
  - 新增 `WebDavRateLimitMessageTest` 3 例与 `WebDavUploadTest` 的 429（带/不带 `Retry-After`）用例。

### 4.6 手表端完整手机功能与圆屏适配（3.27.3）

- **目标**：手表不再只有上传页；手表桌面同时提供完整 Legado Next 入口（书架 / 发现 / RSS /
  我的 / 设置 / 阅读 / 备份中心）与 Watch Backup 上传入口。
- **入口调整**：`WatchLauncherController` 在表端同时启用 `MainActivity` 与
  `WatchUploadLauncher`，只禁用 `LauncherW/Launcher0..6` 这些备用图标（不再禁用 MainActivity）；
  `MainActivity.onCreate` 不再跳转到 `WatchUploadActivity`；手机端 no-op。启动时调用
  `promoteWatchLauncher` 自动补齐两个入口（升级自 3.27.2 的旧安装：应用打开后 MainActivity
  重新启用，原 Watch Backup 图标保留）。
- **完整界面缩放**：仅 `MainActivity.attachBaseContext` 在表端把完整手机界面包成 240dpi
  （466×466 → 约 311dp，约为原来的 75%）；`WatchUploadActivity` 不经此 Activity，继续用系统密度，
  保持原小屏上传排版。手机端 `isWatch=false` 不改任何配置。实现见
  `feature/watch/WatchDisplayScale.kt`；`WatchDisplayScaleTest` 3 例。
- **主界面紧凑导航**：`MainScreen` 在表端把五项底栏 + 文字换成居中的纯图标短栏
  （每项 28×40dp、22dp 图标、底部 18dp；选中 secondaryContainer 圆底；每项 contentDescription =
  Home / Bookshelf / Discovery / RSS Feeds / Me；点击切页）。192dp 与 233dp 圆屏上五项均可达、不重叠。
- **顶栏圆屏安全区**：`GlassMediumFlexibleTopAppBar` 的 Material 分支在表端给 navigationIcon
  start 40dp、actions end 56dp、无 navigationIcon 时 title start 16dp；默认 320dpi 手机不受影响。
  466×466 @320dpi（完整界面 240dpi → 311dp）模拟器实测：书架 Search `[268,33][298,63]`、
  More menu `[331,30][367,66]`、标题 Bookshelf `[48,96][235,150]`（均在圆内可点）；
  BackupConfig Back `[96,33][126,63]`（改前位于圆外）、标题 `Backup and Restore`
  一行 `[24,96][397,150]`。Miuix/Oxygen/Mochi/Coui 引擎的顶栏未做本轮额外边距；默认 Material
  引擎已验证。
- **「我的」快捷入口**：表端 `MyScreen` 顶部追加「备份与恢复」「设置」组；前者通过
  `PrefClickEvent.OpenBackupSettings` 打开 `MainRouteSettingsBackup`。466px 模拟器实测
  `Backup and Restore [102,270][323,306]`、`Settings [102,357][195,379]`，点击可进入。
- **备份中心可操作**：466px 模拟器实测 `我 → 备份与恢复 → Backup Center`：标题一行，
  `WEBDAV · CLOUD BACKUP / Backup Center / Not configured` 可见；滚动可看到 Server / Account /
  Backup folder（默认 `/legado`）/ Device / Password 与 `Set up WebDAV`，再往下有
  `Cloud versions`。可进入 `Set up WebDAV` 配置页；未配置态检查正常。
- **跳过手机 Welcome**：`checkStartupRoute` 的 `LocalConfig.isFirstOpenApp` 分支加入
  `!isWatchDevice`，表端首次打开完整主界面直接进入书架（不改变 `isFirstOpenApp` 值，手机端
  首次行为不变）。
- **更新弹窗崩溃修复**：`UpdateDialog` 的 `textView.post { Markwon.builder(requireContext()) }`
  在用户快速关闭底部弹窗后 `requireContext()` 抛出 `IllegalStateException`（466px debug 实测
  复现 FATAL：`Fragment UpdateDialog not attached to a context`）。改为先捕获 `context` 与
  `textView`，在 `post` 内 `if (!isAdded) return@post`；最终 3.27.3 release 为最新版，不触发
  3.27.2 的更新提示，修复由编译与单测覆盖。
- **华为 GLL-AL00 真机实测（3.27.3 已安装运行）**：`192.168.31.53:5555` 经 `adb kill-server/
  start-server` 后授权成功；设备 `HUAWEI GLL-AL00`、Android 10 / API 29、466×466 @320dpi
  （233dp 圆屏）、`armeabi-v7a`。标准 `adb install -r` 会被华为 PackageInstaller 拒绝
  （`InstallStart: try to install in watch, not allow install unknown apps`）；按用户给出的方法
  临时执行 `pm disable-user --user 0 com.android.packageinstaller` 后，
  `adb install -r dist/legado-next-3.27.3-core-universal-release.apk` → **Success**，随后
  `pm enable --user 0 com.android.packageinstaller` 恢复。真机 `versionCode=32703`、
  `versionName=3.27.3`，原 3.27.2 数据保留。
- **真机完整手机界面**：打开旧 Watch Backup 入口触发 `promoteWatchLauncher` 后，
  `am start MainActivity` 成功；首个界面弹出 3.27.3 版本日志底部弹窗，返回关闭后进入书架，
  **未崩溃**（`UpdateDialog` 修复在真机生效）。466px 中文 UI 树：`搜索 [268,33][298,63]`、
  `更多菜单 [331,30][367,66]`、`书架 [48,96][132,150]`、底栏 `首页 [113,373][155,445]` /
  `书架 [155,373][197,445]` / `发现 [197,373][239,445]` / `订阅 [239,373][281,445]` /
  `我的 [281,373][353,445]`；`我的` 页 `备份与恢复 [102,270][223,306]`、
  `设置 [102,357][151,379]`；`备份中心 [147,219][279,261]`、`返回 [96,33][126,63]` 均在圆内。
  截图（不含用户数据）：`wear-real-main.png`、`wear-real-me.png`、
  `wear-real-backup-config.png`、`wear-real-backup-center.png`。
- **真机真实云端备份恢复（成功）**：进入「我的 → 备份与恢复 → 备份中心」时，旧配置显示
  `已连接` 但 `云端版本：0`（原因是旧上传入口把子文件夹拼进服务器地址、完整版默认 `备份目录=/legado`）。
  在 `编辑配置` 中把服务器地址改为**根地址**、备份目录改为手机截图里的子文件夹（账号/已保存密码
  不动），保存后云端版本列表出现 **2 个版本**；选择最新版本（`backup2026-12-19-1.zip`，
  6.1 MB）→ `恢复备份` → 确认 → 下载进度 22% → 50% → 89% → `正在恢复本地数据…` →
  **`恢复完成 / 备份已应用`**；返回书架后可见恢复出的 3 本书籍封面、`全部 / 网络未分组` 分组与
  210 / 998 未读角标。旧 `Watch Backup` 上传页也同步显示 `上次备份：1 天前 / 云端版本：2`。
  恢复后的书架和含服务器/账号值的截图仅留在本地 `build/` 验证记录，不提交进公开仓库。
- **模拟器实测环境**：Wear OS 5.1，AVD `legado_wear_round`，`-skin 466x466` + 320dpi（与真机同
  分辨率/密度逻辑；完整界面 240dpi → 311dp），debug 3.27.3；截图：
  `wear-full-main.png`、`wear-full-me.png`、`wear-full-backup-config.png`、
  `wear-full-backup-center.png`。完整主界面从 `MainActivity` 启动（不经上传页）；五项导航、
  Me 快捷入口、备份与恢复页、备份中心滚动与 `Set up WebDAV` 可点。
- **测试**：本轮定向单测 **23 个测试类、158 tests、0 failures、0 skipped**；其中新增
  `WatchDisplayScaleTest` 3 例、`WatchLauncherControllerTest` 升级到 10 例（主入口 + Watch Backup
  同时启用、仅禁用备用 Launcher*、异常保护）。未跑全量既有单测/lint；release 仅
  `lintVitalRelease`。**3.27.3 已在华为 GLL-AL00 真机安装运行，真实云端备份恢复成功；
  comic release 运行时未回归；全量既有单测/全量 lint 未跑。**

### 4.7 手表专属性能/温控与阅读圆屏修复（3.27.4）

用户反馈 3.27.3 在华为 GLL-AL00 真机上「很卡、很烫，备份恢复慢，阅读界面 UI 有故障」。本轮先复现阅读
问题，再针对表端做轻量化与后台减负。

**真机复现（3.27.3，华为 GLL-AL00，466×466 @320dpi）**

- 阅读页底部页脚落在底部圆弧外：只露出被左右裁切的书名残片与不完整页码（`…95/11…`）；
  正文左右边距也贴近圆弧。
- 阅读菜单顶栏 5 个按钮（返回/离线缓存/刷新章节/换源/更多操作）位于 y=0..60 的最顶部，左右两端落在
  圆屏之外不可用；标题/章节行左右被裁切；底栏 `全文搜索 / 自动翻页 / 目录 / 朗读 / 设置` 两端同样被裁；
  进入「设置」后 `全局 / 菜单 / 信息 / 更多` 也左右裁切。截图带用户阅读内容，仅留本地
  `app/build/outputs/next-screenshots/real-3273-reader-*.png`，不公开。
- 复现期间手表在无线充电（100%，`dumpsys battery temperature=420` 即 42°C），`top` 显示 App 空闲时
  自身不在高 CPU 列表；用户体感的卡/热来自滚动、菜单模糊/blur 采样、自动后台任务与恢复 UI 高频重组叠加，
  本轮未做温升曲线/帧率仪器测量，不给出量化温降结论。

**3.27.4 改动（手机端外观/行为不变）**

- 表端轻量渲染：`AppScaffold` 在表端关闭 Haze 采样、原生模糊、液态玻璃与相关 backdrop；`MainScreen`
  关闭液态玻璃 backdrop；`ReadBookRouteScreen` 表端停用阅读菜单 haze/backdrop 层；阅读仿真/卷页/视差
  翻页在表端降级为轻量 COVER，保留 SLIDE/FADE/SCROLL/NONE。
- 表端后台减负：`MainActivity` 表端不执行启动自动更新检查、`upVersion` 网络日志拉取、`backupSync`、
  书架 `upAllBookToc` 自动刷新、WebService 自启与整屏封面预热；`Backup.autoBack` 表端直接返回
  （阅读 onPause / Activity onDestroy 不再自动打包上传），手动备份/手动更新入口保留；手机端不变。
- 备份/恢复：`WebDav.PROGRESS_BUFFER_SIZE` 8KB→64KB；新增 `WebDavProgressEmissionGate`，按阶段变化、
  attempt 变化、total 首次已知、首字节、约每 1% 与完成态合并进度（BackupCenter 上传/恢复与 WatchUpload
  均接入），跨线程回调用 `@Synchronized`，真实字节进度仍完整可测；高频率 8KB 更新不再逐次重组整页。
- 阅读圆屏修复：`ReaderContentAvoidancePolicy` 结果在表端经 `WatchReaderLayout.safePadding` 增加
  12dp 左右、6dp 顶、24dp 底安全边距；`LegacyReaderPageDecorationFactory` 表端隐藏页眉，页脚改为
  居中页码 `当前页/本章页数`；新增 `WatchReadBookMenu`（232dp 居中卡片）：主菜单 目录/书签/主题/
  上一章/下一章/设置，设置页 字号 ±、行距 ±、主题切换、返回；`ReadBookRouteScreen` 表端改走该菜单，
  手机仍走原 `ReadBookMenuBar`。
- 恢复保护：`Restore`/`RestoreConfigNormalizer` 表端恢复时跳过 WebDAV URL/账号/密码/目录/设备名
  五个键，保留本机连接设置；手机端行为不变。

**真机验证（3.27.4 core release，Wear OS/Harmony 风格系统，Android 10）**

- 构建与安装：`appCoreRelease` 3.27.4（`versionCode 32704`）经 `pm disable-user --user 0
  com.android.packageinstaller` → `adb install -r` → `pm enable` 成功；启动 MainActivity 进入书架。
- 阅读页（真机 `opt-3274-reader-page.png`，含用户阅读内容，仅留本地不公开）：正文首行位于安全区，
  左右/顶部均退出圆弧，
  底部居中显示 `133/154`，页眉不再出现；未崩溃。
- 阅读菜单（真机 `opt-3274-reader-menu.png`，含用户书名/章节名，仅留本地不公开）：232dp 卡片完整
  位于圆内；UI 树：书名行 `[74,122][275,158]`、章节名行 `[74,158][311,194]`、关闭
  `[352,144][382,174]`、`目录 [109,231][142,267]`、`书签 [217,231][250,267]`、
  `主题模式 [290,231][392,267]`（重建后短标签）、`上一章 [101,306][150,342]`、`下一章 [209,306][258,342]`、
  `设置 [325,306][358,342]`，全部在圆内。设置页首行 `返回 [85,121][115,151]`、标题 `[125,118][331,154]`、
  关闭 `[352,121][382,151]`、`字号 ±`、`行距 ±` 与底部按钮均完整可点（`opt-3274-reader-settings.png`）。
  真机点 `+`：字号 15→16；点 `−`：16→15；点返回回到主菜单；点关闭退出菜单，均正常。
- 后台任务：3.27.4 启动并进入阅读后 `logcat` 未再出现 3.27.3 启动时反复的 WebDAV 自动初始化/自动同步；
  `top` 空闲时 App 不在高 CPU 列表；电池仍在无线充电，温度 42°C（与测试前相同，未据此宣称温降）。
- **当前遗留：WebDAV 401**。3.27.3 真机恢复手机备份后，进程重启再进备份中心出现 `连接失败 /
  WebDav 应用验证失败`（401）；服务器根地址、账号、目录均正确，判断是恢复手机备份时把表端已保存的
  WebDAV 密码覆盖成了跨设备不可用/不一致的凭据（3.27.3 恢复前表端可正常连接并成功恢复）。3.27.4 已
  改为表端恢复保留本机 WebDAV 连接配置，后续恢复不会再覆盖；但本次 3.27.3 恢复已被覆盖的密码无法自动
  还原，需要用户在表上 `备份与恢复 → 备份中心 → 编辑配置` 重新输入一次密码（账号/地址/目录不动）。
  因此本轮**未能重新做真实云端上传/恢复耗时对比**；3.27.4 的 64KB 缓冲与进度合并由单测、协议测试与
  真机 UI 交互验证，等密码恢复后可实测计时。

**3.27.4 测试**

- 定向单测 **16 个测试类、119 tests、0 failures、0 skipped**（WebDAV / 备份中心 / 手表 / 阅读布局 /
  进度门 / 恢复配置规整）。新增 `WatchReaderLayoutTest` 4 例、`WebDavProgressEmissionGateTest` 4 例、
  `NormalizeConfigMapTest` 新增 1 例（表端保留 WebDAV 连接）；`WebDavProtocolTest` 下载进度用例的
  payload 从 30,000 字节改为 200,000 字节以适配 64KB 缓冲并继续断言中间进度。未跑全量既有单测/全量 lint；
  release 仅 `lintVitalRelease`。**3.27.4 真机阅读页/菜单/设置交互已验证；真实云端备份恢复计时因 401 留待
  重新输入密码后验证；comic release 运行时未回归。**


### 4.8 Watch Backup 隐藏主页入口与圆屏文字二次修复（3.27.5）

**用户反馈**：Watch Backup 页无法用右滑返回主页（右滑直接退出到表盘）；恢复手机备份后，阅读正文贴到
圆屏顶部圆弧外。3.27.4 真机在恢复手机阅读样式（绿色背景、恢复的 padding 很小/为 0）后复现：首行
约 y=20 处已开始，被顶部圆弧左右裁切；之前固定的 12dp 左右 / 6dp 顶部安全边距不足
（本地对比图 `app/build/outputs/next-screenshots/check-reader-now.png` 为带用户内容的问题现场，
不公开）。Watch Backup 已连接页只有 立即上传 / 刷新 / 配置，没有主页入口；返回键在首页直接交给系统
退出；手机端可用的顶栏/底栏在独立上传页不存在。

**3.27.5 改动**

- **圆屏文字安全区按总边距倒推**：`WatchReaderLayout.safePadding` 改为要求「样式 padding + 表端
  contentPadding」的总边距至少为左右 56dp、顶部 40dp、底部 30dp，并接收
  `state.sheetConfig.paddingLeft/Right/Top/Bottom` 扣除用户样式自带 padding；466px 圆屏（240dpi）
  得到约 298px 宽的文字列，y=60px 处圆弦宽约 312px，正文四角与页脚均在圆内。手机端不调用该逻辑。
- **Watch Backup 隐藏主页开关**：新增 `WatchConfigHiddenHomeGate`（5 次点击 / 2.5 秒窗口）、
  `WatchUploadIntent.TapConfig`、`WatchUploadEffect.OpenFullApp`。Watch Backup 首页的「配置」按钮
  （未配置时为「立即上传」）接入：单击在 350ms 防抖后仍打开原 WebDAV 配置；窗口内连点 5 次则
  `WatchUploadActivity` 以 `NEW_TASK | CLEAR_TOP | SINGLE_TOP` 启动 `MainActivity` 并结束上传任务，
  回到完整 App（保留上次所在页面）；其他 Intent 会取消尚未执行的单击。等待配置页/失败页的
  配置按钮与未配置页的立即上传按钮均接入，其他状态下也可用。
- 新增 `WatchConfigHiddenHomeGateTest` 3 例；`WatchUploadViewModelTest` 增加「单击防抖后打开配置、
  其他操作取消」与「连续 5 次请求完整 App 且不打开配置」2 例；`WatchReaderLayoutTest` 更新/扩充到
  6 例（含 466px 圆弦几何断言与手机样式 padding 扣除）。

**真机验证（华为 GLL-AL00，Android 10，466×466@320dpi，3.27.5 core release）**

- 安装：`appCoreRelease` 3.27.5（`versionCode 32705`）经 `pm disable-user --user 0
  com.android.packageinstaller` → `adb install -r` → `pm enable` 成功；`lastUpdateTime` 20:52:06。
- **圆屏阅读**：安装到仍有恢复书籍/绿色阅读样式的 3.27.4 上后打开同一本书（本地截图
  `opt-3275-reader-page.png`，含用户内容不公开）：正文列左右约 x=90..400、首行从 y≈60 开始，全部
  退出圆弧；页脚居中 `81/103` 完整可见；无崩溃。随后应用被系统 PackageInstaller 卸载（见下），
  重新安装后为干净状态，无书可复测阅读；圆屏布局代码在最终 3.27.5 构建中未再变化。
- **隐藏主页入口**：
  - 用测试用无效 WebDAV 配置使 Watch Backup 进入「连接失败」页（重试 / 配置）；并发 5 次
    `adb shell input tap` 点「配置」后，`mResumedActivity` 变为 `MainActivity`，完整 App 页面
    （含 首页/书架/发现/订阅/我的 底栏）进入前台；上传任务结束。
  - 清理测试配置（`pm clear` 保留组件启用状态）后从全新状态进入 Watch Backup：选择圆屏→下一步→
    `WebDAV 未配置 / 可以先跳过`；在「立即上传」上连续 5 次点击后，`mResumedActivity` 变为
    `MainActivity t227`，页面为完整 App 书架；单击「立即上传」则在防抖后进入 `WebDAV 配置` 页
    （`mResumedActivity` 仍为 `WatchUploadActivity`）。两条路径都保留原行为。
  - 说明：华为手表上单次 `adb shell input tap` 启动很慢（5 次串行约 9.7 秒），自动化测试用并发
    5 次点按模拟快速连击；真人 2.5 秒内连点 5 次即可。首次并发尝试因事件间隔超过防抖未触发而
    打开配置，重试一次成功，说明 350ms 防抖对极端慢速自动化偏紧；手臂快速 5 连击（约 0.8–1.5 秒）
    可触发。如仍有误触/难触发可再放宽为 500ms。
- **清理与现状**：测试用无效 WebDAV 配置已 `pm clear` 清除；应用目前是干净安装状态（书架为空、
  WebDAV 未配置、圆屏形状已选），`MainActivity` 停在前台；`com.android.packageinstaller` 已恢复
  enabled；临时延长息屏已恢复默认；测试截图已从 `/sdcard` 清理。**注意**：3.27.5 测试期间系统日志
  显示 20:36:28 由 `com.android.packageinstaller` 执行了一次对 `io.legato.kazusa` 的卸载（不是本
  轮脚本执行；重装后数据再次清空），因此恢复后的书籍/WebDAV 配置再次丢失；最终交付包安装时间为
  20:52:06，当前 `installed=true / enabled=1`、数据为干净状态；重新配置并恢复后才能继续真机
  阅读/云端验证。
- **3.27.5 测试**：定向单测 **17 个测试类、126 tests、0 failures、0 skipped**（WebDAV / 备份中心 /
  手表 / 恢复配置规整 / 阅读布局 / 隐藏入口）。新增 `WatchConfigHiddenHomeGateTest` 3 例；
  `WatchUploadViewModelTest` 18 例；`WatchReaderLayoutTest` 6 例。未跑全量既有单测/全量 lint；
  release 仅 `lintVitalRelease`。**comic release 未做运行时回归；真实云端恢复/计时因数据被清空且
  密码未知仍未重做。**

## 5. 视觉验收

- 截图由 `NextUiScreenshotTest`（Robolectric 真实 Compose 渲染，`zh-rCN`）生成并人工检查：
  `backup-center-phone-home.png`、`backup-center-phone-uploading.png`、
  `backup-center-phone-legacy.png`、`watch-round-home.png`、`watch-round-uploading.png`、
  `watch-square-home.png`、`watch-square-config.png`；已裁剪手表预览为 192×192 并保存至
  `docs/next/screenshots/`。
- 真实模拟器截图：`wear-round-launcher.png`、`wear-square-launcher.png`、
  `wear-round-connected.png`、`wear-round-uploaded.png`、`a10-backup-center.png`、
  `a10-release-backup-center.png`、`about-branded.png`、`wear-round-shape-setup.png`、
  `wear-round-unconfigured-home.png`、`wear-round-skip-config.png`、`wear-round-skip-home.png`、
  `wear-square-shape-setup.png`；并合成一张总览 `overview.png`
  （仅排版既有真实截图，不修改内容）。
- 人工检查关注：浅色/深色动态色可读性、旧版兼容徽标与文件名、上传阶段/字节进度、圆屏边缘未裁切、
  方屏整宽按钮、小屏可滚动。未做 TalkBack 真机朗读、不同字体缩放/系统语言的完整人工回归。


## 6. Release / 交付记录

签名使用本机生成的本地 keystore（RSA 4096；keystore 路径、alias 与口令不写入仓库，也不提交进 Git）；
**不是上游/官方签名**。首次安装本包需与旧签名版本二选一（或先用同一签名重签旧版）；包名仍为
`io.legato.kazusa`。

> **3.27.5（当前交付）**：3.27.0–3.27.4 的 GitHub Release 与 assets 保留；3.27.5 新增 Watch Backup
> 隐藏主页入口（连点配置 5 次）与圆屏阅读正文安全区二次修复（按安全总边距倒推、扣除手机样式 padding）。
> 同签名、`versionCode = 32705`、`versionName = 3.27.5`。

### 6.1 core（`appCoreRelease`，3.27.5）

- 构建：`:app:assembleAppCoreRelease`（JDK 21、`-Pandroid.r8.maxWorkers=2 --max-workers=2`、
  `-Dorg.gradle.jvmargs="-Xmx8g -XX:MaxMetaspaceSize=1536m -Dfile.encoding=UTF-8"`、
  同签名参数、`--no-configuration-cache`）。
  - 首次构建（隐藏入口+阅读安全区）：**BUILD SUCCESSFUL in 7m 57s**（`Lint found no errors or warnings`）；
  - 将隐藏入口扩展到未配置页的「立即上传」后的最终增量构建：**BUILD SUCCESSFUL in 6m 46s**
    （`minifyAppCoreReleaseWithR8`、`lintVitalAnalyzeAppCoreRelease`、`lintVitalAppCoreRelease` 成功，
    lintVital 报告 UP-TO-DATE；不是全量 lint）。
- 交付 APK：`dist/legado-next-3.27.5-core-universal-release.apk`，**29.17 MB**（30,589,052 bytes）；
  `SHA-256 = 36FE140F422E43DB8843878AAC99034A59FA0389C4AF526A5129BB91539F497B`。
- `aapt dump badging`：`package io.legato.kazusa`、`versionCode 32705`、`versionName 3.27.5`、
  `application-label 'Legado Next'`、`sdkVersion 26`、`targetSdkVersion 37`；universal 含
  arm64-v8a / armeabi-v7a / x86 / x86_64。
- `apksigner verify`：**Verifies**，v2/v3 均 true；V3 证书 SHA-256
  `73886a0b3212c5ff61f91d134abe4ff624634e20f6b7b6d624572c78282a7f65`（与 3.27.0–3.27.4 同证书）。
- **华为 GLL-AL00 真机（Android 10 / API 29 / 466×466 @320dpi / armeabi-v7a）实测（3.27.5 core release）**：
  - 安装：`pm disable-user --user 0 com.android.packageinstaller` → `adb install` / `install -r`
    （**Success**）→ `pm enable --user 0 com.android.packageinstaller`；当前 `versionCode=32705`、
    `versionName=3.27.5`、`installed=true / enabled=1`、`com.android.packageinstaller` enabled。
  - **圆屏阅读**：在带恢复手机样式/书籍的 3.27.4 上覆盖安装 3.27.5 后打开同一本书（详见 §4.8）：
    正文列约 x=90..400、首行 y≈60，全部退出圆弧；居中页脚 `81/103` 完整；无崩溃。
  - **Watch Backup 隐藏入口**：在「连接失败」首页连点 5 次「配置」→ `MainActivity` 进入前台；全新
    未配置首页连点 5 次「立即上传」→ `MainActivity` 书架；单击「配置」/「立即上传」→ 后台防抖后
    打开 `WebDAV 配置`（`mResumedActivity` 仍为 `WatchUploadActivity`）。并发 ADB 点按偶发未达阈值，
    重试一次成功；真人快速 5 连击可触发。
  - **数据状态**：测试期间系统 PackageInstaller 于 20:36:28 卸载过一次（非本轮脚本执行），重装后
    数据再次清空；最终 3.27.5 交付包安装时间 20:52:06，测试用无效 WebDAV 配置已 `pm clear`。
    当前为**干净安装**：书架为空、WebDAV 未配置、圆屏形状已选，MainActivity 停在书架；`firstInstallTime`
    当前显示 20:52:06。**需重新配置并恢复后才能继续真机云端/阅读验证。**
  - **未重测**：真实云端上传/恢复耗时（干净安装且密码未知）；3.27.4 阅读菜单/设置本轮未重测（3.27.4
    已验证）；Android 10 模拟器 About、全量 lint 未跑；comic release 未做运行时回归。
- R8 mapping 位于 `app/build/outputs/mapping/appCoreRelease/`；分包输出在
  `app/build/outputs/apk/appCore/release/`。

### 6.2 comic（`appComicRelease`，3.27.5）

- 构建：`:app:assembleAppComicRelease`（同签名参数、8GB heap、`--max-workers=2`）→
  **BUILD SUCCESSFUL in 8m 15s**；`minifyAppComicReleaseWithR8`、`lintVitalAnalyzeAppComicRelease`、
  `optimizeAppComicReleaseResources`、`packageAppComicRelease` 均完成；无 OOM。
- `lintVitalReportAppComicRelease`：**Lint found no errors or warnings**（release lintVital，不是全量 lint）。
- 交付 APK：`dist/legado-next-3.27.5-comic-universal-release.apk`，**191.82 MB**（201,143,774 bytes）；
  `SHA-256 = 569C85F13CB92A70FABE65A9B86253EBB4B6852CDDE0B9D68D5BE6918C9B6D8D`。
- `aapt dump badging`：`package io.legato.kazusa`、`versionCode 32705`、`versionName 3.27.5`、
  `application-label 'Legado Next'`、`minSdk 26`、`targetSdk 37`；universal 含
  arm64-v8a / armeabi-v7a / x86 / x86_64。
- `apksigner verify`：**Verifies**，v2/v3 均通过；证书 SHA-256 与 core 完全一致。
- 与 core 同一 `versionCode`、同一签名、同一 Release；`dist/SHA256SUMS-3.27.5.txt` 记录两包校验值。
  **comic release 未安装到设备做运行时回归**（仅 core release 在真机验证；comic 与 core 共享全部新增
  代码，差异在既有漫画推理引擎）。

### 6.3 交付文件

| 文件 | 大小 | SHA-256 |
| --- | ---: | --- |
| `dist/legado-next-3.27.5-core-universal-release.apk` | 29.17 MB | `36fe140f422e43db8843878aac99034a59fa0389c4af526a5129bb91539f497b` |
| `dist/legado-next-3.27.5-comic-universal-release.apk` | 191.82 MB | `569c85f13cb92a70fabe65a9b86253ebb4b6852cdde0b9d68d5be6918c9b6d8d` |
| `dist/SHA256SUMS-3.27.5.txt` | 3.27.5 校验清单 | — |
| `dist/SHA256SUMS.txt` | 3.27.0 + 3.27.1 + 3.27.2 + 3.27.3 + 3.27.4 + 3.27.5 校验清单 | — |
| `dist/RELEASE_NOTES-3.27.5.md` | 3.27.5 发布说明 | — |

- GitHub Release：**3.27.5**（id `RE_kwDOWZCFBs4dNUv5`）：
  <https://github.com/yangyang8002/legado-next/releases/tag/3.27.5>；core / comic /
  `SHA256SUMS-3.27.5.txt` 三资产 `uploaded`，GitHub 记录的 asset SHA-256 与上表一致；tag
  `3.27.5` / `legado-next-3.27.5` 已推送，commit `a7c625b54`。

两包均已 `apksigner verify`（v2/v3）通过；3.27.0–3.27.4 的 APK 保留作历史版本。
**3.27.5 core 已在华为 GLL-AL00 真机安装并验证隐藏主页入口与圆屏文字修复；当前真机为干净安装
（数据已清空），真实云端恢复计时与 3.27.4 阅读菜单/设置未重测；comic release 运行时、全量 lint、
Android 10 About 与全部既有单测未跑。**


## 7. 作者、关于页与开源署名（第二轮反馈修复）

- 通过本机 `gh auth status` / `gh api user` / `git config` 确认维护者身份：
  GitHub **yangyang8002**（`https://github.com/yangyang8002`）、站点 `https://yangyang8002.xin`。
- 新增 `constant/AppLinks.kt` 作为唯一链接来源；`ui/about/AboutScreen.kt`（Material）与
  `ui/about/MiuixAboutScreen.kt` 的作者、站点、GitHub、贡献者入口均改为本分支作者/仓库。
- 四套语言字符串（默认 / zh-rCN / zh-rTW / zh-rHK）：
  - `app_name` → `Legado Next` / `阅读 Next` / `閱讀 Next`；debug 为 `Legado Next·D` / `阅读 Next·D`。
  - `about_description`、`contributors`（作者）、`contributors_summary`（维护者 yangyang8002）更新；
  - 新增 `about_upstream_title` / `about_upstream_summary`，明确保留
    `gedoor/legado`、`HapeLee/legado-with-MD3` 与社区贡献者（GPL-3.0）鸣谢；
  - `about_open_project_homepage` 改为作者主页；`non_translat` 的站点/GitHub/邮箱/上游链接、
    `app_share_description` 下载地址更新；`assets/updateLog.md` 替换为本分支 3.27.0 更新日志与上游出处。
- 检查更新 `AppUpdateGitHub.repoPath` 改为 `yangyang8002/legado-next`，不再查询/下载旧分支 release
  （避免更新成不同签名/不同代码的版本）。
- Android 10 模拟器实际打开 Me → About 验证：debug 显示 `Legado Next·D`；**最终 core release 显示
  `Legado Next` / `3.27.0`**、`about_description` 含维护者与上游署名、Author 行
  `Maintainer yangyang8002 · GitHub / yangyang8002.xin`、`Upstream project and credits` 行完整；
  release 实际截图见 `screenshots/about-branded.png`。
- 新增 Robolectric `AboutBrandingTest` 3 个用例，校验字符串、链接与应用名归属，避免回归为旧作者。
- 开源协议与仓库：GPL-3.0（保留 `LICENSE.md`），源码/Issue 上传至
  <https://github.com/yangyang8002/legado-next>；完整 git 历史与上游来源见仓库提交/tag。
