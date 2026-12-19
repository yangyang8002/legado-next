# 华为 WebView 与 Android 10（API 29）兼容加固

本文记录 Legado Next 针对 Android 10（API 29，含用户口径下的鸿蒙 4）与华为/旧版
Chromium WebView 的兼容加固、验证方式与尚未覆盖的风险。实现范围仅限 WebView 注入脚本、
桥接调用、兼容工具、WebView 数据清理与对应测试；不修改 WebView 页面结构、`AndroidManifest.xml`
或 Gradle 构建配置。

## 1. 范围、基线与环境

- 仓库 `minSdk = 26`、`targetSdk/compileSdk = 37`，Android 10（API 29）本来就在安装范围内。
  本轮把 API 29 作为最低兼容验证基线，重点处理该基线及更旧 WebView 内核的脚本语法与框架差异。
- 用户口径：鸿蒙 4 对应 Android 10 / API 29。需要说明的是，部分 HarmonyOS 4 设备实际
  `Build.VERSION.SDK_INT` 会高于 29；本项目不依赖 SDK 版本硬编码做 WebView 兼容，也不使用隐藏系统
  属性猜测 HarmonyOS 版本。华为/荣耀设备统一按 `HUAWEI` / `HONOR` 的 manufacturer/brand 识别，
  所有脚本本身已降为 ES5，不依赖 UA 或 SDK 判断才安全。
- 已实测环境：AOSP Android 10 模拟器 `emulator-5556`，系统 WebView **74.0.3729.185**
  （Chromium 74），使用系统自带的 `org.chromium.webview_shell` 加载测试页。
- **AOSP WebView 74 ≠ 华为 WebView**：AOSP 74 能证明脚本在 Chromium 74 的 V8/Blink 上可解析、
  可执行；华为 WebView 的内核版本、JS 接口调度、Promise/`screen.orientation` 支持与 OEM 补丁都可能
  不同，且通常无法由用户自由升级到最新 Chromium。华为真机结论仍需单独验证（见第 6 节）。
- 本轮按 lead 要求**未运行 Gradle/lint**；Gradle 侧编译、单测与 lint 由 lead 统一执行。本文第 5 节
  列出已完成的独立验证与 lead 应补跑的 Gradle 命令。

## 2. 已知风险与回退策略

| 风险 | 旧 WebView 上的后果 | 本轮策略 |
| --- | --- | --- |
| `?.` / `??`（Chromium < 80）、箭头函数/`const`/`let`/展开/剩余参数（更旧内核或裁剪内核） | 注入脚本解析失败，整个页面拿不到 `run`/`ajaxAwait` 等桥函数 | 所有由 App 生成的注入脚本改为 ES5：`var`/`function`、`arguments`、显式判空；测试同时做 ES6+ 静态扫描、Rhino 编译与执行 |
| `screen.orientation` 缺失，或其 `lock`/`unlock`/`window.close` 只读 | 旧脚本 `window.$nameBasic?.` 直接首行语法错误；赋值异常中断 `window.close` | 所有属性访问显式判空；orientation 与 close 分别 `try/catch`；orientation 缺失时仅保留 `window.close`，不伪造 `screen` |
| 原生 `Promise` 缺失 | 调用桥函数时 `new Promise` 抛 `ReferenceError` | 优先使用原生 `Promise`（保持微任务语义）；仅缺失时退回最小 ES5 thenable，保证 `.then/.catch` 与桥结果可收到 |
| JS 接口尚未注入/注入失败 | `java.request` 抛同步异常或页面脚本永久 pending | 桥函数返回 rejected Promise（`JS bridge is unavailable: <fn>`）；result 回调读取 cache 失败时也安全结算，不留下未捕获异常 |
| `CustomEvent` 构造器不可用 | `applyDayNight` 注入脚本抛错，主题事件收不到 | `themeChangeScript` 优先 `CustomEvent`，退回 `document.createEvent('Event')`，整段 `try/catch` |
| WebView 特性探测（`WebViewFeature`/`WebSettingsCompat`）在 OEM 内核抛异常 | 主题设置中断 WebView 加载流程 | `setDarkeningAllowed` 整体 `try/catch`，失败时保持系统默认配色 |
| 华为 WebView 数据目录 `app_hws_webview` 未清理 | “清除 WebView 数据”后 Cookie/IndexedDB 仍在 | 与 `app_webview` 一并清理；逐项清理并聚合失败；只清已知目录，不删未知名称目录 |
| 渲染进程被回收（华为内存压力较常见） | 未覆盖 `onRenderProcessGone` 时系统可能连带杀宿主进程 | 复核现有 `WebViewClient` 均已覆盖并返回 `true`，本轮未改（见第 4 节） |
| 书源/RSS 自带的 `preloadJs` / `injectJs` 使用 ES6+ | 包装器已是 ES5，但用户代码自身仍会在旧内核报错 | 不自动改写用户脚本；文档明确提示书源作者避免 `?.`、`??`、箭头函数、`const`/`let` 等 |

## 3. 已做改动

### 3.1 `WebViewBridgeScripts`：纯 Kotlin 脚本生成器（新增）

文件：`app/src/main/java/io/legado/app/help/webView/WebViewBridgeScripts.kt`

不依赖 Android API，供 `WebJsExtensions` 与测试共同生成：

- `injectionScript(javaName, sourceName, cacheName, resultName)`：原 `JS_INJECTION`；
- `runOnlyInjectionScript(javaName, cacheName, resultName)`：原 `JS_INJECTION2`（保留兼容）；
- `basicScript(basicName)`：原 `basicJs`（orientation / close polyfill）；
- `themeChangeScript(isDark)`：`applyDayNight` 主题事件脚本；
- `selectionChangeScript(bridgeName)`：`VisibleWebView` 选区监听；
- `preloadScript(injectionScript, preloadJs)`：ES5 函数 IIFE 包装；
- `resultCallbackScript(resultName, requestId, success)`：异步结果回调，单引号字符串做转义；
- `injectionAssignments(cacheName, sourceName, javaName)`：原 `getInjectionString`，仍是 ES5。

ES5 转换要点（相对旧 `JS_INJECTION` / `JS_INJECTION2` / `basicJs`）：

1. `const`/`let` → `var`；箭头函数 → `function`；对象简写 `{ resolve, reject }` → 显式
   `{ resolve: resolve, reject: reject }`。
2. 剩余参数 `(...args)` → `arguments`；`params` 的 `.map` 改为 `for` 循环，仍把每个参数
   `p != null && typeof p.toString === 'function' ? p.toString() : null` 转成 `Array<String?>` 语义。
3. `window.xxx` 捕获与 `delete window.xxx` 保留；随机接口名（`nameJava`/`nameSource`/`nameCache`/
   `nameBasic`/`JSBridgeResult`）仍由 `WebJsExtensions` 的 `Uuid` + 随机字母生成，生成逻辑未改。
   删除操作用 `try { delete ... } catch (e) {}` 包住，避免不可配置属性导致后续脚本中断。
4. 局部变量名仍为 `java` / `source` / `cache`，保持 `preloadJs` 依赖的既有契约；`source` 只在完整
   注入脚本里捕获/删除，`runOnly` 脚本不读 `source`。
5. 16 个桥函数（`run`、`ajaxAwait`、`connectAwait`、`getAwait`、`headAwait`、`postAwait`、
   `webViewAwait`、`webViewGetSourceAwait`、`decryptStrAwait`、`encryptBase64Await`、
   `encryptHexAwait`、`createSignHexAwait`、`downloadFileAwait`、`readTxtFileAwait`、
   `importScriptAwait`、`getStringAwait`）名称、参数与 `java.request(funName, args, id)` 调用形式不变；
   `requestId` 格式仍为 `req_<name>_<timestamp>_<random>`。
6. 原生 `Promise` 存在时直接使用；缺失时 `BridgePromise` 提供最小 ES5 `then`/`catch` 实现，桥函数仍是
   Promise 风格，不改成回调式 API。`basicJs` 的 `lock/unlock` 在无 Promise 时返回最小 thenable。
7. `window.<JSBridgeResult>(id, success)` 的回调查找 `cache.getFromMemory(id)` 包在 `try/catch` 中；
   无 `cache`/无该方法时成功分支 resolve `null`、失败分支 reject 异常，并始终清理
   `JSBridgeCallbacks[id]`。
8. 旧 `basicJs` 的 `window.$nameBasic?.lockOrientation(...)` / `?.onCloseRequested()` 改为显式取值 +
   `typeof bridge[method] === 'function'` 判断，且允许桥稍后才出现（调用时再读 `window.<nameBasic>`）。

### 3.2 `WebJsExtensions` 委托与回调

文件：`app/src/main/java/io/legado/app/help/webView/WebJsExtensions.kt`

- `getInjectionString`、`JS_INJECTION`、`JS_INJECTION2`、`basicJs` 改为调用 `WebViewBridgeScripts`；
  `uuid`/`nameJava`/`nameSource`/`nameCache`/`nameBasic`/`JSBridgeResult` 生成逻辑未改。
- `request()` 的成功/失败回调改用 `WebViewBridgeScripts.resultCallbackScript(...)`，对 `id` 做 JS
  字符串转义；Java 桥方法名、参数与 `window[name]` 删除逻辑不变。

### 3.3 经 lead 授权的最小调用点修复（writeScope 外）

| 文件 | 修改 | 原因 |
| --- | --- | --- |
| `app/src/main/java/io/legado/app/ui/widget/dialog/BottomWebViewDialog.kt` | `buildInjectJsScript()` 与 `shouldInterceptRequest()` 的箭头 IIFE `(() => {...})();` 改为 `WebViewBridgeScripts.preloadScript(...)` | 仅改脚本本体不改包装器，Chromium 74 仍会在 `=>` 处解析失败 |
| `app/src/main/java/io/legado/app/ui/rss/read/RssReadWebController.kt` | 同上（`shouldInterceptRequest` 中预加载响应） | 同上 |
| `app/src/main/java/io/legado/app/ui/rss/read/VisibleWebView.kt` | selectionchange 注入由内嵌 `const text` 改为 `WebViewBridgeScripts.selectionChangeScript(...)` | `const` 在更旧内核不可用；同时补充 `getSelection`/桥对象判空 |
| `app/src/main/java/io/legado/app/help/JsExtensions.kt` | `getWebViewUA()` 由 `WebSettings.getDefaultUserAgent(appCtx)` 改为 `WebViewCompatibility.safeDefaultUserAgent(appCtx)` | WebView 不可用/被禁用/UA 获取失败时，书源 JS 调用不再直接抛错；同时移除因此不再使用的 `WebSettings` import |

除上述 4 处外，未改其他文件；`AndroidManifest.xml`、`build.gradle*`、`feature/backup`、
`feature/watch`、WebDAV 代码均未触碰。

### 3.4 `WebSettingsExtensions`

文件：`app/src/main/java/io/legado/app/utils/WebSettingsExtensions.kt`

- `applyDayNight` 改用 `WebViewBridgeScripts.themeChangeScript(isDark)`，消除旧
  `new CustomEvent(...)` 无保护写法。
- `setDarkeningAllowed` 把 `WebViewFeature`/`WebSettingsCompat` 调用整体放进 `try/catch`；
  失败时保持系统默认配色，不影响页面加载/JS 注入。

### 3.5 `WebViewCompatibility`：小而实用的兼容工具（新增）

文件：`app/src/main/java/io/legado/app/help/webView/WebViewCompatibility.kt`

- `parseChromiumMajor(ua)`：从 `Chrome/xx` 或 `Chromium/xx` 解析主版本；无法解析返回 `null`。
- `isLegacyChromium(major)` / `isLegacyWebView(ua)`：`major < 80` 视为旧内核（Chromium 80 才开始支持
  `?.`/`??`）。UA 无法解析时返回 `false`（未知不等同旧内核）；脚本已 ES5 化，不依赖此判断兜底。
- `isHuaweiFamilyDevice(manufacturer, brand)`：`HUAWEI` / `HONOR`（大小写、空白不敏感）；默认参数读
  `Build.MANUFACTURER`/`Build.BRAND`。
- `inspect(ua, manufacturer, brand)`：返回 `EngineInfo(userAgent, chromiumMajor, isLegacyChromium, isHuaweiFamilyDevice)`，供诊断/日志后续接入。
- `defaultUserAgentOrNull(context)` / `safeDefaultUserAgent(context, fallback)`：对
  `WebSettings.getDefaultUserAgent` 做异常与空值兜底；失败时返回
  `FALLBACK_USER_AGENT`（Android 10 通用 WebView，`Chrome/74.0.3729.185`，与 AOSP 模拟器同代）。
- `resolveUserAgent(configured, system, fallback)`：按“用户显式配置 → 系统默认 UA → 保底 UA”取值，
  空白按未配置处理。
- **未引入任何改变普通设备行为的分支或 hack**：`isHuaweiFamilyDevice` / `isLegacyWebView` 目前仅作为
  诊断能力；不按品牌切 WebView 设置、不关硬件加速、不改文件访问。

### 3.6 `WebViewDataCleaner`

文件：`app/src/main/java/io/legado/app/help/webView/WebViewDataCleaner.kt`

- 保留原有成功路径与目录语义：`app_webview` 保留目录本身只清子项；`app_hws_webview` 整目录删除。
- 平台数据清理逐项 `try/catch`（CookieManager 获取、`removeAllCookies`、`flush`、`WebStorage`、
  `WebViewDatabase`），任一失败都不再跳过后续平台步骤与磁盘目录清理；`CancellationException` 原样抛出。
- `removeAllCookies` 回调增加到 10 秒超时（旧/OEM WebView 回调可能永不返回），超时按失败上报，避免
  “清除数据”永久卡住。
- 失败时抛 `IOException`，消息包含未清空的目录名与平台异常摘要（保留
  `Unable to delete WebView data directories` 前缀）；原实现只给泛化消息并在平台异常时提前退出。
- 只清理 `app_webview` 与 `app_hws_webview`；不猜测/删除其他目录，避免误删应用数据。

## 4. Android 10 / API 29 审计发现

审计范围：WebView 调用链、`help/webView`、`utils/WebSettingsExtensions.kt`、电池优化工具、通知/存储/
权限/窗口/Compose 相关现有代码，以及 `feature/backup`、`feature/watch` 新代码（只读检查，其他队友
仍在修改，最终以 lead 合并后 lint 为准）。

### 4.1 WebView 调用链

- `BottomWebViewDialog.applyPreferredHeight`：`currentWindowMetrics` / `WindowInsets.Type` 有
  `Build.VERSION.SDK_INT >= Build.VERSION_CODES.R` 保护，API 29 走 `ViewCompat.getRootWindowInsets`
  分支。
- `ActivityExtensions.windowSize/fullScreen/setLightStatusBar`、`ReadBookController.upSystemUiVisibility`：
  使用 `WindowMetrics`/`WindowInsets.Type`/`WindowInsetsController` 处均有 `>= R` 保护。
- `ReadAloudCapsule` 的 `maximumWindowMetrics`、`ReadAloudOverlayWindow`/`VideoFloatingWindow` 的
  `createWindowContext` 均有 `>= 30` 保护；`maximumWindowMetrics` 有 `>= 30` 保护。
- `BaseActivity` 的 `OnBackInvokedDispatcher` 有 `>= TIRAMISU` 保护；`WindowCompat.setDecorFitsSystemWindows`
  为 AndroidX 兼容调用。
- `WebViewRenderProcessGuard` 使用的 `onRenderProcessGone` 为 API 26，`minSdk 26`，API 29 可用。
- 渲染进程回收：`BackstageWebView`（两种 client）、`BottomWebViewDialog`、`RssReadWebController`、
  `BookInfoScreen`（主 WebView 与弹窗）、`WebViewRouteScreen`、`SourceLoginSheets`、`DictSheet` 均已覆盖
  `onRenderProcessGone`；本轮复核未发现遗漏，也未改动其行为。
- 其他直接注入脚本：`BackstageWebView` 的 `window.result = ...`、`WebViewModel`/`RssReadRouteScreen`
  的 `document.documentElement.outerHTML`、`WebViewRouteScreen` 的 `!!window._cf_chl_opt`、
  `BookInfoScreen` 的 `bookInfoWebIntroHeightJs` 均为 ES5；`RssReadWebController` 注入的
  `source.injectJs` 属于书源自带脚本，不自动改写。

### 4.2 通知 / 存储 / 权限 / 其他

- `NotificationCompat.Builder.setForegroundServiceBehavior(...)`：AndroidX 兼容封装，API 29 安全；
  `WebService.specialUseType` 使用 `FOREGROUND_SERVICE_TYPE_SPECIAL_USE` 前有
  `>= UPSIDE_DOWN_CAKE` 保护。
- `ContextExtensions` 中 `PendingIntent.FLAG_MUTABLE` 仅在 `>= S` 分支使用；`FLAG_IMMUTABLE` 为旧版本
  也可安全传入的常量。
- `Request.getDeniedPermissions` 的 `Environment.isExternalStorageManager()` 只在
  `Permissions.isManageExternalStorage()` 为真时调用，后者检查 `>= R`；API 29 走
  `READ/WRITE_EXTERNAL_STORAGE`。
- `ContextCompat.RECEIVER_EXPORTED`（`DownloadService`、`ReadBookController`）为 AndroidX 兼容常量，
  旧版本由 `ContextCompat.registerReceiver` 处理。
- `requestLegacyExternalStorage="true"` 在 API 29 生效、Android 11+ 被系统忽略；这是既有配置，本轮未改。
- `feature/backup` 与 `feature/watch`（审计时快照）：未发现 `Build.VERSION` 相关 API >29 分支、
  `WindowManager` 危险调用或通知/存储新 API；`WindowInsets.safeDrawing` 为 Compose 兼容封装，
  `Configuration.isScreenRound` 为 API 23。仍建议 lead 在合并后统一跑 lint 复核其他队友最终版本。

### 4.3 既有 lint 基线

`app/lint-baseline.xml` 中已有 8 条 `NewApi`（API 33 AGSL）：`BgEffectBackground.kt` 的
`BgEffectPainter(...)` 与 `BgEffectModifier.kt` 的 `updateResolution/updateBoundIfNeeded/...`。
调用前有 `val shaderSupported = remember { isRuntimeShaderSupported() }; if (!shaderSupported) ... return`
的运行时分支（`BgEffectBackground.kt`、`PlayerBackground.kt`），本轮未改动；miuix 库内部实现未在
本轮展开审计，API 29 上依赖该 guard 返回 false。除此之外未发现无保护的 API >29 调用。

### 4.4 建议（未直接改）

- 暂不需要为 Android 10/华为修改 `AndroidManifest.xml` 或 Gradle 配置；不要把 OEM WebView 兼容做成
  全局 `hardwareAccelerated=false`、放宽 `allowFileAccess` 或按品牌禁用 WebView 等 hack。
- 可在崩溃诊断中补充 `WebViewCompatibility.inspect(WebViewCompatibility.defaultUserAgentOrNull(appCtx))`
  的 Chromium 主版本/华为标记（`CrashHandler` 已记录 `WebViewUserAgent`），便于真机问题定位。
- 若后续确认某些书源 `preloadJs`/`injectJs` 在旧内核失败，优先在书源编辑/校验侧提示，而不是自动改写
  用户脚本。
- `WebViewDataCleaner` 目录名是已知约定；若华为真机发现其他数据目录，先以真机文件树验证再决定是否加入，
  不要删除未知目录。

## 5. 验证

### 5.1 开发阶段独立验证（未运行 Gradle）

1. **独立 Kotlin 编译 + JUnit（纯 JVM）**
   - 用 JDK 21 兼容的 Kotlin 2.4.20 编译器单独编译 `WebViewBridgeScripts`、`WebViewCompatibility`、
     `WebViewDataCleaner` 及 `app/src/test/java/io/legado/app/help/webView/` 下纯 JVM 测试，
     再用 JUnit 4.13.2 + Rhino 1.8.1 运行：**30 tests, 0 failures**。
   - 注意：实测 Rhino 1.8.1 的 `VERSION_1_8` 仍会接受箭头函数、`const`/`let`、剩余参数、模板字符串
     与解构，不能单独作为 ES5 门禁；因此 `Es5SyntaxCheck` 在剥除字符串/注释后额外拒绝 ES6+
     关键字、操作符与常见 ES6 全局/静态方法，Rhino 编译只负责结构校验。
   - 覆盖：ES5 静态门禁（负例 + 正例）、Rhino `VERSION_1_8` 编译、注入脚本（同步/延迟回调、成功/
     失败拒绝、参数转换、`window` 属性删除、registry 清理、桥缺失）、`basicJs`（orientation/close/
     缺 screen/缺桥）、`themeChangeScript`（CustomEvent/createEvent/缺对象）、`selectionChangeScript`
     （选区/空选区/缺桥）、`WebViewCompatibility` 解析与回退、`WebViewDataCleaner` 目录与失败聚合。
2. **acorn 8.15 + Node 23 行为验证（使用实际 Kotlin 渲染出的脚本）**
   - 用 Java runner 调用已编译的 `WebViewBridgeScripts` 输出真实脚本（非手抄模板），以
     `acorn.parse(src, { ecmaVersion: 5 })` 解析：`injection`、`injection2`、`basic`、`theme`、
     `selection`、`preload` 全部 **ES5 PARSE OK**。
   - 在 Node `vm` 中分别注入原生 `Promise` 与强制 `Promise = undefined` 运行：桥解析/拒绝、
     变参/固定参数、延迟回调、`window` 删除、`preload` 局部 `java/source/cache`、orientation/close、
     主题与选区脚本全部通过。
3. **AOSP Android 10 模拟器真实 WebView 74（`emulator-5556`，`org.chromium.webview_shell`）**
   - 测试页从宿主本地 HTTP 服务加载，脚本原样使用 `WebViewBridgeScripts` 渲染结果；页面通过
     `<img>` 回调上报结果。
   - 主测试页 **15/15 通过、`page-errors` 为空**：`run`/`ajaxAwait`/`downloadFileAwait` 的 Promise
     解析、失败拒绝、变参转换、`window` 桥属性删除、`java/source/cache` 可见、`source.getKey()`、
     `screen.orientation.lock/unlock`、`window.close` 桥接、主题事件、`selectionchange`（覆盖
     `getSelection` 返回 `hello` 并成功回调）。
   - 预加载包装测试页 **7/7 通过、errors 为空**：ES5 IIFE 内 `java/source/cache` 可见、`run('preload')`
     解析为 `value:run:preload`、IIFE 外不泄漏 `run/java`、`window` 桥属性仍被删除。
   - 说明：Chromium 74 本身已支持箭头函数/`const`/`let`/展开，所以本次模拟器实测主要证明
     `basicJs` 的 `?.` 等已被消除且脚本在真实旧内核上可运行；对更旧内核的 ES5 保证由 ES5 扫描/
     acorn 与 Rhino 执行共同提供。
4. **静态检查**：`git diff --check` 干净（exit 0）。
5. **开发阶段未执行**：Gradle 编译/单测/lint 由 lead 在集成后统一执行，结果见 5.2；华为真机未测。

### 5.2 集成后的 Gradle / 模拟器验证（lead 实际执行）

1. **编译与定向单测**：通过 `GRADLE_USER_HOME` 使用与工程同盘的 Gradle 缓存（绕过 Windows KSP 跨盘问题）。
   - `:app:compileAppCoreDebugKotlin` / `:app:assembleAppCoreDebug`：BUILD SUCCESSFUL。
   - 定向单测（`io.legado.app.lib.webdav.*`、`feature.backup.*`、`feature.watch.*`、
     `help.webView.*`、`compat.*`、WebDav 兼容/策略、关于页品牌、截图测试）共 **153 tests, 0 failures**，
     其中 `help.webView.*` 30 个（脚本 14 + 兼容工具 9 + 数据清理 7）、`compat.*` 4 个均为
     Robolectric **`@Config(sdk = [29])`** 用例；实际使用
     `-ProbolectricRepoUrl=https://maven.aliyun.com/repository/public` 拉取 API 29/35 运行时。
2. **Android 10 AOSP 模拟器（API 29，WebView 74.0.3729.185）**：
   - 安装 universal debug APK，实际启动 Welcome → 引导 → Me → 设置 → Backup and Restore →
     Backup Center，运行正常（见 `docs/next/screenshots/a10-backup-center.png`）。
   - 用 `LegacyBackupRestoreTest`（androidTest）实际调用 `Restore.restoreLocked` 恢复旧版
     `backup2024-05-01.zip`（`config.xml` + 明文 `servers.json`），旧服务器与 WebDAV 设置正确恢复，
     `OK (1 test)`（日志：`app/build/outputs/next-screenshots/legacy-restore-instrumentation.txt`）。
3. **尚未在此环境执行的验证**：
   - 应用内带 `preloadJs` 的 RSS / 正文 WebView 页面手工走查；
   - 华为 / HarmonyOS 4 真机；
   - 全量 lint（本轮未执行 `lintAppCoreDebug`，不能宣称 lint 全绿）。

复现命令：

```powershell
$env:GRADLE_USER_HOME = '<与仓库同盘的 Gradle 缓存目录>'   # 避免 KSP 跨盘根路径问题
.\gradlew.bat :app:testAppCoreDebugUnitTest `
  --tests "io.legado.app.help.webView.*" --tests "io.legado.app.compat.*" `
  -ProbolectricRepoUrl=https://maven.aliyun.com/repository/public --no-configuration-cache
```

模拟器 `emulator-5556` 应用内手工验证建议：

- RSS 阅读页带 `preloadJs` 的源：页面能显示、`run`/`ajaxWeb`/`ajaxAwait` 正常返回，无
  `SyntaxError`/`ReferenceError`；`screen.orientation.lock`/`window.close` 不报错（可看 WebView console）。
- 正文/简介弹窗（`BottomWebViewDialog`）带 `preloadJs`、以及 `WebViewRouteScreen`/`BookInfoScreen`
  的 WebView 注入路径。
- 书源 JS 调用 `getWebViewUA()` 返回非空（即使系统 WebView 不可用也应回退到 Chrome/74 UA）。
- 设置中“清除 WebView 数据”：成功后重启；重复执行不报错；设备上确认 `app_webview` 与
  `app_hws_webview` 均已清理（可用 `run-as` 或 root 查看 `dataDir`）。

## 6. 尚未验证的风险与华为真机清单

1. **华为/HarmonyOS 4 真机未验证**：无法确认具体华为 WebView 内核版本、`screen.orientation`/
   `window.close` 可写性、JS 接口注入时序、Promise 实现与 `removeAllCookies` 回调行为；
   AOSP Chromium 74 的结果不能直接外推到华为内核。
2. **`app_hws_webview` 路径**：沿用仓库已有实现与已知华为数据目录约定；若真机版本使用其他目录或
   存在多 profile，需用真机文件树确认后再扩展（不要盲删未知目录）。
3. **更旧内核（Chromium < 49/32）**：ES5 语法已由静态门禁与 acorn 保证，但无对应真机/模拟器；
   原生 `Promise` 缺失时的最小 thenable 不支持 `Promise.all`/`Promise.race`/async-await（这些本来
   也需要原生 Promise 或用户脚本自行处理）；若极端旧内核需要完整 Promise polyfill，应单独评估。
4. **书源提供的 `preloadJs`/`injectJs`**：未被转换；使用 `?.`/`??`/箭头函数的书源在旧内核仍会失败，
   需书源作者改写，或后续在源校验中提示。
5. **`WebViewDataCleaner.clear()` 平台调用**：只有目录清理有纯 JVM 测试；Cookie/WebStorage/
   WebViewDatabase 与 10 秒超时路径需真实 WebView/Robolectric 或真机验证；平台回调若异常慢会在
   10 秒后按失败上报（目录仍已尝试清理）。
6. **Robolectric API 29 测试已通过**（`Android10WebViewCompatibilityTest` 4/4、WebDAV API 29 等），
   但 Robolectric 只覆盖 JVM 语义，不替代 WebView 渲染实测；真实 WebView 74 的以下验证来自开发阶段
   的系统 `webview_shell` 测试页（见 5.1），不是应用内页面手工走查。
7. **lint 未执行**：核心 debug 编译/打包与 153 个定向单测通过；全量 lint、Comic 变体及 release R8
   验证以 `docs/next/VERIFICATION.md` 的最终记录为准。
8. **现有 8 条 AGSL `NewApi` lint 基线**：依赖 `isRuntimeShaderSupported()` guard；本轮未验证
   miuix 内部实现，也未在 API 29 真机/模拟器上触发动态背景路径。

华为真机验证建议记录：设备型号、HarmonyOS/EMUI 版本、`Build.VERSION.SDK_INT`、系统 WebView 包名与
版本（`adb shell dumpsys webviewupdate`）、RSS/书源页 console 是否报错、清除数据前后
`app_webview`/`app_hws_webview` 文件变化、`getWebViewUA()` 返回值。
