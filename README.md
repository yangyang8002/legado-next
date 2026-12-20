# Legado Next

> 作者 / 维护者：**yangyang8002** ｜ [GitHub](https://github.com/yangyang8002) ｜
> [博客 yangyang8002.xin](https://yangyang8002.xin) ｜
> 项目主页：[yangyang8002/legado-next](https://github.com/yangyang8002/legado-next)
>
> Legado Next 基于 [gedoor/legado](https://github.com/gedoor/legado) 与
> [HapeLee/legado-with-MD3](https://github.com/HapeLee/legado-with-MD3) 修改，遵循 GPL-3.0；
> 原始版权与上游贡献者鸣谢见 [LICENSE.md](LICENSE.md) 与本页下方「Legado Next 3.27.5」说明。

## 📖 介绍

**Legado with MD3** 是基于开源项目 [阅读 (Legado)](https://github.com/gedoor/legado) 开发的 Material
Design 3 风格重构版本。

本项目在对 UI 进行重绘的基础上，加入了多项分支独有功能，并正在逐步从传统 View 迁移至 Jetpack Compose
框架，目标是提供更加现代、流畅且一致的阅读体验。

## 🚀 Legado Next 3.27.5（本仓库新增版本）

本项目由 **yangyang8002** 维护。`gedoor/legado` 原仓库目前只保留公告、已无可构建源码；本版本从 GitHub 上持续维护的 MD3 备份
[HapeLee/legado-with-MD3](https://github.com/HapeLee/legado-with-MD3) 拉取（基线
`c42f954830ab2c36ca411dc75d88ccf590ab8ce1`），并以
[LegadoTeam/legado](https://github.com/LegadoTeam/legado) 对照旧备份格式，继续制作 **Legado Next 3.27.5**：

- **备份中心（Material 3 Expressive）**：连接状态、真实字节进度的 WebDAV 上传/取消/重试、云端版本列表、
  恢复/删除/版本保留（不限/3/5/10），旧版 `backup*.zip` 标注「旧版兼容」并可恢复。
- **WebDAV 加固**：PUT 真实进度与有限重试、PROPFIND `application/xml`、上传后校验、跨源重定向不泄露
  Basic 凭据、错误分类、断网不再误报成功。
- **手表端全功能与上传**：同一 APK 支持圆屏 / 方屏；手表桌面同时提供 **Legado Next 完整手机功能入口**
  （书架、发现、RSS、我的、设置、阅读、备份中心）和 **Watch Backup 上传入口**。主界面在手表上使用
  紧凑的居中五项图标导航，完整手机界面按 240dpi 适配 233dp 小圆屏，顶部按钮/标题避开圆屏边缘；
  跳过手机端 Welcome 直接进入书架，「我的」顶部提供「备份与恢复 / 设置」快捷入口；独立上传页保留
  真实进度、取消/重试、表内配置，首次选完圆屏/方屏直接进入首页，WebDAV 可稍后配置（「稍后」退出，
  不再强制填写表单）；运行时切换 launcher，手机不出现第二个图标。
- **手表专属优化与阅读圆屏修复（3.27.4）**：表端关闭模糊/液态玻璃/backdrop 采样并降级复杂翻页，
  停用启动自动更新检查、WebDAV 自动同步、书架自动刷新、自动备份与整屏封面预热；WebDAV 下载改用
  64KB 缓冲，备份/恢复进度按阶段、重试与约 1% 合并更新。阅读页正文增加圆屏安全边距、页脚改为
  居中页码、页眉隐藏，并新增 232dp 紧凑阅读菜单（目录/书签/主题/上下一章/设置，支持字号、行距与
  深浅色切换）。表端恢复手机备份时保留本机 WebDAV 连接配置，避免覆盖凭据导致 401。
- **Watch Backup 隐藏主页入口 & 圆屏阅读修复（3.27.5）**：在 Watch Backup 首页连续快速点击
  「配置」5 次（未配置时为「立即上传」）直接进入完整 Legado 主页；阅读正文按「安全总边距」倒推
  表端 padding 并扣除手机样式 padding，恢复自手机的零边距样式也不会再被圆屏裁切。
- **Android 10 / 鸿蒙 4 与华为 WebView**：在 Android 10（API 29，Chromium 74 WebView）实测；WebView
  注入脚本全部 ES5 安全化，补齐 `Promise`/`screen.orientation`/`window.close`/主题事件降级、华为
  `app_hws_webview` 清理与 UA 安全回退。
- **旧版备份兼容**：不改变备份 zip 结构；在 Android 10 模拟器上用旧版 `config.xml` + 明文
  `servers.json` 的 `backup2024-05-01.zip` 实际调用恢复入口并通过。

效果截图、安装说明、验证记录与已知边界见 **[Legado Next 说明](docs/next/README.md)**。

---

## ✨ 分支特性

相比于官方版本，本项目具有以下独有特性：

* **全新主题：** 全新 Material Design 3 设计界面，支持 **预测性返回手势** 与 **共享元素动画**。
* **阅读界面：** 更加个性化的阅读界面与菜单配置。
* **阅读记录：** 提供详尽的阅读记录，支持 **时间轴** 与 **章节维度** 统计。
* **体验增强：** 更健全的 **漫画阅读** 、 **有声书** 与 **发现** 等界面体验。
* **书架布局：** 更多的书架布局选择，针对 **平板端** 进行了专门的界面优化。
* **实用功能：** 新增书籍备注、智能伴生分组（自动归类已读/未读），支持**手柄**上下**翻页**。

---

## 🛠️ 核心功能

1. **多格式支持：** 支持本地 TXT、EPUB 阅读，智能扫描本地文件。
2. **高度自定义：** 切换字体、背景、行距、段距、加粗、简繁转换等。
3. **净化替换：** 强力去除广告，替换正文内容。
4. **翻页模式：** 覆盖、仿真、滑动、滚动等多种模式随心切换。
5. **完全开源：** 无广告，持续迭代优化。

---

## 从源码构建

首次检出后运行 `git submodule update --init modules/miuix modules/coui modules/mochi`。使用 JDK 21、Python 3.11+，在 `local.properties` 配置 `sdk.dir` 或设置 `ANDROID_HOME`，安装 Android 36、37.0、37.1 平台后执行：

```shell
python scripts/prepare-ui-forks.py
```

这会将固定提交的 COUI、Mochi 构建到本项目 `build/ui-forks/maven`，随后可照常运行 Gradle；Miuix 继续通过 `includeBuild` 编译。GitHub 的验证、Release 和手动 APK 工作流自动执行相同步骤，不需要 Maven 发布凭据。具体更新流程见 [UI fork 构建说明](docs/dev/ui-fork-builds.md)。

## 💬 交流

* **Telegram 群组：** [Legado with MD3](https://t.me/materado)
* **版本发布：**
  最新版本会自动发布至群组，也可在 [GitHub Releases](https://github.com/HapeLee/legado-with-MD3/releases)
  下载。

---

## ❤️ 致谢

感谢以下优秀开源项目提供的灵感与技术支持：

* [gedoor/legado](https://github.com/gedoor/legado) (这个项目最吊的老爹)
* [Luoyacheng/legado](https://github.com/Luoyacheng/legado) (提供了更多的扩展功能)
* [rimvoid/legado](https://github.com/rimvoid/legado) (提供了更多的扩展功能)
* [ItosEO/COUI-Kit](https://github.com/ItosEO/COUI-Kit) (使用 Compose 复刻和优化 ColorOS 17 UI 风格的UI库)
* [compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) (使用 Compose 复刻和优化 HyperOS 4 UI 风格的UI库)
* [feice11/mochi-compose](https://github.com/feice11/mochi-compose) (软、弹、跟手的 Jetpack Compose 组件库)
* [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (适用于 Compose Multiplatform 的可自定义 Liquid Glass 特效库)
* [komikku-app/komikku](https://github.com/komikku-app/komikku) (提供了界面灵感与漫画相关实现参考)
* [FoedusProgramme/Gramophone](https://github.com/FoedusProgramme/Gramophone) (提供了界面灵感)
* [jordond/MaterialKolor](https://github.com/jordond/MaterialKolor) (基于 Jetpack Compose
  优秀的取色实现)
* [Calvin-LL/Reorderable](https://github.com/Calvin-LL/Reorderable) (基于 Jetpack Compose
  优秀的拖动排序实现)
* 以及更多开源项目...

## ⚠️ 用户协议与免责声明

> **【特别提示】**
> 在下载、安装或使用本软件前，请您务必仔细阅读并充分理解本协议及免责声明的全部内容。您一旦下载、安装或使用本软件，即视为已阅读、理解并同意接受本声明的全部内容。
> 联系方式：kudomagaz@gmail.com

### 一、软件性质说明

1. 本软件是一款用户可配置的本地化网页内容浏览工具，提供网页访问、内容解析、文本提取、阅读排版与数据管理等技术功能。
2. 本软件默认状态下不预置、不内置、不提供任何第三方网站内容、数据资源或解析规则。
3. 本软件开发者不提供任何内容运营、内容存储、内容发布或内容传播服务。
4. 用户可基于自身需求，自行配置或导入第三方规则，以实现对公开网页内容的个性化浏览与处理。

### 二、用户行为与规则说明

1. 用户可自行创建、编辑、导入或使用第三方分享的解析规则（以下简称"规则"）。
2. 相关规则仅用于定义网页内容的获取、提取与显示方式，其来源、合法性、准确性与适用性均由用户自行判断并承担责任。
3. 用户使用规则访问第三方网站时，相关网络请求由用户设备直接向目标网站发起并接收数据。本软件仅提供本地解析与展示能力，不对第三方网站内容进行修改、编辑或再分发。
4. 用户应遵守所在地法律法规、网络安全要求以及相关网站的服务协议与版权规范，不得利用本软件从事侵犯知识产权、非法传播、未授权数据获取、破坏网络服务或其他违法违规行为。

### 三、第三方内容与社区说明

1. 任何由第三方建立或维护的规则分享平台、论坛、交流群组、网站或其他社区，均属于独立运营的第三方平台，与本软件开发者无隶属关系。
2. 开发者不参与第三方规则、内容或社区的制作、发布、运营、维护与传播行为，亦不对相关内容承担主动审查义务。
3. 用户因使用第三方规则或访问第三方网站而产生的风险，包括但不限于版权纠纷、数据安全风险、网络访问风险或其他法律风险，应由相关行为主体依法承担相应责任。

### 四、隐私与数据说明

1. 本软件主要功能运行于用户本地设备，不设立用于提供网页内容服务的自有内容服务器。
2. 本软件不会主动收集、上传或存储用户的阅读内容、规则列表、浏览记录或其他个人隐私数据。
3. 为提升软件稳定性与兼容性，本软件可能集成第三方统计或崩溃分析服务（如 Firebase Crashlytics
   等），用于收集匿名化的崩溃日志、性能信息及基础设备信息。
4. 部分网络、存储或同步权限，仅用于实现用户主动启用的本地备份、WebDAV 同步或跨设备数据同步等功能。

### 五、知识产权保护

1. 开发者尊重并保护知识产权权利人的合法权益，并反对任何侵犯著作权、商标权或其他合法权益的行为。
2. 用户应确保其使用本软件获取、处理或访问相关内容的行为符合适用法律法规及权利要求。
3. 若权利人认为某些第三方规则存在涉嫌侵权情形，可依法向相关内容实际托管方主张权利。
4. 权利人亦可向开发者提交包含身份证明、权属证明、具体规则信息及相关说明的有效通知。开发者将在合理技术能力范围内，对涉嫌违规规则采取必要处理措施。
