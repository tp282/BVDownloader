# BV下载器 · BVDownloader

参考同类视频下载 LSPosed 模块的思路，适配 **哔哩哔哩 Android 客户端**（`tv.danmaku.bili`）的 LSPosed 模块。

**核心原理：拿到当前视频的 BV 号 → 拼出 `http://ckapi.sevenbrothers.cn/bili/api?id=` + BV 号 → 直接用系统浏览器打开这个地址，由浏览器完成 302 跳转和视频下载。**

- 模块包名：`com.zz.bili`
- 模块版本：`1.0.5`
- **下载安装**：[GitHub Releases](https://github.com/tp282/BVDownloader/releases/latest) → 下载 `BVDownloader-v1.0.5.apk`（[直链下载](https://github.com/tp282/BVDownloader/releases/download/v1.0.5/BVDownloader-v1.0.5.apk)；也可打开仓库中的 `dist/BV下载器-v1.0.5.apk`）
- 框架：**LSPosed Modern API 102**（`io.github.libxposed:api:102.0.0`，`compileOnly`）
- 作用域：`tv.danmaku.bili`
- 支持：Android 8.0+（API 26+），已按 B 站 2026 年版本（`VideoDetailsActivity` / `UnitedBizDetailsActivity` + `PlayerMoss`）适配

---

## 功能

| 入口 | 说明 |
|---|---|
| **悬浮下载球** | 进入视频详情页后，右侧出现一个半透明「下载」悬浮球。**点击** → 拼出 `http://ckapi.sevenbrothers.cn/bili/api?id=BV号`，用系统浏览器打开，由浏览器下载；**按住拖动**，松手自动吸附屏幕左/右边缘；**长按** → 手动输入 BV 号 / 链接（自动读取剪贴板里的 BV 或 b23.tv 短链）。 |
| **B 站分享 → BV下载器** | 在 B 站点「分享」，分享面板里选择「BV下载器下载」，自动从分享文案（`【标题】 https://b23.tv/xxx`）解析出 BV 号并交给浏览器，随后自动关闭。 |
| **设置页手动下载** | 打开「BV下载器」App，粘贴 BV 号 / 视频链接 / b23.tv 短链，点「用浏览器下载」，不依赖 B 站页面，可用于验证接口是否可用。 |
| **设置项** | 仅两项：总开关、悬浮下载按钮。 |

模块本身**不下载、不保存任何文件**：下载、保存位置、是否直接保存或在线播放都由系统浏览器决定（通常浏览器会保存到它的默认下载目录，如 `Download/`）。

---

## 工作原理

```
┌────────────────────────── B 站进程 (tv.danmaku.bili) ──────────────────────────┐
│                                                                              │
│  PlayerMoss.playViewUnite(request, …)  ──hook──▶  读取 request.bvid / aid      │
│  VideoDetailsActivity.onResume         ──hook──▶  读取 intent 里的 BV / 挂载悬浮球 │
│  （另有 Activity.onResume 与 Instrumentation 两层兜底 Hook）                     │
│                                                                              │
│  点击「下载」 ──▶ BvTracker.resolve() 得到 BV 号                               │
│          │                                                                   │
│          ▼                                                                   │
│  Intent.ACTION_VIEW( http://ckapi.sevenbrothers.cn/bili/api?id=BV… )          │
│          │                                                                   │
│          ▼                                                                   │
│  系统浏览器：302 → upos-*.bilivideo.com/*.mp4 → 浏览器自己下载 / 播放           │
└──────────────────────────────────────────────────────────────────────────────┘
```

### 为什么 Hook `PlayerMoss`？

B 站新版播放器统一走 `com.bapis.bilibili.app.playerunite.v1.PlayerMoss` 的 `executePlayViewUnite` / `playViewUnite`，请求对象里直接带当前视频的 `bvid`（`getBvid()` / `getVod().getBvid()`）与 `aid`。这比依赖易混淆、易改名的 Activity 类名稳定得多，普通视频、番剧（`UnitedBizDetailsActivity`）乃至竖屏 Story 模式在发播放请求时都会被记录。

页面注入走三重保障：直接 Hook `VideoDetailsActivity` / `UnitedBizDetailsActivity` 自身（或其父类）声明的 `onResume`（应用内方法，最稳）→ 兜底 Hook `Activity.onResume` → 再兜底 Hook `Instrumentation.callActivityOnResume`，任一触发即可注入悬浮球。

### 跳转浏览器后无法下载？v1.0.4 已修复（BV 换算算法）

- v1.0.3 的 aid → BV 离线换算用的是网上流传的**旧算法**（`fZodR9XQ…` 字符表、`XOR 177451812`），只对老视频有效；新视频会算出错误 BV，解析接口返回 `invalid.` / 非视频内容，浏览器自然无法下载。
- v1.0.4 改用 B 站**现行 BV 编码算法**（`FcwAPNKTMu…` 字符表、`XOR 23442827791579`、`(1<<51)|aid`，与 BiliRoaming / bilibili-API-collect 一致），`avToBv` / `avFromBv` 双向同步修正。
- 实测当前热门视频 aid `117829407868003`：新算法 → `BV12PUCzuE8C`，与 B 站接口一致，且 `http://ckapi.sevenbrothers.cn/bili/api?id=BV12PUCzuE8C` 返回 `302` 到 `upos-*.bilivideo.com/*.mp4`。
- 仍优先使用播放请求 / intent 中直接携带的正确 `bvid`，只有拿不到 `bvid` 时才用 `aid` 离线换算。

### 切换视频后仍下到上一个视频？v1.0.3 已修复

- 新页面优先从 intent 提取视频身份：BV、`bvid` extra、`bilibili://video/av123` 深链、`aid`/`avid` extra；只有 `aid` 时用内置离线算法直接换算成 BV，无需联网。
- 进入另一个视频页 / 收到 `onNewIntent` 时**先清空旧视频状态**，再也不会把 A 视频的 BV 当兜底返回给 B 视频；解析不到会弹出长按手动输入框，而不是下错视频。
- 同一 Activity 内切换视频：Hook `PlayerMoss` 的 `playViewUnite` 请求**和响应**（`PlayArc.bvid/aid`），并在点击时扫描当前 Activity / Fragment 的 `bvid`/`aid` 字段或 `getBvid()` 方法兜底。
- 从浏览器返回同一详情页时保留本页最新状态，不再被 Activity 里旧的 intent 覆盖回 A。
- 点击成功后 Toast 会显示本次使用的 BV 号，便于确认。

### 解析接口行为（实测）

- `GET http://ckapi.sevenbrothers.cn/bili/api?id=BV…` → `302` 跳转到 `upos-*.bilivideo.com/...mp4`（示例视频为 1280×720 H.264，约 31 MB）。
- **直链按 UA 判断**：普通浏览器 UA 直接请求即可拿到视频（206/200 `video/mp4`，无需 Referer）；curl 默认 UA 会被拒（403）。因此交给系统浏览器下载是可行的。
- BV 无效时接口返回 `200 text/html: invalid.`；接口只接受 BV 号（`av…` 不支持）。
- 地址严格使用你指定的 **`http://ckapi.sevenbrothers.cn/bili/api?id=`** 前缀。
- 「用视频标题命名」已随自建下载一并移除：文件名由浏览器决定（示例接口直链文件名为数字 ID）。

---

## 目录结构

```
BVDownloader/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/zz/bili/
│       │   ├── ModuleMain.java                 # 模块入口（extends XposedModule）
│       │   ├── core/
│       │   │   ├── Browser.java                # 拼解析地址 + ACTION_VIEW 交给系统浏览器
│       │   │   ├── BvUtils.java                # BV 号/短链提取等
│       │   │   ├── BiliApi.java                # av→BV、b23.tv 短链解析
│       │   │   └── Prefs.java                  # 设置项常量
│       │   ├── hook/
│       │   │   ├── BiliHooks.java              # 详情页/Activity 生命周期 + PlayerMoss Hook
│       │   │   ├── BvTracker.java              # 当前 BV 号追踪/解析
│       │   │   ├── FloatButton.java            # 可拖动悬浮按钮 View
│       │   │   ├── FloatButtonController.java  # 注入、点击开浏览器、长按手动输入
│       │   │   └── SettingsClient.java         # B 站进程读取设置
│       │   └── ui/
│       │       ├── MainActivity.java           # 设置页 + 手动开浏览器
│       │       ├── ShareActivity.java          # 接收分享文本 → 开浏览器
│       │       └── SettingsProvider.java       # 导出设置给 Hook 进程
│       ├── res/                                # 布局 / 深色卡片主题 / 图标
│       └── resources/META-INF/xposed/
│           ├── java_init.list                  # com.zz.bili.ModuleMain
│           ├── module.prop                     # minApiVersion=102 targetApiVersion=102
│           └── scope.list                      # tv.danmaku.bili
├── keystore/bvdownloader.jks                    # 构建用签名（密码 bvdownloader）
├── dist/BV下载器-v1.0.5.apk                      # 已签名成品
├── build.gradle.kts / settings.gradle.kts / gradle.properties / gradlew
└── README.md
```

---

## 安装 & 使用

1. 手机已 Root 并安装 **LSPosed**（需支持 Modern API 102；能跑现代 LSPosed 模块的环境即可）。
2. 从 Releases 下载并安装 `BVDownloader-v1.0.5.apk`（或直接使用仓库 `dist/` 里的 APK）。
3. 打开 LSPosed 管理器 → 模块 → 启用「BV下载器」→ 作用域勾选 **哔哩哔哩**（`tv.danmaku.bili`）。
4. 强行停止 B 站（或重启手机）后重新打开。
5. 进入任意视频详情页 → 右侧出现「下载」悬浮球 → 点击 → 系统浏览器打开 `http://ckapi.sevenbrothers.cn/bili/api?id=BV...` 并下载。
6. 首次可先在「BV下载器」设置页粘贴一个 BV 号，点「用浏览器下载」验证接口连通性。

> 修改开关后需**重新进入视频页**生效（Hook 在 `onResume` 时读取设置）。
> 排错：LSPosed 日志搜索 tag `BVDownloader`，可看到 `hooked …onResume` / `hooked …PlayerMoss…` 等初始化日志。
> 若浏览器只是在线播放而不下载：可在浏览器/下载器里对该页面选「下载」，或换用会直接接管 mp4 链接的浏览器。

---

## 构建

**Android Studio**：直接打开 `BVDownloader` 目录，Sync 后构建即可（Release 已配置签名 `keystore/bvdownloader.jks`，别名/密码均为 `bvdownloader`）。

**命令行**（Gradle 8.7 + JDK 17 + Android SDK 34）：

```bash
ANDROID_HOME=/path/to/sdk ./gradlew :app:assembleRelease
# 输出：app/build/outputs/apk/release/app-release.apk
```

依赖仅一项：`compileOnly("io.github.libxposed:api:102.0.0")`（运行时不打包，由框架提供；无 AndroidX 依赖）。

---

## 已知限制 & 说明

- 解析接口为**第三方服务**（`ckapi.sevenbrothers.cn`），可能限流、失效或变更；清晰度以接口返回为准（当前约 720P，不能选 1080P+/4K）。
- `PlayerMoss`/Activity 类名来自 B 站 2026 年版本（与 BiliSponsorSkip 等模块一致）；若 B 站大版本重命名混淆类，`BvTracker` 会退回 intent / 字段扫描，可能需要在 `BiliHooks.PLAYER_MOSS_CLASSES` 里补充新类名。
- 竖屏 Story 模式没有视频详情页，不会出现悬浮球；可用「分享 → BV下载器下载」或设置页粘贴 BV。
- 番剧、付费课程等需要登录/大会员的视频，接口未必能解析。
- 模块只做「取 BV → 打开浏览器下载」这一条链路，没有实现纯净播放/内容过滤。
- 仅供个人学习、离线备份使用；请尊重创作者版权与平台规则，不要用于二次分发。

---

## 签名信息

- Keystore：`keystore/bvdownloader.jks`（PKCS12，alias `bvdownloader`，store/key 密码 `bvdownloader`）
- 证书 SHA-256：`ae8d2e7e7ece4e60e428fb56f367e2cef150c9155f6ef8d21ebf9fd57d3bb017`
- APK 使用 v2 签名方案（Android 8+ 均支持）
