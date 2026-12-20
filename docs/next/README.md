# Legado Next 3.27.5

![Legado Next 3.27.5 效果总览：手机备份中心、Android 10 Release 实测、圆屏与方屏手表](screenshots/overview.png)

> 作者 / 维护者：**yangyang8002** ｜ [GitHub](https://github.com/yangyang8002) ｜
> [yangyang8002.xin](https://yangyang8002.xin) ｜
> 项目主页：[yangyang8002/legado-next](https://github.com/yangyang8002/legado-next)
>
> 基于 gedoor/legado 与 HapeLee/legado-with-MD3 修改，遵循 GPL-3.0；应用内「关于」页已改为
> 展示本分支作者与自己的链接，同时保留「上游项目与鸣谢」入口。

> 基于 **Legado with MD3** 备份源码的增量版本：在原有 Material 3 Expressive 阅读体验之上，
> 重做 WebDAV 备份链路、加入备份中心，并为圆屏 / 方屏手表提供独立上传入口；同时加固
> Android 10（API 29）与华为 / 旧版 Chromium WebView 兼容。

## 源码来源与基线

- `gedoor/legado` 原仓库当前只剩公告与说明，已不包含可构建源码。
- 本仓库从 GitHub 上仍在维护、且已有大面积 Compose + Material 3 重构的备份分支
  [HapeLee/legado-with-MD3](https://github.com/HapeLee/legado-with-MD3) 拉取，基线提交
  `c42f954830ab2c36ca411dc75d88ccf590ab8ce1`（2026-12-11）。
- 另拉取 [LegadoTeam/legado](https://github.com/LegadoTeam/legado)（提交
  `330e606c4d57e08adc056ff8ab7a4132c784da9a`）作为备份格式与恢复行为的对照。
- 版本号更新为 **3.27.5**；包名与应用身份（`applicationId = io.legato.kazusa`、namespace
  `io.legado.app`）保持不变。本交付包使用新生成的本地构建签名，**不能直接覆盖官方/上游签名版本**；
  要保留原有应用数据，请先备份旧应用数据并用同一签名密钥重签，或继续使用旧版签名流程构建。

## 新增能力

### 1. 备份中心（Material 3 Expressive，Compose）

入口：**我的 → 备份与恢复 → 顶部「备份中心」卡片**。

![备份中心首页](screenshots/backup-center-phone-home.png)

- 连接状态 Hero：已连接 / 检查中 / 失败 / 未配置 / 未测试，服务器、账号、目录、设备、密码状态一屏可见；
  服务器 URL 内嵌的账号密码、query、fragment 不会展示。
- 一键上传：阶段化展示（准备 → 压缩 → 上传 → 重试 → 校验 → 收尾），**真实字节进度**
  （`bytesSent / totalBytes` 与百分比）、重试次数；取消立即打断网络请求；失败原因可读并可重试。
- 云端版本：列出全部 `backup*.zip`，区分「最新版本」「旧版兼容」，显示设备、时间、大小；旧版
  `backup.zip` / `backupYYYY-MM-DD.zip` 明确标注「仍可恢复」。
- 恢复：确认后展示下载字节进度、解压恢复、收尾三阶段；失败可重试；旧版备份同样走此入口。
- 删除：二次确认；删除最新项后自动重排「最新」标记。
- 版本保留：不限 / 3 / 5 / 10 份可选。默认**不限、不自动删除**；只有用户主动设置后才在上传成功后清理
  最旧版本，且永不删除刚上传的那一份。
- 配置 Sheet：URL、目录、设备名、账号、密码；默认掩码显示；「保存」与「保存并测试」；URL 缺 scheme
  自动补 `https://`，目录去首尾 `/`，密码原样保留；保存失败保留草稿。

### 2. WebDAV 上传体验与兼容性

- **真实进度 + 有限重试**：文件 PUT 通过包装 `RequestBody` 统计实际写入字节；网络异常与 5xx 做最多 3 次
  指数退避重试；HTTP 429 只有在服务器给出 `Retry-After` 时才按该间隔重试（上限 30 秒），没有
  `Retry-After` 立即报错，避免 OpenList/AList 登录失败锁定期的 429 越重试锁定越久；401/403/404/409
  立即失败；取消协程会取消 OkHttp Call。
- **协议兼容**：PROPFIND 使用标准 `application/xml; charset=utf-8`；显式禁用 OkHttp 缓存，避免旧成功
  结果掩盖断网/改密码；`check()` 不再把网络错误当成功；207/404 等状态按语义处理；错误带状态码与分类。
- **跨域重定向鉴权修复**：仅通过 network interceptor 按同源（host + 有效端口）附加 Basic 凭据，跨源
  302（例如跳转到 OneDrive/CDN 临时链接）不会泄露 Authorization；覆盖 302→另一端口测试。
- **上传后校验**：PUT 成功后 PROPFIND `Depth: 0` 校验文件存在与大小，失败不会静默当作成功。
- **错误不再吞掉**：旧路径里「上传失败只记日志、UI 仍提示备份成功」的行为已移除。
- **429 / 404 可诊断**：OpenList/AList 的 429 可能是账号密码连续错误触发的约 5 分钟登录锁定（不是单纯
  请求太快）；错误文案会提示核对账号密码、等待约 5 分钟且不要反复测试。404 会提示检查 WebDAV 地址、
  目录以及 OpenList 用户的「基础路径」与存储挂载路径是否一致。
- 真实恢复与旧版备份归档格式**保持不变**，不新增恢复必需条目。

### 3. 圆屏 / 方屏手表上传

同一 APK 内置独立 `WatchUploadActivity`；Wear OS 上通过 `WatchUploadLauncher` alias 从桌面启动，
手机上不会出现第二个桌面图标。由于 Android 清单的 `android:enabled` 不会按 `values-watch` 资源
限定符选择，入口切换改为运行时完成：首次从旧图标进入时 `MainActivity` 立即跳到手表上传页，随后
启用 alias 并禁用手机端 launcher 组件（旧的 `Launcher0..6/W` 也一并禁用）；之后桌面只剩
「Watch Backup / 手表备份」。手表上传页使用独立 taskAffinity，禁用旧入口时不会连带关闭当前任务。

| 圆屏 · 首页（192dp） | 圆屏 · 上传中 | 方屏 · 首页 | 方屏 · 表内配置 |
| --- | --- | --- | --- |
| ![圆屏首页](screenshots/watch-round-home.png) | ![圆屏上传](screenshots/watch-round-uploading.png) | ![方屏首页](screenshots/watch-square-home.png) | ![方屏配置](screenshots/watch-square-config.png) |

- 真机形态模拟（Wear OS 5.1，圆屏 384×384@320dpi=192dp、方屏 360×360）：

| 圆屏桌面上传页 | 圆屏已连接（实际配置本地 WebDAV） | 实际备份上传成功 | 方屏桌面入口 |
| --- | --- | --- | --- |
| ![圆屏实际入口](screenshots/wear-round-launcher.png) | ![圆屏已连接](screenshots/wear-round-connected.png) | ![圆屏上传成功](screenshots/wear-round-uploaded.png) | ![方屏实际入口](screenshots/wear-square-launcher.png) |

#### 手表端完整手机功能（3.27.3）

- 手表上不再只有上传页：应用列表/桌面提供两个入口——**Legado Next**（完整手机主界面：书架 / 发现 /
  RSS / 我的 / 设置 / 阅读 / 备份中心）与 **Watch Backup**（原来的小屏上传页）。`MainActivity` 在表端
  不再跳转到上传页；升级自 3.27.2 时，打开应用后会自动恢复完整入口并保留 Watch Backup 图标。
- 完整手机界面在表端按 **240dpi** 渲染（466×466 物理屏 → 约 311dp 逻辑宽度），`WatchUploadActivity`
  仍按系统密度排版；手机端不变。主界面底栏在表端换成居中的五项纯图标短栏（选中态 + 无障碍名称），
  192dp / 233dp 圆屏都可达；顶栏标题/返回/操作按钮留出圆屏安全边距。
- 表端首次启动跳过手机端 Welcome/Onboarding，直接进入书架；「我的」页顶部新增
  **备份与恢复**、**设置** 两个快捷入口，点「备份与恢复」→「备份中心」可查看云端版本并恢复。
- **按手机截图恢复云端备份时注意**：完整版的「备份目录」是独立字段（默认 `/legado`），旧
  Watch Backup 上传入口则是把子文件夹拼在 URL 中。若手机配置是「根地址 + 一个子文件夹 +
  设备名 `1`」，请在完整版 `备份与恢复 → 备份中心 → Set up WebDAV` 里把服务器地址填为根地址、
  备份目录填手机截图里那个子文件夹名（与手机一致），保存后刷新云端版本再恢复。
- 修复更新说明弹窗在 Markdown 渲染完成前被关闭导致的崩溃（`requireContext()` 在 detached
  fragment 上抛出）；静态截图见 `wear-full-main.png`、`wear-full-me.png`、
  `wear-full-backup-config.png`、`wear-full-backup-center.png`。

#### 手表专属性能、温控与阅读圆屏修复（3.27.4）

- **表端轻量渲染**：关闭 Haze / 液态玻璃 / 原生模糊 / 顶栏透明采样与主界面悬浮底栏的
  backdrop 录制；阅读菜单的模糊采样与 backdrop 层在表端停用；仿真 / 卷页 / 视差翻页在表端
  降级为轻量覆盖翻页，保留滑动、淡入、滚动与无动画等原本轻量的模式。
- **表端后台减负**：完整手表 App 不再在启动时自动检查 GitHub 更新、自动做 WebDAV 备份同步、
  自动刷新书架、自动启动 Web 服务或预热整屏封面；阅读暂停/退出与 Activity 销毁时的自动备份
  也在表端停用（手机端行为不变）。表端备份与更新仍可通过界面手动触发。
- **备份/恢复更顺滑**：WebDAV 下载缓冲从 8KB 提升到 64KB；备份与恢复的 UI 进度更新按阶段、
  重试次数与约 1% 步进合并，避免 6MB 备份上的数百次主线程状态更新导致掉帧/发热；阶段变化、
  首字节、重试与完成态仍即时上屏，真实字节进度语义不变。
- **阅读界面圆屏修复**：正文左右/上下增加圆屏安全边距；页脚收为居中紧凑页码（如 `133/154`），
  不再把书名+页码放在圆弧外；页眉在表端隐藏；新增表端专用 232dp 紧凑阅读菜单（目录 / 书签 /
  主题 / 上一章 / 下一章 / 设置），设置子页支持字号、行距加减与深浅色切换，全部控件位于圆屏
  内可点；手机版阅读菜单与布局保持不变。
- **恢复时保护表端连接配置**：表端恢复手机备份时保留本机 WebDAV 地址、目录、账号、密码与设备名，
  避免把其他设备的加密凭据/连接配置带到表端导致恢复完成后 401；手机端恢复逻辑不变。

#### Watch Backup 隐藏入口与圆屏文字二次修复（3.27.5）

- **Watch Backup → 完整主页的隐藏开关**：在 Watch Backup 首页连续快速点击 **「配置」5 次**
  （约 2.5 秒内）即可直接进入完整 Legado 主页；未配置时该入口是 **「立即上传」**，同样连续点 5 次
  可进入主页。单击仍在 350ms 防抖后打开原 WebDAV 配置。解决 Watch Backup 是独立任务、没有底栏/
  主页入口，右滑只会退回表盘的问题。
- **圆屏文字真正避开圆弧**：3.27.4 的固定安全边距在恢复手机阅读样式后仍可能失效（手机样式的
  `paddingTop` 可能为 0）。3.27.5 改为按「安全总边距」倒推：左右至少 56dp、顶部 40dp、底部 30dp，
  并自动扣除阅读样式自身 padding；466px 圆屏上得到约 298px 宽的正文列，顶部圆弦处也完整可读。
- Watch Backup 连击入口由 `WatchConfigHiddenHomeGate` + `WatchUploadIntent.TapConfig` +
  `WatchUploadEffect.OpenFullApp` 实现；阅读安全区由 `WatchReaderLayout.safePadding` 接收
  `sheetConfig.padding*` 计算。两者均有纯 JVM 单测。

- 首次进入的圆屏 / 方屏选择与「下一步」实际模拟器截图（Wear OS 5.1）：

| 圆屏 · 首次选择 | 圆屏 · 点「下一步」后的手表首页 | 方屏 · 首次选择 |
| --- | --- | --- |
| ![圆屏首次选择](screenshots/wear-round-shape-setup.png) | ![圆屏下一步后首页](screenshots/wear-round-unconfigured-home.png) | ![方屏首次选择](screenshots/wear-square-shape-setup.png) |

- 3.27.3 真正可跳过 WebDAV：未配置首页显示 `WebDAV 未配置 / 可以先跳过`，主按钮是 `立即上传`
  （点击时才打开配置表单），`稍后` 直接退出到表盘；WebDAV 配置页顶部也有 `跳过 WebDAV`，点击回到
  这个不要求填写配置的首页。不会在 `Next` 或 `跳过` 后再次弹出配置表单：

  | 圆屏 · WebDAV 配置页的跳过按钮 | 圆屏 · 未配置首页（点「稍后」退出到表盘） |
  | --- | --- |
  | ![圆屏跳过 WebDAV](screenshots/wear-round-skip-config.png) | ![跳过后首页](screenshots/wear-round-skip-home.png) |

- 圆屏：按 `Configuration.isScreenRound` 识别，内容列限制在直径约 82% 的安全圆内并居中，可纵向滚动；
  192dp 级短屏自动隐藏可选「云端版本数」行，主按钮 48–56dp，圆角不被裁切。
- 方屏：8/12dp 紧凑边距、整宽控件、纵向滚动；显示云端版本数。
- **首次进入先选屏幕形状**：192dp 圆屏首屏只显示「选择手表屏幕」+「圆屏 / 方屏」+「下一步」，
  无需滚动即可点击；「下一步」后直接进入手表首页，不再强制打开 WebDAV 配置；选择会被记住。
  配置页顶部可以随时修改屏幕形状；首次选择页始终使用圆屏安全区，即使个别设备把圆屏误报为方屏也能正常点按。
- **WebDAV 可跳过**：未配置 WebDAV 时首页不再整页显示配置引导，而是「WebDAV 未配置 / 可以先跳过」+
  `立即上传` + `稍后`；不点 `立即上传` 就不会进入配置表单，点 `稍后` 直接退出到表盘。下次启动仍进入
  这个首页（不再重复形状选择）；需要备份时再点 `立即上传` 或配置页的「跳过 WebDAV」入口回来设置。
- 手表判定在 `FEATURE_WATCH` / `UI_MODE_TYPE_WATCH` 之外增加小屏与圆屏兜底，避免未声明 watch
  feature 的国产圆屏手表落入手机端 Welcome/Onboarding（其「下一步」在小圆屏上本来就无法操作）。
- 体验：首屏显示连接状态与上次备份时间；主操作为「立即上传」；上传中显示阶段、环形进度、真实字节、
  重试次数与取消；成功/失败有明确结果与「完成 / 重试 / 返回」。
- 未配置 WebDAV 时可以在手表内编辑 URL、账号、密码、设备名并保存测试（192dp 小屏可滚动）；也保留
  手机端备份中心配置路径提示。

### 4. Android 10（API 29）与华为 WebView

- `minSdk = 26`，A10 在原有范围内；本轮在 AOSP Android 10 模拟器（API 29，系统 WebView
  **74.0.3729.185**）上安装、启动并做 WebView 脚本实测。
- 注入 WebView 的桥接脚本全部降为 **ES5 安全语法**（无箭头函数、`const/let`、展开/剩余参数、可选链、
  模板字符串）；`Promise` 缺失时使用最小 thenable，`screen.orientation`/`window.close` 等逐项判空、
  分别 try/catch，桥缺失时返回 rejected Promise 而不是让整页脚本解析失败。
- `WebViewDataCleaner` 覆盖 `app_webview` 与华为 `app_hws_webview`，逐项容错、聚合失败，Cookie 清理
  增加 10 秒超时；`getWebViewUA()` 在 WebView 不可用/UA 获取失败时回退到 A10 Chrome 74 UA。
- 不按品牌切换行为、不关闭硬件加速；Huawei/Honor 识别只作诊断能力。
- 在 AOSP Android 10（API 29）模拟器实际安装并启动，走完 Welcome → 引导 → Me → 设置 → 备份中心；
  真实运行时截图：

  ![Android 10 上的备份中心](screenshots/a10-backup-center.png)

- 详单与真机检查清单：[huawei-webview-android10.md](../dev/huawei-webview-android10.md)。

### 5. 旧版备份兼容（重点）

- **归档格式不变**：仍只有原有 JSON、`config.xml`、主题配置、可选 `bubblePackages/`；没有新增强制清单。
- 旧 `backup.zip`、`backupYYYY-MM-DD.zip`、`backupYYYY-MM-DD-<device>.zip`、`backup-*.zip` 均可列、可恢复；
  旧 `bubblePackages.zip` 分支仍被恢复逻辑识别。
- 真实恢复入口测试：在 Android 10 模拟器上用旧版 «`config.xml` + 明文 JSON 数组 `servers.json`»
  构造 `backup2024-05-01.zip`，实际调用 `Restore.restoreLocked` 并断言 WebDAV 配置与旧服务器回到设置 /
  数据库。详见下方验证记录。
- 新设置 `webDavVersionLimit` 默认 0；旧版阅读备份不包含该键时按 0 处理。

### 6. 作者、关于页与项目归属

- 作者 / 维护者：**yangyang8002**；GitHub：<https://github.com/yangyang8002>；博客：<https://yangyang8002.xin>；
  项目主页：<https://github.com/yangyang8002/legado-next>。
- 应用显示名更新为 **Legado Next**（中文「阅读 Next」，debug 为「Legado Next·D」）。
- 「关于」页作者、站点、GitHub 按钮、贡献者说明、更新源均改为本分支作者/仓库；同时新增
  「上游项目与鸣谢」入口，保留 gedoor/legado、HapeLee/legado-with-MD3 与社区贡献者署名（GPL-3.0）。
- 源码按 GPL-3.0 上传 GitHub；保留 `LICENSE.md` 与上游署名。实际关于页截图（Android 10，core release）：

  ![Legado Next 关于页](screenshots/about-branded.png)

## 从源码构建

要求：JDK 21、Python 3.11+、Android SDK Platform 36 / 37.0 / 37.1 / **37.2**、Build-Tools 36/37。

```powershell
git submodule update --init modules/miuix modules/coui modules/mochi
python scripts/prepare-ui-forks.py
.\gradlew.bat :app:assembleAppCoreDebug --no-configuration-cache
```

> **Windows 构建提示**：KSP/Glide 在 Windows 上对「工程盘符 ≠ Gradle 缓存盘符」会报
> `this and base files have different roots`。把 Gradle 缓存放在工程同一盘符后即可绕过，例如：
>
> ```powershell
> $env:GRADLE_USER_HOME = '<与仓库同盘的 Gradle 缓存目录>'   # 先复制原 .gradle 缓存或让其重建
> ```
>
> 这是 Windows 构建工具链问题，不是本次业务代码问题；Linux/CI 无此限制。

产物位于 `app/build/outputs/apk/appCore|appComic/<debug|release>/`。

Release（R8 + 资源压缩 + 本地签名）构建示例：

```powershell
.\gradlew.bat :app:assembleAppCoreRelease :app:assembleAppComicRelease `
  "-PRELEASE_STORE_FILE=path/to/your.jks" "-PRELEASE_STORE_PASSWORD=..." `
  "-PRELEASE_KEY_ALIAS=..." "-PRELEASE_KEY_PASSWORD=..." `
  "-Pandroid.r8.maxWorkers=2" --max-workers=2 --no-configuration-cache
```

> 本仓库交付的两个 release 包位于 [`dist/`](../../dist/)，使用本地新生成的 keystore 签名（不是上游签名）；
> 校验值见 [`dist/SHA256SUMS.txt`](../../dist/SHA256SUMS.txt) / 3.27.5 清单
> [`dist/SHA256SUMS-3.27.5.txt`](../../dist/SHA256SUMS-3.27.5.txt)。如需更新覆盖安装，请使用同一签名。

## 安装与运行

- **手机 / 平板**：安装 `dist/legado-next-3.27.5-core-universal-release.apk`（基础包，29.17 MB）
  或 `dist/legado-next-3.27.5-comic-universal-release.apk`（含本地漫画推理引擎的漫画增强版，191.82 MB）。
  首次进入备份中心：我的 → 备份与恢复 → 备份中心 → 编辑配置。
- **旧版用户**：使用相同签名构建/重签后可覆盖安装；原有书架、书源、设置与云端旧备份都按原格式
  保留/可恢复。不同签名的 APK 需先卸载旧版（卸载前请在应用内完成本地或 WebDAV 备份）。
- **手表**：同一 APK 支持 Wear OS。通过手表桌面「Watch Backup / 手表备份」进入；手表与手机不共享
  应用数据，因此需在表内「配置」或通过旧备份恢复一次 WebDAV 设置。
- **手机模拟器预览手表布局**：
  ```shell
  adb shell am start -n io.legato.kazusa.debug/io.legado.app.feature.watch.WatchUploadActivity \
    --es watch_preview_shape round --ei watch_preview_size_dp 192
  ```
  `square` 为方屏；release 包把 `.debug` 去掉。

## 验证记录（本轮实际执行）

见 [VERIFICATION.md](VERIFICATION.md)。核心结果包括：

- **3.27.5**：17 个定向测试类、126 tests **0 失败**（WebDAV / 备份中心 / 手表 / 隐藏入口 / 阅读布局 / 进度门 / 恢复配置规整）；
- 历史 3.27.3：158 个定向单测（WebDAV、备份中心、手表、WebView/API 29、关于页品牌、截图）0 失败；
- API 29 模拟器上旧的 `backup2024-05-01.zip` 通过真实 `Restore` 入口恢复；
- 圆屏和方屏 Wear OS 模拟器桌面 / 布局实测；
- `appCoreRelease` 与 `appComicRelease` 3.27.5 均 **BUILD SUCCESSFUL**，`lintVitalRelease` 通过，
  签名验证通过（v2/v3），`versionCode = 32705`、`versionName = 3.27.5`；
- 3.27.3 `appCoreRelease`（R8 universal）在 Wear OS 5.1 **466×466 @320dpi（与华为真机同分辨率/密度）**
  模拟器安装：从旧入口进入一次后 MainActivity 自动恢复；启动完整主界面、五项纯图标导航、
  Search / More menu 均在圆内；「我 → 备份与恢复 → Backup Center」可进入、可滚动并点
  `Set up WebDAV`；无崩溃。截图 `wear-full-main.png` / `wear-full-me.png` /
  `wear-full-backup-config.png` / `wear-full-backup-center.png`。
- **华为 GLL-AL00 真机 3.27.5 已实测**：干净安装 `versionCode 32705`（`adb install` 需临时禁用
  `com.android.packageinstaller`，已恢复启用）；**圆屏阅读**在带恢复手机样式/书籍的 3.27.4 上覆盖
  安装后验证：文字列约 298px 宽、首行从 y≈60 开始，四角均在圆内，居中页脚 `81/103` 完整可见；
  **Watch Backup 隐藏入口**：在「连接失败」页连点 5 次「配置」→ 完整 `MainActivity` 上前台；
  全新未配置页连点 5 次「立即上传」→ `MainActivity` 书架；单击仍打开 `WebDAV 配置`。详见
  `VERIFICATION.md` §4.8。**本轮测试中应用于 20:36:28 被系统 PackageInstaller 卸载一次（非脚本
  执行），20:39 重新干净安装；原恢复书籍与 WebDAV 配置已清空，当前是干净状态（书架为空、未配置、
  圆屏形状已选），需重新配置/恢复。真实云端恢复耗时与 3.27.4 阅读菜单/设置本轮未重测**（3.27.4
  时已验证）；3.27.5 在 Android 10 模拟器未重跑 About，comic release 未做运行时回归；
- core / comic 的 universal release APK 分别 29.17 MB / 191.82 MB，SHA-256 记录在
  `dist/SHA256SUMS-3.27.5.txt`。

## 已知边界与未验证项

- 华为 GLL-AL00 真机已运行完整主界面与云端恢复，但**未在真机上做 WebView 书源/阅读 JS 实测**：
  AOSP Android 10 的 Chromium 74 只能代表旧内核，不等同于华为 WebView；真实华为设备上的 JS
  接口时序和 OEM 行为仍需真机复核。
- 书源 / RSS 源自带的 `preloadJs` / `injectJs` 不会被自动改写；若其自身使用 `?.` 等新语法，旧
  WebView 仍可能报错。
- 未连接真实坚果云 / OneDrive / Nextcloud 账号测试；协议、重试、302 脱敏、错误分类均由本地
  HttpServer 模拟覆盖。
- 上传是页面作用域（离开备份中心/手表上传页会取消上传）；不做后台断点续传。
- Watch 应用与手机应用不自动同步 WebDAV 凭据；需要表内配置或旧备份恢复。
- 3.27.5 延续 3.27.4：表端停用启动自动更新检查 / WebDAV 自动同步 / 书架自动刷新 / 自动备份与 Web 服务自启；
  备份、更新与刷新仍需在界面手动触发。表端恢复手机备份时保留本机 WebDAV 连接配置，不再覆盖表端
  地址/目录/账号/密码。
- **当前真机状态**：干净安装 3.27.5，书架为空、WebDAV 未配置；需在表上重新配置 WebDAV（或在
  完整 App 的备份中心恢复）后再验证真实云端耗时。3.27.5 隐藏入口需 5 次快速连击（2.5 秒内）；
  350ms 单击防抖对极慢速连点偏紧，若实际使用难触发可再放宽。
- 真机 TalkBack、不同字体缩放/系统语言下的手表 IME 行为未人工实测。
- core release APK 已在 **华为 GLL-AL00 真机**完成 3.27.5 安装、隐藏主页入口与圆屏文字修复验证；
  3.27.3 时已完成真实云端备份恢复，3.27.4 已验证过阅读菜单/设置与阅读界面。3.27.4 的 WebDAV
  恢复耗时优化（64KB 缓冲 + 进度合并）仅由单测/协议测试覆盖；**当前干净安装且密码未知，3.27.4/
  3.27.5 真机云端计时仍未重做**；真机 release 上传动作、方屏 3.27.5 release 运行与 comic release
  运行时未另行回归；3.27.5 未在 Android 10 模拟器重跑 About（3.27.2 已验证）。
- **华为 GLL-AL00 真机（Android 10，466×466@320dpi，233dp 圆屏）安装注意**：标准 `adb install`
  会被系统 PackageInstaller 拒绝（`try to install in watch, not allow install unknown apps`）。
  本轮按用户方法临时 `pm disable-user --user 0 com.android.packageinstaller` 后安装成功，随后
  `pm enable --user 0 com.android.packageinstaller` 恢复；3.27.3 时已正常启动并完成云端恢复，
  3.27.4 / 3.27.5 已用同一方式安装/升级并验证界面。
  该方式是否适用于其他华为手表未验证；恢复后的书架与含服务器/账号值的截图不公开。
- 旧 **Watch Backup** 把子文件夹拼在 URL 中，而完整版 Backup Center 的「备份目录」是独立字段
  （默认 `/legado`）。真机上已按此在 `编辑配置` 把服务器地址改为根地址、备份目录改为手机截图里的
  子文件夹后成功看到 2 个云端版本并恢复；如换设备/账号仍显示 0 个版本，请同样检查这两个字段。
- 完整手机界面在表端按 240dpi 缩放；默认 Material 引擎的顶栏安全边距已验证，Miuix / Oxygen /
  Mochi / Coui 主题引擎的顶栏未做额外安全边距适配。
- 第三方 OpenList 测试站点（站点、账号、凭据与路径不在公开文档记录）：429 已确认是连续登录失败锁定
  （约 5 分钟，重试会延长锁定）；锁定期后仍 404 属 OpenList 已知服务端问题
  [#2527](https://github.com/OpenListTeam/OpenList/issues/2527)：非根 `base_path` 用户的 WebDAV
  `/dav/` 在认证通过后返回 404。因此未在该站点完成上传；详情见 `VERIFICATION.md` §4.5。
- 未跑仓库全量 lint（`lintAppCoreDebug`/`lintAppComicDebug`）或全部既有单测；本轮为 17 个测试类
  126 个定向测试（WebDAV / 备份中心 / 手表 / 隐藏入口 / 阅读布局 / 进度门 / 恢复配置规整）+ `lintVitalRelease`。
  Comic 变体未单独跑新功能单测（新增代码在共享 main 源集，core 已覆盖）。
