# SAGE 按键机

> **v1.x 线恢复开发中（2026-12-21）**：开发主线回到 `master`，当前 **v1.4.1**（支持 Android 7.0+）。
> 原 `v2.0` 分支线（仅 Android 9+ 的改造）已放弃并删除，最后一版快照存于 tag `v2.0-archive`。

把一部 Android 手机变成一台**按键机**：屏幕、数字键盘、软键与实体按键全部重画，方向键 + 软键 + T9 九宫格输入，
并接入系统能力（默认桌面、最近任务、通知栏、语音播报、真实文件管理）。

面向「老人机 / 备用机 / 极简主义」场景。所有状态与数据优先取自本机真实能力，**不采集、不上传任何个人数据**。

- 应用名称：SAGE 按键机
- 包名 / applicationId：`com.sage.keyphone`
- 当前版本：**v1.4.1**（versionCode 141）
- 最低版本：Android 7.0（API 24），目标版本：Android 14（API 34）

## 下载

| 渠道 | 地址 | 说明 |
| --- | --- | --- |
| **国内网盘（推荐）** | <https://wwaxv.lanzouc.com/b01jtmoqpi>　提取码 `1cfu` | 免登录、国内直连，不必访问 GitHub |
| GitHub Releases | [v1.4.0](https://github.com/SAGE557-TECH/sage-keyphone/releases/tag/v1.4.0) | 能直连 GitHub 时使用 |

- 网盘里有两个包：装 **`SAGE-keyphone-v1.4.1-release.apk`**（约 5 MB）即可，
  `-debug.apk` 只是留给调试用，两者签名不同、不能互相覆盖安装。
- 两个渠道的 APK 内容完全一致，都可以用本页「签名说明」里的 SHA-256 与证书指纹核验。
- 网盘链接若失效，以 GitHub Releases 为准 —— 仓库本身不存放 APK（`dist/` 在 `.gitignore` 中）。

| 待机 | 主菜单 · 大图标 | 主菜单 · 列表 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/01-standby.png" width="230"> | <img src="docs/screenshots/02-menu-grid.png" width="230"> | <img src="docs/screenshots/03-menu-list.png" width="230"> |
| **文件管理 · 选项菜单** | **计算器** | **设置** |
| <img src="docs/screenshots/04-file-manager.png" width="230"> | <img src="docs/screenshots/05-calculator.png" width="230"> | <img src="docs/screenshots/06-settings.png" width="230"> |

---

## 一、按键语义

这是本项目最容易被改错的地方：**每个键在不同界面的含义必须固定**，否则老人会陷入「按了没反应」或「按了跳走」。

| 位置 | 红色挂断键 | 右软键 |
| --- | --- | --- |
| 主页 | **锁屏**（需无障碍，API 28+）／长按退出应用 | 通讯录 |
| 输入界面（联系人、写短信、记事本、搜索框、拨号盘） | 退出输入并返回上一级，**内容保留** | **退格**（长按清空） |
| 工具子页面（计算器、记事本、秒表、世界时钟、单位换算、闹钟、日历） | 退回工具菜单 | 返回上一级 |
| 其它界面 | 直接回主页 | 返回上一级 |

- 主页 **左软键「桌面」** → 进入桌面九格；桌面 **左软键「操作」** → 视频/语音通话、打开（操作页左软键删除、右软键回待机、红键退回桌面）
- 主页 **下方向键** → 下拉系统通知栏（需无障碍服务）
- 主页 **右方向键** → 打开「我的应用」；**绿键** → 有号码即拨，无号码进拨号盘
- 屏幕上的软键标签与物理键行为严格一致：标签写什么，按下就是什么

## 二、核心功能

- **主菜单**：十二项（信息、通讯录、通话记录、工具、游戏、多媒体、设置、文件管理、我的应用、搜索、看电视、更多应用）。
  支持「大图标（一屏一项）/ 列表」两种视图，左软键切换并记住选择。
- **通话与通讯录**：T9 拨号、输入号码实时反查姓名；Room 本地联系人与系统联系人合并，可增删改；
  支持拼音首字母与姓名原文搜索；删除需二次确认。
  （v1.4.1 修复：此前重新进入通讯录会只显示系统联系人、把本地添加的盖掉；现在保存后一直保留并定位到新联系人。）
- **信息**：会话列表 + 详情，写短信预填收件人并经 `ACTION_SENDTO`（`smsto:`）交给系统短信应用。
- **相机 / 图库**：CameraX 真实预览、拍照录像；图库按文件夹浏览，长标题跑马灯，点图交给系统图库看大图。
- **音乐 / 视频 / 录音**：后台播放、进度调节；音乐列表支持 T9 数字实时搜索。
- **文件管理**：真实文件系统浏览，删除 / 新建文件夹 / 复制 / **剪切** / 粘贴，打开文件走 `FileProvider` + `ACTION_VIEW`。
- **语音播报**：整点报时、主菜单、拨号数字、联系人、短信正文五处触发，默认关闭。
- **数据备份**（v1.3.8）：设置 → 数据备份，导出 / 导入一个 JSON 文件（联系人、笔记、
  通话记录、常用联系人、桌面、常用应用、设置项）；不含图片 / 录音。
- **搜索 · SAGE 搜索 Lite**（v1.4.0）：内置七个搜索引擎（百度 / Bing / 搜狗 / 360 / 神马 / Google / DuckDuckGo），
  记住上次选择；关键词可用数字键 T9 或系统键盘输入，按 OK / 点「搜索」直接交给系统浏览器在对应引擎里搜，不中转。
  （v1.4.1 修：T9 拼字时左右改候选、上下翻页；未拼字时上下换行、左右换引擎；关键词框不再与占位文字重叠。）
- **桌面 · 快速通话**（v1.4.1）：微信联系人先用微信「添加到桌面」放到桌面格；桌面左软键「操作」→「视频通话 / 语音通话」，
  进入聊天后由无障碍服务自动点「+ → 视频通话 → 语音/视频通话」。首次使用（或屏幕/字体/微信版本变化后）按悬浮提示轻点 4 个位置校准一次，
  所有联系人通用；只收微信窗口状态、只模拟点击，不读取聊天内容。
- **看电视**（v1.4.1）：60 个央视频道 / 卫视 / 成都本地台，选台后进入横屏全屏直播页（WebView 加载频道网页），
  自动尝试点视频的全屏按钮；左上角常驻「退出」，红键或系统返回也可退出。新增 `INTERNET` 权限（仅此处与「更多应用」联网）。
- **显示区触摸**（v1.4.0）：显示区里的列表行点一下即打开、九格与方格点一下即选中并确认、
  底部软键文字（选项 / OK / 返回）点一下等于按对应实体键；开关行右侧是 MIUIx 开关，可直接点。
  触摸与实体键共用同一套 ViewModel 入口，不会出现两套行为。
- **工具箱**：计算器、日历、记事本、秒表、世界时钟、单位换算、闹钟。
- **游戏**：贪吃蛇、俄罗斯方块。
- **关于应用**：隐私政策与开源许可独立成页，另有关于项目（GitHub）、分享应用、崩溃日志、更新日志。
- **崩溃日志**：未捕获异常写入应用私有目录（最多 5 份），可在关于页一键分享给维护者。
- **系统整合**：可作为默认桌面；无障碍服务提供全局动作（最近任务 / 通知栏 / 锁屏）与桌面微信快速通话（只订阅微信窗口状态），
  不读取或上传聊天内容。

## 三、架构

单 Activity + MVVM/MVI 单向数据流：

- **View 层（Compose）**：`ui/` 下全部为无状态 `@Composable`，只渲染 `UiState`、把操作回调给 ViewModel。
- **状态层（MVI）**：`logic/ScreenState.kt` 定义不可变 `UiState`、`Screen` 状态机与枚举，所有界面切换由一份状态驱动。
- **ViewModel**：`logic/PhoneViewModel.kt` 是唯一状态持有者，意图 → `StateFlow<UiState>` → 重组；
  `SharedFlow` 处理一次性事件（跳系统面板、提示条）。
- **数据层**：`data/` 下 Room（`SageDatabase` + `LocalContact` 实体/DAO/Repository），Flow 推送给界面。
- **服务层**：`MusicService`（前台播放 + MediaSession）、`RetroNotificationService`（通知监听）、
  `SageAccessibilityService`（三个全局动作 + 微信快速通话 3 步）、`TvPlayerActivity`（横屏 WebView 直播页）。

```
app/src/main/java/com/sage/keyphone/
├── MainActivity.kt              单 Activity 入口、权限请求、沉浸式设置
├── logic/                       ViewModel、UiState 状态机、业务逻辑
│   ├── ScreenState.kt           Screen 枚举 + UiState + 各类常量
│   ├── PhoneViewModel.kt        唯一状态持有者（约 4400 行，按键分发与业务都在这里）
│   └── Changelog.kt             更新日志数据（结构化，不在小屏解析 markdown）
├── data/                        Room 数据库与仓库
├── service/                     音乐服务、通知监听、无障碍服务
├── ui/                          Compose 界面
│   ├── DisplayPanel.kt          上方屏幕区（54%）与各界面内容分派
│   ├── KeypadPanel.kt           下方键盘区（46%）：软键、方向键、数字键
│   ├── tv/                      看电视选台 + 横屏 WebView 播放页
│   ├── file/                    文件管理
│   ├── media/                   相机、图库、音乐、视频
│   ├── games/                   贪吃蛇、俄罗斯方块
│   ├── settings/                设置各分类
│   └── theme/                   配色与字号缩放
└── util/                        系统能力封装（电量/网络/蓝牙/音量/权限/TTS）
```

技术栈：Kotlin 2.0 + Jetpack Compose + Material 3 + **MIUIx**（HyperOS 风格 Compose 组件）+ Coroutines/Flow + ViewModel + KSP，
Gradle Version Catalog 统一管理依赖。

## 四、第三方依赖

| 依赖 | 用途 |
| --- | --- |
| AndroidX Core / Activity Compose / Lifecycle | 基础组件、ViewModel、生命周期 |
| Jetpack Compose + Material 3 | 声明式 UI |
| **Room**（`room-runtime` + `room-ktx` + `room-compiler`，KSP） | 本地联系人持久化 |
| **CameraX**（`camera-camera2` / `camera-lifecycle` / `camera-view` / `camera-video`） | 相机预览、拍照、录像 |
| **Coil**（`coil-compose`） | 主页壁纸加载 |
| pinyin4j | 汉字转拼音，支撑 T9 输入与搜索 |
| material-icons-core | 主菜单大图标视图的内建矢量图标（不引入图片资源） |
| **MIUIx**（`top.yukonga.miuix.kmp:miuix:0.2.9`） | HyperOS 风格 Compose 组件：显示区文字、开关、输入框、按钮、卡片（v1.4.0 引入，选与 Compose 1.7 对齐的 0.2.x 线；minSdk 26 声明已用 `overrideLibrary` 放行） |

## 五、构建

环境：JDK 17、Android SDK（compileSdk 34）。

```bash
# Debug：不混淆、默认签名，用于自测
./gradlew :app:assembleDebug

# Release：R8 混淆 + 资源压缩 + 正式签名
./gradlew :app:assembleRelease
```

产物：`app/build/outputs/apk/debug/app-debug.apk`、`app/build/outputs/apk/release/app-release.apk`。

### 发版用脚本

正式发版不要手敲命令，用 `scripts/release.sh`：

```bash
./scripts/release.sh --dry-run   # 先干跑：只校验，不构建
./scripts/release.sh             # 校验 + 构建 release/debug + 归档 dist + 打印后续步骤
```

它会拦住 tag 重复、versionCode 没递增、`dist/` 同名覆盖、签名指纹与公钥证书不一致、
debug 包版本对不上等情况；任一不过就直接退出，不会产出包。
脚本只做构建与归档，commit / tag / push 仍由人工确认。

完整操作手册（参数、七项校验的排错方法、常见场景、故障速查）见 **[docs/RELEASE.md](docs/RELEASE.md)**。

## 六、签名说明

**仓库不包含任何私钥。** 发布签名证书（keystore）只保存在本地，`app/keystore/` 与 `keystore.properties`
都在 `.gitignore` 里。没有配置签名时，`assembleRelease` 会产出**未签名** APK，仅用于验证能否打包。

发布前在工程根目录创建 `keystore.properties`：

```properties
storeFile=keystore/你的证书.jks
storePassword=你的store口令
keyAlias=你的别名
keyPassword=你的key口令
```

> ⚠️ **keystore 文件与口令必须单独备份**。Android 要求同一应用的升级包使用同一个签名证书，
> 证书丢失后已安装用户将无法收到更新，只能换包名重新发布。

### 官方发布包的公钥

发布者的公钥证书随仓库提供：**`docs/signing/sage-release-cert.pem`**（X.509，PEM 格式），可用于核验 APK 真伪。

| 项 | 值 |
| --- | --- |
| 证书主体 | `CN=SAGE Keyphone, OU=SAGE, O=SAGE, L=Beijing, ST=Beijing, C=CN` |
| 密钥算法 | RSA 4096，`SHA384withRSA` 自签名 |
| 有效期 | 10,000 天 |
| **SHA-256 指纹** | `D1:BB:AC:02:04:19:09:6E:2F:8B:F3:95:5D:5C:A2:4F:1A:1F:92:12:17:91:02:21:26:FE:AA:77:4E:93:0F:2C` |
| SHA-1 指纹 | `51:4B:01:65:8C:4C:85:88:95:CA:E8:88:25:13:C6:52:2D:7B:01:3A` |

校验下载到的 APK：

```bash
# 用 Android SDK build-tools 里的 apksigner
apksigner verify --print-certs SAGE-keyphone-v1.0.0-release.apk
```

输出里的 `certificate SHA-256 digest` 应与上表一致（不区分大小写、可忽略冒号）。
不一致说明这个 APK 不是用官方证书签的，**不要安装**。

## 七、权限与首次启动

首次启动进入全屏引导：欢迎 → 隐私政策（勾选同意）→ 一键申请权限 → 特色介绍 → 开始使用。

| 权限 | 用途 |
| --- | --- |
| `READ_CONTACTS` | 读取系统联系人并与本地通讯录合并 |
| `CALL_PHONE` | 「直接拨号」开启后按绿键拨出 |
| `READ_CALL_LOG` | 通话记录 |
| `CAMERA` / `RECORD_AUDIO` | 相机、录像、录音机 |
| `READ_MEDIA_*`（Android 13+） | 图库、音乐、视频扫描 |
| `READ_SMS` | 只读收件箱；发短信交给系统短信应用 |
| `POST_NOTIFICATIONS` | 音乐播放通知 |
| `MANAGE_EXTERNAL_STORAGE`（特殊权限） | 文件管理写入共享存储，首次进入时引导开启 |
| 无障碍服务（需手动开启） | 主页红键锁屏、下键拉通知栏、桌面快速通话自动点微信（只收微信窗口状态） |
| `INTERNET` | 「看电视」与「更多应用」加载网页；应用自身不上传数据 |
| 通知使用权（需手动开启） | 通知监听与清理 |

## 八、已知限制

- 无障碍服务只能由用户在系统设置里手动勾选；未开启时主页红键会明确提示，不会假装锁屏成功；桌面快速通话会直接带到开启页。
- 微信快速通话依赖校准坐标：微信聊天页版本 / 字体 / 分辨率变化会自动失效并重新引导校准；未校准或页面未按预期打开时会提示，不会盲点。
- `GLOBAL_ACTION_RECENTS` 只能「打开」最近任务，Android 未向第三方开放「清空后台」的 API。
- 主页红键锁屏依赖 `GLOBAL_ACTION_LOCK_SCREEN`，需要 Android 9（API 28）及以上。
- 宽屏设备（≥480dp）会自动放大密度按手机比例渲染，这是有意为之，不是缩放 bug。
- Android 11+ 分区存储下共享目录默认只读，文件管理写入必须授予「所有文件访问」。
- 语音播报依赖系统 TTS 引擎；精简 ROM 不带引擎时只显示状态、不发声。
- 本应用不内置短信发送能力（需成为默认短信应用才会真正发送），写短信是唤起系统短信应用。

## 九、版本沿革

![SAGE 按键机 7 天开发时间线：2026-12-11 → 12-17](docs/assets/timeline-7days.png)

**7 天，从 0 到 1。** 2026-12-11 以「RetroPhone」起步，2026-12-17 以 v1.3.7 封档：

| 日期 | 阶段 | 关键进展 | 体量 |
| --- | --- | --- | --- |
| 12-11 | RetroPhone 试作期（未发布） | 10 文件 MVP 起步；四角实体键布局；8 工具屏；四档字号缩放；设置分类 / 存储 / 关于；游戏 + 多媒体；真实设备数据 + T9 拼音搜索 | 10 文件起步 → 42 文件 / 7,445 行 |
| 12-12 | 真实能力接入 | MediaStore 真实音乐 / 视频 / 图库；MediaRecorder 录音；待机下键微信 / 支付宝 / 抖音；后台音乐 + MediaSession；真实电量；短信收件箱；修「通讯录拨错号」 | debug 约 9.19 MB |
| 12-13 | 更名 SAGE · 内部 1.0 → 1.2 · 对外 v1.0.0 | 包名 `com.sage.keyphone`；接入 Room / CameraX / Coil；按键语义重构；全屏沉浸；语音播报；真实文件管理；20:35 重开库定基线 | 75 文件 / 15,882 行 |
| 12-14 ~ 12-17 | 公开迭代 v1.3.0 → v1.3.7 | 控制中心 5 档；常用应用 3×3；日历农历；桌面接「添加到桌面」/ 应用快捷方式；闹钟改走系统清单；代码评审 4 处补丁 | 87 文件 / 19,516 行 |
| 12-17 | v1.x 封档，转 `v2.0` 分支 | 终版 v1.3.7（归档 tag `v1.x-final`）；v2.0.0-alpha1 仅支持 Android 9+，清 17 处旧版本分支 | 87 文件 / 19,461 行 |

> **v1.0.0 之前的前史**：12-11～12-12 是未发布的 RetroPhone 试作期（无 git 记录）；
> 12-13 当天还有一段内部线 v1.0.0（16:45）→ v1.1.0（17:29）→ v1.2.0（19:54），
> 随后 20:35 重新开库、以 v1.0.0 为基线对外发布，对外 v1.0.0 已包含上述全部成果。
>
> **2026-12-21 更新**：v2.0 分支线放弃，开发回到 v1.x（`master`，Android 7.0+ 起）。

完整的逐版本变更见 [CHANGELOG.md](CHANGELOG.md)；开发交接见 [HANDOFF.md](HANDOFF.md)。

## 十、参与贡献

提问与提交 PR 的规范来自维护者的两篇说明，已整理成 **[CONTRIBUTING.md](CONTRIBUTING.md)**（补上了本项目的构建命令、按键语义与敏感文件要求）：

| 场景 | 原始说明 | 落地方式 |
| --- | --- | --- |
| 报 Bug / 提问 | **[#1 📝 提问 Issue 必看要求](https://github.com/SAGE557-TECH/sage-keyphone/issues/1)** | 新建 Issue 时选「Bug 报告」模板，环境信息逐项填 |
| 提新功能 | — | 选「功能建议」模板，说明场景而不只是方案 |
| 提交代码 | **[#2 怎么正确提交 PR](https://github.com/SAGE557-TECH/sage-keyphone/issues/2)** | 新建 PR 自动带出自查清单 |

三条底线，违反会直接被拒：

1. **绝不提交签名证书与口令** —— `app/keystore/`、`*.jks`、`keystore.properties`。
   私钥一旦入库，任何人都能签出与你同证书的 APK，可以伪装成你的升级包。
2. **改了按键行为就同步改文档** —— `README.md` 的「按键语义」表与 `HANDOFF.md` §3 必须一起更新，
   否则下一个接手的人会照旧文档改出 bug。
3. **一个 PR 只做一件事**，提交前跑通构建，并走一遍 [HANDOFF.md §7](HANDOFF.md) 的验收清单。

提问前请先看 README 第八节「已知限制」——红键开不了后台、文件管理不能写入，多半是权限没开。

