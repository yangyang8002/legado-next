# Legado Next 更新日志

维护者：**yangyang8002**（[GitHub](https://github.com/yangyang8002) · [yangyang8002.xin](https://yangyang8002.xin)）

Legado Next 是基于 [gedoor/legado](https://github.com/gedoor/legado) 与
[HapeLee/legado-with-MD3](https://github.com/HapeLee/legado-with-MD3) 修改的 Material 3 现代化分支，
遵循 GPL-3.0 开源协议，感谢所有上游贡献者。项目主页：
<https://github.com/yangyang8002/legado-next>

## 3.27.5

* Watch Backup 隐藏入口：连续快速点击「配置」5 次（2.5 秒内；未配置时为「立即上传」）直接进入
  完整 Legado 主页，解决 Watch Backup 没有底栏/主页、右滑只会退回表盘的问题；单击仍在短暂
  防抖后打开 WebDAV 配置。
* 阅读文字真正避开圆屏：按「安全总边距」倒推表端 contentPadding，自动扣除手机样式自带 padding。
  即使恢复自手机的样式 padding 为 0 或很小，文字列也保证落在 466px 圆内（约 298px 宽），
  不再出现顶部/两侧被圆弧裁切。

## 3.27.4

* 手表专属性能与温控优化：表端关闭 Haze/液态玻璃/原生模糊、关闭桌面背景采样与复杂翻页动画；
  停止启动时自动检查更新、WebDAV 自动同步、书架自动刷新与自动备份，避免小屏设备后台卡顿/发热；
  表端保留手动备份与手动更新入口。
* 备份/恢复提速与省电：WebDAV 下载改用 64KB 大缓冲；备份与恢复进度按阶段、重试、约 1% 合并更新，
  避免每 8KB 重组整页；测试进度回调仍覆盖真实字节进度。
* 阅读界面圆屏修复：正文增加圆屏安全边距；页脚改为居中紧凑页码，页眉在表端隐藏；
  新增表端专用紧凑阅读菜单（目录/书签/深浅色/上下章/设置），字号、行距与深浅色可调，
  修复原手机版菜单顶栏/底栏被圆屏裁切的问题。

## 3.27.3

* 手表端开放完整手机功能：新增 Legado Next 完整主界面入口（保留 Watch Backup 上传入口），
  书架、发现、RSS、我的、设置、阅读、备份中心等手机功能均可在手表打开；跳过手机端 Welcome
  直接进入书架。
* 手表小圆屏适配：主界面改为紧凑居中的五项图标导航；完整手机界面在手表上按 240dpi 渲染以适配
  233dp 圆屏；顶部返回/操作按钮与标题避开圆屏边缘；「我的」顶部新增「备份与恢复 / 设置」快捷入口。
* 修复更新说明弹窗在 Markdown 渲染完成前关闭时的崩溃。

## 3.27.2

* 真正修复「跳过 WebDAV」：首次选完圆屏/方屏后直接进入手表首页，不再自动弹出 WebDAV 配置表单；
  未配置首页显示「WebDAV 未配置 / 可以先跳过」，「立即上传」时才打开配置，「稍后」直接退出到表盘；
  配置页的「跳过 WebDAV」也回到这个不要求填写配置的首页。

## 3.27.1

* 手表 WebDAV 配置页新增 **跳过 WebDAV** 按钮：首次引导选完圆屏/方屏后可以直接跳过，
  进入手表首页稍后再配置；不再被 WebDAV 表单卡住。

## 3.27.0

* 新增 Material 3 Expressive **备份中心**：连接状态、真实字节进度、取消/重试、云端版本列表、
  恢复/删除、版本保留（不限 / 3 / 5 / 10，默认不限）。
* 重构 WebDAV 上传：真实进度、有限重试与错误分类、PROPFIND 标准 XML、上传后校验，
  修复跨源 302 重定向泄露 Basic 凭据。
* 兼容旧版 `backup*.zip`（`config.xml`、明文 `servers.json` 等），旧版备份可在新备份中心直接恢复。
* 新增 Wear OS **圆屏 / 方屏手表上传**：首次进入选择圆屏或方屏（「下一步」），表内配置 WebDAV、
  查看连接与上次备份、显示真实上传进度、取消/重试；配置页可随时修改屏幕形状。
* 适配 Android 10（API 29）与旧版 Chromium / 华为 WebView：注入脚本 ES5 安全化、
  Promise / screen.orientation / window.close 降级、华为 `app_hws_webview` 清理与 UA 回退。
* 应用显示名更新为 **Legado Next / 阅读 Next**；关于页作者、联系链接、项目主页与更新源改为
  yangyang8002 维护的仓库；关于页保留上游项目与贡献者鸣谢。

## 上游历史

上游 Legado 与 legado-with-MD3 的历史更新日志请分别查看：

* <https://github.com/gedoor/legado>
* <https://github.com/HapeLee/legado-with-MD3>
