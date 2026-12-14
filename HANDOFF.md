# 开发交接（给下一位接手的人 / AI）

> 目标：读完这份文档，你能在不问原作者的情况下改功能、跑构建、发版本。
> 最后更新：2026-12-14，对应版本 **v1.3.0**（versionCode 130）。

---

## 0. 一句话现状

可运行、已发版的 Android 按键机 App（`com.sage.keyphone`）。代码完整、构建通过、
release 包 4.6MB（R8 混淆 + 资源压缩）、签名证书已生成但**只在本地**（仓库里只有公钥证书）。
当前没有待修复的崩溃或阻塞问题。

## 1. 环境（Windows + 本机 portable 工具链）

项目根目录 `RetroPhone/`，工具链在与之平级的 `tools/` 下，**不需要系统装 JDK / Gradle**：

```bash
export JAVA_HOME=/c/.../tools/jdk/jdk-17.0.2
../tools/gradle-8.7/gradle-8.7/bin/gradle assembleRelease --offline -q
```

日常调试用上面这条；**正式发版请用 `./scripts/release.sh`**（见 §4），它会先做一遍校验再构建。

- `--offline` 必须带：这台机器网络受限，依赖已在 Gradle 缓存里。
- 输出里出现 `xargs: environment is too large for exec` 是**无害噪音**，不是构建失败。
- 判断成功看 exit code，不要看有没有 warning。
- adb：`tools/android-sdk/platform-tools/adb.exe`；模拟器 MuMu，实例端口 `127.0.0.1:16384`（Android 15，900×1600，density 240）。
  - 模拟器实例被关掉后：`MuMuManager.exe info -v 0` 看 `player_state`，`adb connect 127.0.0.1:16384` 重连。
  - 截图坐标换算：`screencap` 出来的图若被缩放到 600 或 612 宽，乘 `900/宽` 得到点击坐标。
- 装包注意：debug 与 release 签名不同，`install -r` 会报 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`，先 `adb uninstall`。
- versionCode 调小时（如 120 → 100）也必须先卸载，否则降级失败。

## 2. 代码地图：改哪里

| 想改什么 | 去哪个文件 |
| --- | --- |
| 加/改一个界面 | `logic/ScreenState.kt` 加 `Screen` 枚举 + `UiState` 字段；`ui/DisplayPanel.kt` 的 `ScreenContent` 加分支 |
| 改按键行为 | `logic/PhoneViewModel.kt` 的 `onRedKey / onSoftLeft / onSoftRight / onConfirm / onUp / onDown / onLeft / onRight` |
| 改软键标签 | `logic/ScreenState.kt` 里的派生属性（左/中/右标签集中在 UiState 扩展属性） |
| 改键盘外观 | `ui/KeypadPanel.kt`（软键 / 方向键 / 数字键 / 绿红键） |
| 改屏幕区布局 | `ui/DisplayPanel.kt`；字号统一走 `theme/lcdSp()` |
| 改配色 | `ui/theme/Theme.kt`（`PhoneBody` 机身深色 `#17191C`、`ScreenLight` 屏幕米色 `#DDE5CC`） |
| 改更新的内容 | `logic/Changelog.kt`（结构化数据）+ `CHANGELOG.md`（长文） |
| 改引导流程 | `ui/onboarding/FullScreenPermissionGuide.kt` + `util/PermissionManager.kt` 的 `Step` |
| 加系统能力 | `util/` 下新建封装，**不要**在 Composable 里直接调系统 API |

架构是 **单 Activity + MVVM/MVI**：`UiState` 是不可变 data class，`PhoneViewModel` 是唯一状态持有者，
`ui/` 全部无状态。**不要在 Composable 里用 `remember` 存业务状态**——必须走 `UiState`，否则旋转/重建就丢。

## 2.5 调试后门（debug 独有，验收必备）

界面全靠触摸 + 软键驱动，一行行点下去既慢又容易被坐标带偏（密度、滚动位置都会变）。
debug 构建提供广播直达，**release 里不生效**（`BuildConfig.DEBUG == false` 直接返回）：

```bash
# 注意必须带 -n 显式组件：Android 14+ 会拦掉只有 action 的隐式广播
adb shell am broadcast -n com.sage.keyphone/.util.DebugNavReceiver \
  -a com.sage.keyphone.DEBUG_NAV --es screen ABOUT

# 支持的名字：STANDBY MENU SETTINGS ABOUT CHANGELOG PRIVACY LICENSE
#            FILE_MANAGER APP_MORE APP_LIST CAMERA GALLERY_LIST
#            TOOLS CALCULATOR MEDIA MUSIC_LIST CONTACTS SMS_LIST CALL_LOG

# 重置引导（下次启动重走一遍）
adb shell am broadcast -n com.sage.keyphone/.util.DebugNavReceiver \
  -a com.sage.keyphone.DEBUG_NAV --es action RESET_ONBOARDING
```

取真实控件坐标用 `uiautomator dump`，**不要靠截图比例估算**——
`wm size` 是 900×1600 时，`screencap` 出来的图可能被放大到别的尺寸，按比例折算会点偏：

```bash
adb shell uiautomator dump /sdcard/ui.xml
adb shell "cat /sdcard/ui.xml" | tr '<' '\n' | grep -oE 'text="[^"]*"[^/]*bounds="\[[0-9,]+\]\[[0-9,]+\]"'
```

（Git Bash 下 `adb shell` 的 `/sdcard` 会被 MSYS 转成 Windows 路径，前面加 `MSYS_NO_PATHCONV=1`。）

## 3. 必须知道的 13 个坑（都踩过）

1. **红键有三档语义**，改之前先看 `onRedKey()`：
   待机 = 开最近任务；输入界面 = 退出输入（内容保留）；工具子页面 = 退工具菜单；其余 = 回主页。
   判断用的两个函数：`isTextEntryScreen()`、`isToolSubScreen()`。**工具子页面直接调 `back()`**，
   这样和右软键、系统返回键走同一条路径，不会出现两个键两种结果。
2. **文本输入退出前必须 `commitPendingInput()`**，否则打了一半的拼音会凭空消失。
3. **`Modifier.basicMarquee()` 需要宽度约束**（`fillMaxWidth()` 或 `weight(1f)`），
   否则文字根本不滚，看起来像没生效。图库/文件管理的长标题都靠这个。
4. **不要用 `file://` 往外传文件**（Android 7+ 抛 `FileUriExposedException`）。
   走 `FileProvider.getUriForFile(app, "${packageName}.fileprovider", file)` + `ACTION_VIEW`，
   路径白名单在 `res/xml/file_paths.xml`。
5. **Android 11+ 共享存储只读**。文件管理的删除/新建/粘贴要 `MANAGE_EXTERNAL_STORAGE`，
   这是特殊权限，只能在系统设置里开，代码里用 `PermissionManager.hasAllFilesAccess()` 查 +
   `openAllFilesAccessSettings()` 跳转。没授权时界面标「只读」，不要静默失败。
6. **沉浸式不要 `hide(systemBars())`**。本项目要求系统状态栏常显（老人要看时间和电量），
   正确做法是 `setDecorFitsSystemWindows(false)` + 屏内 `safeDrawingPadding()`；
   状态栏底色取机身色、图标设白色（`isAppearanceLightStatusBars = false`），否则会多一条割裂的深色带。
7. **TTS 是全局单例** `util/TTSManager.kt`，按需 `attach` / 关闭即 `stop()` + `shutdown()`。
   触发场景**严格限定五处**，别的地方面再加播报会吵到用户。Manifest 里 `TTS_SERVICE` 的 `<queries>` 不能删，
   否则 Android 11+ 查不到引擎。
8. **Compose 状态别塞普通 object 字段**（`remember` 也行但要 `rememberSaveable`）。
   历史上把勾选状态放进 `object AgreementHolder`，勾了不重组，按钮永远灰的。
9. **相机退出必须 `unbindAll()`**。`bindToLifecycle` 绑的是 Activity，界面退出不代表相机停，
   否则退出后摄像头还在采集、耗电。
10. **别在按键路径上查数据库**。历史上每按一个数字查一次 Room + ContactsContract，11 位号码 = 22 次查询，会卡。
    现在是纯内存匹配 `UiState.contacts`，首次进入后台读一次系统联系人。
11. **跑马灯别再换回 `basicMarquee`**。它依赖 Text 测量出的溢出状态，而 `Mono` 固定了
    `overflow = TextOverflow.Ellipsis`，文字在测量阶段就被截断，marquee 判定「没溢出」，永远不滚。
    这个 bug 挂了三个版本。要滚动就用 `ui/ScrollingText.kt`（自己量宽度 + `graphicsLayer` 平移）。
12. **相机预览必须是 `ImplementationMode.COMPATIBLE`**。默认的 PERFORMANCE 模式走 SurfaceView，
    独立于窗口图层，会把 Compose 画的拍照白闪、提示文字全部盖住——表现就是「点了拍照没反应」。
13. **权限别信 UiState 快照**。`activateCamera()` 曾经判断 `cameraPermission == GRANTED` 才拍照，
    而从多媒体菜单进相机没同步这个字段，导致第一次点「拍照」被转成权限申请、静默吞掉。
    现在权限一律用 `ContextCompat.checkSelfPermission` 实时查。

## 4. 构建与发版

> 完整操作手册见 **[docs/RELEASE.md](docs/RELEASE.md)**：参数说明、七项校验的失败原因与修法、
> 首发/补丁/只出包/无证书/CI 五种场景、故障速查表。这一节只保留最必要的部分。

**构建产物先进 `dist/candidate/`，真机验收过了再 `--promote` 进正式区**——构建成功不代表能发布（v1.3.0 第一版就是构建全过、设壁纸必崩）。

**别手敲命令，用 `scripts/release.sh`。** 它把「校验 → 构建 → 复查 → 归档」串起来，
任何一项不过就直接退出、不产出包：

```bash
./scripts/release.sh --dry-run    # 改完版本号先干跑：只校验，几秒出结果
./scripts/release.sh              # 校验 + 构建 release 和 debug + 归档 dist + 打印后续步骤
./scripts/release.sh -h           # 看全部用法
```

它拦得住这些（都是真实踩过的）：

| 拦截项 | 不拦会怎样 |
| --- | --- |
| tag 已存在（本地或远程） | 同一版本重复发布，GitHub 上撞车 |
| versionCode 没比上一个 tag 大 | 新包装不上，已安装用户收不到更新 |
| `dist/` 已有同名产物 | 覆盖上一个正式包，事后分不清哪个是发布版 |
| `keystore.properties` 不全 | 打出未签名包（确需如此加 `--allow-unsigned`） |
| APK 版本号 ≠ build.gradle | 夹错包发布 |
| APK 签名指纹 ≠ `docs/signing/` 里的公钥证书 | 用错证书签名，用户以为是官方包 |
| debug 包版本号 ≠ 当前版本 | **文件名是新的、内容是旧的**（最容易蒙混过关的串版本） |

脚本**不替你做版本控制动作**，后面五步手动，故意的。
其中 **GitHub Release 与国内网盘都由维护者手动完成**——你只需要交付
`dist/` 里的包、SHA-256、`docs/releases/vX.Y.Z.md` 草稿和应用内更新日志，不要调 API 建 Release：

```bash
# 1. 提交
git add -A && git commit -m "release: v1.0.1（…）"

# 2. 打 annotated tag（名字必须与 versionName 一致）
git tag -a v1.0.1 -m "SAGE 按键机 v1.0.1"

# 3. 分两次推 —— 不要用 git push --tags
git push origin master
git push origin v1.0.1

# 4. GitHub Release：显式写文件名，不要通配
#    POST /repos/<owner>/<repo>/releases          → tag_name=v1.0.1
#    POST .../releases/<id>/assets?name=<文件名>   → 上传 dist 里那一个

# 5. 国内网盘：国内用户几乎都从这里下载，不能省（详见 RELEASE.md §7.5）
#    用「文件夹分享」，链接跨版本不变；传完自己下一次核对 SHA-256
```

为什么第 3 步不用 `--tags`：它会把本地**所有** tag 一起推。现在只有一个无所谓，
但将来本地攒了多个、或误建了测试 tag，一次 `--tags` 就全上去了。
第 4 步同理——显式写文件名，避免按通配匹配到 `dist/_archive/` 里的旧包
（旧包用的是已废弃的 demo 证书）。

**历史上出过的错**：只跑了构建就宣布「已发布」，结果 tag 没有、commit 没有、dist 里还是旧包。
所以脚本末尾会再打印一遍这五步，别跳过。

### 环境变量

脚本会自己找工具链：优先 `../tools/jdk` 与 `../tools/gradle-8.7`（portable），
其次 `$JAVA_HOME` 与 `./gradlew`；`aapt`/`apksigner` 从 `$ANDROID_HOME` 或 `../tools/android-sdk` 找。
clone 到别处、系统装了标准 Android SDK 也能跑，只是首次可能联网下载 Gradle。


## 5. 签名与密钥（最敏感）

- keystore：`app/keystore/sage-release.jks`（RSA 4096，别名 `sage`，10000 天）
- 口令：工程根目录 `keystore.properties`（**不在仓库里**）
- 公钥证书：`docs/signing/sage-release-cert.pem`（在仓库里，供用户核验 APK，SHA-256 见 README）
- `.gitignore` 已排除 `app/keystore/`、`*.jks`、`keystore.properties`

**不要**把 keystore 或口令写进 `build.gradle.kts`（早期版本把 demo 口令硬编码在 fallback 里，已移除）。
现在没有 `keystore.properties` 时 release 自动产出未签名 APK，不会打错证书的包。

> 接手时务必确认 keystore 文件与口令有独立备份。这个文件丢了，已发布版本就永远无法再更新。

## 6. 已知隐患 / 待办

1. **偶发 `Unresolved reference`**：早期在本机构建时，新增的函数/文件数次报「找不到符号」，
   清缓存、`--rerun-tasks`、关增量都无效，最后只能把逻辑内联进既有文件绕开。
   怀疑与本机 Gradle 环境（`xargs: environment is too large`）有关，未定位根因。
   若再遇到，优先怀疑这个，而不是代码写错。
2. **模拟器触摸注入偶发失效**：`input tap` 不再生效但 `input keyevent` 仍然有效，
   `am force-stop` + 重启应用即可恢复。不是 App 的 bug。
3. 短信只读：要真正发送需成为默认短信应用，当前是唤起系统短信应用。
4. 无障碍与通知使用权都必须用户手动开启，代码无法自助授权。
5. 通知中心已被移除（改由系统通知栏承担），`RetroNotificationService` 仍在，用于清理系统通知。

## 7. 手动验收清单

改完按键/界面后至少过一遍：

- [ ] 主页：红键（锁屏/提示）、左软键（后台/最近任务）、下键（通知栏）、右键（我的应用）、右软键（通讯录）
- [ ] 多媒体 → 相机 → OK 拍照：必须出现「正在拍照…」和「照片已保存 · 相册/Pictures/SAGE」
- [ ] 文件管理：根目录按返回能退出；进子目录再返回，光标停在刚才那个目录上
- [ ] 主菜单：左软键切大图标/列表，重启 App 后视图保持
- [ ] 工具 → 计算器 → 红键 → 回到工具菜单（不是主页）
- [ ] 工具 → 记事本列表 → 红键 → 回到工具菜单，光标停在记事本
- [ ] 输入界面（联系人编辑）：右软键退格、红键退出且内容保留
- [ ] 文件管理：选项五项（删除/新建/复制/剪切/粘贴）、剪切后粘贴真的搬走
- [ ] 图库：长标题滚动、点图进系统图库
- [ ] 音乐列表：按数字实时过滤
- [ ] 设置：十项齐全、版本号与 `build.gradle.kts` 一致
- [ ] 状态栏：时间/电量常显，且不遮挡屏幕内容

## 8. 代码风格约定

- 注释写「为什么」，不写「做了什么」。这个项目里大量注释是踩坑记录，改代码时别顺手删掉。
- 面向使用者的话要具体：「粘贴失败：系统不允许写入这个位置」好过「操作失败」。
- 字号一律走 `lcdSp()`、间距走 dp，不要硬编码 px。
- 新增界面先在 `ScreenState.kt` 定义状态，再写 `@Composable`，最后接按键分发——反过来做会漏分支。
