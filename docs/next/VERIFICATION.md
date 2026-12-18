# Legado Next 3.27.0 验证记录

记录日期：2026-12-18（Asia/Shanghai）。所有结果来自本机实际执行；未执行或仅由开发阶段离线脚本验证的项目
会单独标明，不混入“已通过”。

## 1. 环境

| 项目 | 值 |
| --- | --- |
| 工程 | `E:\github\yuedunext`（Windows，AMD Ryzen 7 5800X / 32 GB） |
| JDK | Oracle JDK 21.0.12（Gradle 运行环境） |
| Gradle | 9.8.0；UI fork 子模块使用 9.6.0 / 8.14.3 |
| Android SDK | Platform 36 / 37.0 / 37.1 / 37.2；Build-Tools 36.0.0 / 37.0.0 |
| 关键变体 | `appCoreDebug`、`appCoreRelease`（另见 release 记录） |
| 模拟器 | Android 10 AOSP x86_64（API 29，WebView 74.0.3729.185）；Wear OS 5.1 圆屏（384×384@320dpi=192dp）与方屏（360×360） |

> Windows 构建注记：Gradle 缓存位于 C 盘时，Glide KSP 在 Windows 上会因「工程在 E 盘、转换缓存
> 在 C 盘」报 `this and base files have different roots`。把 Gradle 缓存复制到 E 盘并使用
> `GRADLE_USER_HOME=E:\gradle-home` 后构建正常。这是 Windows 工具链问题，不改业务代码。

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
$env:GRADLE_USER_HOME = 'E:\gradle-home'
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

结果：**21 个测试类，149 tests，0 failures，0 skipped**（Gradle `BUILD SUCCESSFUL`）。

| 测试类 | 用例数 | 覆盖 |
| --- | ---: | --- |
| `WebDavUploadTest` | 9 | 真实字节进度、重试/退避、取消、非重试 4xx、上传内容 |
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
| `WatchLauncherControllerTest` | 9 | 运行时 launcher 组件名/包名/先 alias 后禁用/失败保护；FEATURE_WATCH / UI_MODE_WATCH / 小屏与圆屏兜底、普通手机不误判 |
| `WatchDisplayPreferencesTest` | 3 | 首次选择的圆/方屏值往返、大小写/空白容错、损坏值回退 |
| `WebViewBridgeScriptsTest` | 14 | ES5 门禁、Rhino 编译/执行、桥接成功/失败、window 删除、Promise 回退 |
| `WebViewCompatibilityTest` | 9 | Chromium 主版本解析、华为识别、UA 回退、引擎快照 |
| `WebViewDataCleanerTest` | 7 | `app_webview` / `app_hws_webview` 目录清理、失败聚合、超时 |
| `Android10WebViewCompatibilityTest` | 4 | `@Config(sdk=[29])` 兼容工具与脚本语义 |
| `NextUiScreenshotTest` | 7 | 生成备份中心/手表圆方屏设计验收图（非布局断言） |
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

### 4.3 首次进入「圆屏 / 方屏选择 → 下一步」实测（第二轮反馈修复）

- **圆屏（192dp，384×384）**：卸载重装 debug APK 后首次启动直接进入新选择页，UI dump 仅有
  `Choose watch screen / Round / Square / Next`，全部位于 192dp 圆内；截图
  `screenshots/wear-round-shape-setup.png`。
  - 点击 `Square` → 再点 `Round` → 点 `Next`：**成功进入 WebDAV 配置页**，页首显示「屏幕形状」
    双选；`shared_prefs/watch_upload_display.xml` 写入 `screen_shape=round`、
    `shape_setup_complete=true`；截图 `screenshots/wear-round-shape-next.png`。
  - 在配置页切到 `Square`，pref 变 `square`；切回 `Round`，pref 变 `round`。按返回关闭配置后
    强杀并重新启动：**不再出现首次选择页**，直接进入首页（且保持所选的圆屏布局）。
  - 本机运行日志与 UI 树确认 `Next` 可点；旧实现中若设备 `isScreenRound` 误报为方屏，首次选择页
    现在固定用圆屏安全区；同时 `FEATURE_WATCH` 之外增加 `UI_MODE_TYPE_WATCH`、小屏与圆屏兜底。
- **方屏（180dp，360×360）**：卸载重装后首次启动显示同样的选择页（标题分两行），`Next` 可点；
  点击后进入 WebDAV 配置，pref 写入 `screen_shape=square`、`shape_setup_complete=true`；
  截图 `screenshots/wear-square-shape-setup.png`。
- 相关单测：`WatchDisplayPreferencesTest` 3 个、`WatchLauncherControllerTest` 9 个（新增 3 个检测
  策略用例）、`WatchUploadLayoutPolicyTest` 10 个全部通过。

## 5. 视觉验收

- 截图由 `NextUiScreenshotTest`（Robolectric 真实 Compose 渲染，`zh-rCN`）生成并人工检查：
  `backup-center-phone-home.png`、`backup-center-phone-uploading.png`、
  `backup-center-phone-legacy.png`、`watch-round-home.png`、`watch-round-uploading.png`、
  `watch-square-home.png`、`watch-square-config.png`；已裁剪手表预览为 192×192 并保存至
  `docs/next/screenshots/`。
- 真实模拟器截图：`wear-round-launcher.png`、`wear-square-launcher.png`、
  `wear-round-connected.png`、`wear-round-uploaded.png`、`a10-backup-center.png`、
  `a10-release-backup-center.png`、`about-branded.png`、`wear-round-shape-setup.png`、
  `wear-round-shape-next.png`、`wear-square-shape-setup.png`；并合成一张总览 `overview.png`
  （仅排版既有真实截图，不修改内容）。
- 人工检查关注：浅色/深色动态色可读性、旧版兼容徽标与文件名、上传阶段/字节进度、圆屏边缘未裁切、
  方屏整宽按钮、小屏可滚动。未做 TalkBack 真机朗读、不同字体缩放/系统语言的完整人工回归。

## 6. Release / 交付记录

签名使用本机生成的本地 keystore（`E:\github\legado-next-signing\legado-next.jks`，RSA 4096，
alias `legado-next`，不提交进 Git）；**不是上游/官方签名**。首次安装本包需与旧签名版本二选一
（或先用同一签名重签旧版）；包名仍为 `io.legato.kazusa`。

### 6.1 core（`appCoreRelease`）

- 构建：`:app:assembleAppCoreRelease`，带 `-PRELEASE_STORE_FILE/-PASSWORD/-KEY_ALIAS/-KEY_PASSWORD`；
  使用 `--max-workers=2 -Pandroid.r8.maxWorkers=2`（本机 32 GB 同时开着 3 个模拟器时 R8 曾因原生内存
  不足崩溃一次；关闭模拟器/Kotlin daemon 后重试 **BUILD SUCCESSFUL in 8m 20s**，不是代码错误）。
- 第二轮反馈修改（首次圆/方屏选择 + 作者/关于页归属）后重编：`:app:compileAppCoreReleaseKotlin`
  成功（2m 39s），结束 Kotlin daemon 后 `:app:assembleAppCoreRelease` 再次 **BUILD SUCCESSFUL in
  8m 20s**；`lintVitalReportAppCoreRelease` 仍为 **Lint found no errors or warnings**。
- 任务：`minifyAppCoreReleaseWithR8`、`lintVitalAnalyzeAppCoreRelease`、`packageAppCoreRelease` 成功。
  `lintVitalReportAppCoreRelease` 输出 **Lint found no errors or warnings**（这是 release lintVital，
  不是全量 `lintAppCoreDebug`；baseline 有 545 条未命中提示，仓库既有）。
- 交付 APK：`dist/legado-next-3.27.0-core-universal-release.apk`，**29.15 MB**；
  `SHA-256 = 67310FB7BF85123D4465298B82F16FFD837B9E9252518387DD0696C77E93669F`。
- `aapt dump badging`：`package io.legato.kazusa`、`versionCode 32700`、`versionName 3.27.0`、
  `application-label 'Legado Next'` / `application-label-zh-CN '阅读 Next'` /
  `application-label-zh-TW '閱讀 Next'`、`sdkVersion 26`、`targetSdkVersion 37`；native-code 含
  arm64-v8a / armeabi-v7a / x86 / x86_64
  （universal 可装模拟器与真机）。
- `apksigner verify --verbose --print-certs`：**Verifies**，v2/v3 均 true，1 个 signer。
- Gradle 同时输出 `app-app-core-arm64-v8a-release.apk`（22.88 MB）与
  `app-app-core-armeabi-v7a-release.apk`（22.44 MB），位于 `app/build/outputs/apk/appCore/release/`。
- **R8 release 运行回归（core）**：把 `dist/legado-next-3.27.0-core-universal-release.apk` 安装到
  AOSP Android 10（API 29）模拟器，实际完成 Welcome → 备份恢复引导 → 主题 → 主界面 → Me →
  More Settings → Settings → Backup and Restore → **Backup Center**；无 FATAL EXCEPTION，备份中心
  未配置态正常渲染（`screenshots/a10-release-backup-center.png`）。这验证了 R8 最小化/资源压缩后的
  核心启动与备份中心页面可运行；release 包上的实际上传/恢复与手表端未另行回归（这些用 debug 包验证）。
- **最终重编（首次选择页 + 品牌修改）后的 core release 再次回归**：`adb install -r` 覆盖同签名旧包
  保留数据，启动到 MainActivity → Me → About，实际显示 `Legado Next / 3.27.0`、Author
  `Maintainer yangyang8002 · GitHub / yangyang8002.xin` 与 `Upstream project and credits`；
  无 FATAL EXCEPTION，截图 `screenshots/about-branded.png`。重启后的 About 可访问也说明 R8 保留的
  Compose/导航/资源路径正常。

### 6.2 comic（`appComicRelease`）

- 首轮构建（3.27.0 初版）曾以默认 `-Xmx4g` 成功；第二轮加入首次选择页与品牌字符串后重编：
  1. `:app:compileAppComicReleaseKotlin` → **BUILD SUCCESSFUL in 2m 21s**；结束 Kotlin daemon。
  2. `:app:assembleAppComicRelease`（同样签名参数，`-Pandroid.r8.maxWorkers=2 --max-workers=2`）
     第一次在 `minifyAppComicReleaseWithR8` 失败：`ERROR: R8: java.lang.OutOfMemoryError: Java heap
     space`（Gradle daemon 日志，非代码错误）。
  3. 关闭旧 daemon 后以 `-Dorg.gradle.jvmargs="-Xmx8g -XX:MaxMetaspaceSize=1536m -Dfile.encoding=UTF-8"`
     重试：**BUILD SUCCESSFUL in 7m 57s**；`minifyAppComicReleaseWithR8`、
     `lintVitalAnalyzeAppComicRelease`、`optimizeAppComicReleaseResources`、`packageAppComicRelease`
     均完成。故 `dist/` 的 comic 包是 **8 GB heap** 下重编的最终产物。
- `lintVitalReportAppComicRelease`：**Lint found no errors or warnings**（release lintVital，不是全量
  lint；与 core 一样有 545 条 baseline 未命中提示，属仓库既有）。
- R8 过程提示 Gradle daemon 4 GiB heap 接近上限并在构建结束后重启；未导致构建失败。
  `stripAppComicReleaseDebugSymbols` 提示部分第三方 native 库无法 strip，按原样打包（`libonnxruntime.so`
  等既有推理库），不是本次新增问题。
- 交付 APK：`dist/legado-next-3.27.0-comic-universal-release.apk`，**191.8 MB**；
  `SHA-256 = 8AC197B761E0EF54EF3AD985A855A5F9647778AEE71324E00945B9CD965D003C`。
- `aapt dump badging`：`package io.legato.kazusa`、`versionCode 32700`、`versionName 3.27.0`、
  `application-label 'Legado Next'` / `application-label-zh-CN '阅读 Next'` /
  `application-label-zh-TW '閱讀 Next'`、`minSdk 26`、`targetSdk 37`；native-code 含
  arm64-v8a / armeabi-v7a / x86 / x86_64。
- `apksigner verify --verbose`：**Verifies**，v2/v3 均 true；证书 SHA-256 与 core 完全一致
  (`73886a0b3212c5ff61f91d134abe4ff624634e20f6b7b6d624572c78282a7f65`)。
- 同目录另输出 `app-app-comic-arm64-v8a-release.apk`（71.19 MB）、
  `app-app-comic-armeabi-v7a-release.apk`（58.77 MB）。
- 与 core 同一 `versionCode`、同一签名、同一 Release；`dist/SHA256SUMS.txt` 记录两包校验值。
  **comic release 未安装到设备做运行时回归**（仅 core release 已做 A10 启动/备份中心冒烟；comic 与
  core 共享全部新增代码，差异在既有漫画推理引擎）。

### 6.3 交付文件

| 文件 | 大小 | SHA-256 |
| --- | ---: | --- |
| `dist/legado-next-3.27.0-core-universal-release.apk` | 29.15 MB | `67310fb7bf85123d4465298b82f16ffd837b9e9252518387dd0696c77e93669f` |
| `dist/legado-next-3.27.0-comic-universal-release.apk` | 191.82 MB | `8ac197b761e0ef54ef3ad985a855a5f9647778aee71324e00945b9cd965d003c` |

两包均已 `apksigner verify`（v2/v3）通过；R8 mapping 位于
`app/build/outputs/mapping/appCoreRelease/` 与 `app/build/outputs/mapping/appComicRelease/`。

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
