# 发版操作手册（scripts/release.sh）

面向要发布这个 App 的开发者。看完这一份，不需要再问别人怎么打包、怎么避免发错。

> 相关文档：项目能力见 [README](../README.md)；接手须知与踩坑清单见 [HANDOFF](../HANDOFF.md)。

---

## 0. 30 秒版

```bash
# 1. 改 versionCode / versionName（见 §5 编码约定）
# 2. 干跑，只校验，几秒出结果
./scripts/release.sh --dry-run

# 3. 正式构建
./scripts/release.sh

# 4. 按屏幕最后打印的五步：提交、打标、推送、发 Release、同步国内网盘
```

---

## 1. 它做什么，不做什么

**做**：

- 读 `app/build.gradle.kts` 里的 `versionCode` / `versionName`
- 检查七项前置条件（见 §4），任一项不过就**直接退出，不产出任何 APK**
- 构建 `release`（R8 混淆 + 资源压缩）和 `debug`
- 用 `aapt` 与 `apksigner` 复查产物的版本号与签名指纹
- 归档到 `dist/`，打印 SHA-256
- 在屏幕上列出后续五步命令

**不做**（故意留给人）：

- 不 `git commit`
- 不打 `git tag`
- 不 `git push`
- 不创建 GitHub Release

**为什么**：构建是可重复的，发布是不可逆的。脚本能保证「包是对的」，但「该不该发、什么时候发」必须有人确认一次。
历史上出过「只跑了构建就宣布已发布」的事——tag 没有、commit 没有、dist 里还是旧包，所以脚本会在最后再把五步打印一遍。

---

## 2. 参数

| 参数 | 作用 | 什么时候用 |
| --- | --- | --- |
| 无参数 | 校验 + 构建 + 归档 + 打印后续步骤 | 正式发版 |
| `--dry-run` | 只跑校验，不构建、不写 dist | 改完版本号先确认没冲突 |
| `--allow-unsigned` | 没有 `keystore.properties` 时也继续，产出**未签名** APK | 只想验证能否打包，或外部贡献者本地试 |
| `-h` / `--help` | 打印用法 | — |

退出码：`0` 成功；`1` 校验或构建失败；`2` 参数错误。

---

## 3. 执行流程

### 3.0 候选区与归档（v1.3.0 起）

```
dist/
  candidate/                     ← 脚本产出，**未经真机验收**
  SAGE-keyphone-vX-release.apk   ← 验收通过后提升，可上传 Release / 网盘
  _archive/                      ← 历史版本、同版本旧包，回滚用
```

**为什么要有候选区**：构建成功、签名指纹正确、装上去能开，这三项全过也**不代表能发布**。
v1.3.0 第一版包三项全过，但一设壁纸就崩（HARDWARE 位图不支持 `getPixels`）。
如果当时构建完直接发布，用户拿到的就是一个必崩版本，而且已经进了网盘和 Release，
撤回来还要重新打包、重新通知。

所以流程是两步：

```bash
./scripts/release.sh            # ① 构建进 dist/candidate，正式区一个字节都不动
                                #    → 真机验收：相机拍照、设置壁纸、返回路径、主页按键
./scripts/release.sh --promote  # ② 验收通过后才移入正式区；同名旧包自动归档到 _archive
```

发现问题的处理：

| 情况 | 做法 |
| --- | --- |
| 候选包有 bug | 直接重跑 `./scripts/release.sh`，覆盖候选区；正式区没被污染 |
| 已提升但还没上传 | 把 `dist/` 里那份删掉即可（`_archive` 里的旧包还在） |
| 已经上传了才发现 | 立即按上一版回滚：从 `_archive/` 取旧包重新上传，并在 Release 里说明 |

**验收入口**：`HANDOFF.md §7` 的清单，重点是相机、壁纸、文件管理返回、主页按键。

```
1/6 读取版本号          ← 从 build.gradle.kts 解析
2/6 检查 tag 是否已存在  ← 本地 refs/tags + 远程 ls-remote
3/6 检查 versionCode 递增 ← git show <上一 tag>:app/build.gradle.kts 取旧值比对
4/6 检查 dist 同名产物   ← 防止覆盖上一个正式包
5/6 检查签名配置与工作区  ← keystore.properties 四键齐全？工作区是否脏？
────────────────────────────  以上任一失败 → 退出，不构建
6/6 构建                ← assembleRelease assembleDebug --offline
────────────────────────────
产物复查                ← aapt 版本号 + apksigner 指纹 vs 公钥证书
────────────────────────────  任一失败 → 退出，不归档
归档 dist/candidate     ← 复制 + sha256sum（正式区不动）
打印后续五步
```

`--dry-run` 走到第 5 步就停，输出「校验全部通过，未执行构建」。

---

## 4. 七项校验：为什么有、不过怎么办

| # | 校验项 | 失败提示关键词 | 为什么会失败 / 怎么修 |
| --- | --- | --- | --- |
| 1 | 能读到版本号 | `读不到 versionName` | `build.gradle.kts` 里写法变了（比如加了空格、改成变量），脚本的 `sed` 没匹配上。保持 `versionCode = 100`、`versionName = "1.0.0"` 这种字面量写法 |
| 2 | tag 不存在（本地） | `本地已有 tag vX — 同一个版本不能重复发布` | 忘了升版本号就跑了第二次。改 `versionName` 再跑；真需要重发同一个版本，先 `git tag -d vX` |
| 3 | tag 不存在（远程） | `远程已有 tag vX — 重复发布会撞车` | 这个版本已经推上去了。**不要**试图强推覆盖 tag，直接升版本号 |
| 4 | versionCode 递增 | `versionCode 100 不大于 v1.0.0 的 100` | 只改了 `versionName` 忘了 `versionCode`。已安装用户会收到 `INSTALL_FAILED_VERSION_DOWNGRADE`，装不上 |
| 5 | `dist/` 无同名产物 | `dist/ 已有 vX 的产物` | 要么重复发版，要么上次的包没清理。确认先前包已发布 → 删掉再跑；否则升版本 |
| 6 | keystore 配置齐全 | `缺少完整的 keystore.properties` | 详见 [README「签名说明」](../README.md#六签名说明)。只想验证打包：加 `--allow-unsigned` |
| 7 | 产物版本号 + 签名指纹 | `APK 版本号…不一致` / `签名指纹与仓库公钥证书不一致` | 前者通常是 Gradle 缓存了旧配置（`--rerun-tasks` 或删 `app/build`）；后者说明用错了证书，**绝对不要发布** |

第 6 步「工作区有未提交改动」只是警告（黄色 `!`），不阻断——因为发版时通常先构建、再把产物和代码一起提交。

---

## 5. 版本号编码约定

`versionCode` 是给 Android 排序用的整数，必须**单调递增**；`versionName` 是给人看的。

当前约定：`versionCode = major*100 + minor*10 + patch`

| versionName | versionCode |
| --- | --- |
| 1.0.0 | 100 |
| 1.0.1 | 101 |
| 1.1.0 | 110 |
| 1.2.0 | 120 |
| 2.0.0 | 200 |

> ⚠️ 这个编码在 patch **超过 9** 时会撞车：1.0.10 和 1.1.0 都算 110。
> 如果预计一个 minor 版本要发 10 个以上补丁，先跟团队改成 `major*10000 + minor*100 + patch`
> （1.0.10 → 10010），改编码前确认应用商店/分发渠道那边不会因为 versionCode 跨度大出问题。

---

## 6. 常见场景

### 6.1 发第一个版本

```bash
# build.gradle.kts: versionCode = 100, versionName = "1.0.0"
./scripts/release.sh
```

仓库还没有任何 tag 时，第 3 步会提示「仓库还没有任何 tag，跳过递增检查（这是首个版本）」——这是正常的。

### 6.2 发补丁版本（最常见）

```bash
# 1. 改版本：versionCode 100 → 101，versionName 1.0.0 → 1.0.1
# 2. 更新 CHANGELOG.md 与 logic/Changelog.kt
# 3. 先干跑
./scripts/release.sh --dry-run
# 4. 构建
./scripts/release.sh
# 5. 屏幕会打印五步，照着做
```

### 6.3 只想出包，不发布

不需要提交、打标。构建完直接从 `app/build/outputs/apk/release/app-release.apk` 取包自测。
注意 `dist/` 里会留一个以当前版本命名的包——**如果这个版本最终没发布，记得删掉**，
否则下次同版本号跑脚本会被第 5 项拦住。

### 6.4 外部贡献者没有签名证书

```bash
./scripts/release.sh --allow-unsigned
```

产出 `app-release-unsigned.apk`，`apksigner` 校验会跳过，脚本给黄色警告并继续归档为
`SAGE-keyphone-vX-unsigned` 之类。这类包**不能装到已安装正式版的机器上**（签名不同）。

### 6.5 在 CI 上跑

脚本会自己找工具链：优先 `../tools/jdk/jdk-17.0.2` 与 `../tools/gradle-8.7`（本机 portable），
其次 `$JAVA_HOME` 与 `./gradlew`；`aapt`/`apksigner` 从 `$ANDROID_HOME/build-tools/*` 或
`../tools/android-sdk/build-tools/*` 找。

CI 上通常没有 `../tools`，所以要：

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
export ANDROID_HOME=/opt/android-sdk
./scripts/release.sh
```

签名口令通过环境变量或临时写入 `keystore.properties`（**仅构建期**，任务结束删除）。
注意脚本带 `--offline`，CI 首次需要先跑一次联网构建把依赖灌进缓存，否则会失败。

---

## 7. 手动步骤（脚本不代做）

### 7.0 谁做什么

这条分工是维护者在 v1.3.0 定下的，**别再让脚本或 AI 去建 Release / 传网盘**：

| 环节 | 由谁做 | 产出 |
| --- | --- | --- |
| 改版本号、CHANGELOG、应用内更新日志 | 开发（AI 可代做） | `app/build.gradle.kts`、`CHANGELOG.md`、`logic/Changelog.kt` |
| 构建 + 校验 + 归档候选 | `scripts/release.sh` | `dist/candidate/*.apk` + SHA-256 |
| **真机验收** | **维护者** | 通过后 `--promote` 进正式区 |
| commit / tag / push | 维护者确认后执行 | 版本库 |
| **GitHub Release** | **维护者手动（网页）** | Release 页面 |
| **国内网盘** | **维护者手动** | 网盘目录 |
| Release 说明草稿 | 开发（AI 可代做） | `docs/releases/vX.Y.Z.md`，可直接粘贴 |

为什么 Release 也手动：版本说明的措辞、要不要附 debug 包、要不要标记 pre-release，
都是判断而不是流程；交给脚本只会多一层「发错了还得删」的风险。

发版时向维护者交付的东西就四样：**构建好的 dist 包、SHA-256、可直接粘贴的 Release 说明、应用内更新日志**。


### 7.1 提交

```bash
git add -A
git commit -m "release: v1.0.1（一句话说明改了什么）"
```

### 7.2 打 annotated tag

```bash
git tag -a v1.0.1 -m "SAGE 按键机 v1.0.1"
```

tag 名必须与 `versionName` 一致（`v` + 版本号），Release 页面和脚本都按这个对应关系找。

### 7.3 分两次推

```bash
git push origin master
git push origin v1.0.1
```

**不要用 `git push --tags`**：它会把本地所有 tag 一起推。现在只有一个无所谓，将来本地攒了多个、
或调试时误建了测试 tag，一次 `--tags` 就全上去了，清理起来很麻烦（远程 tag 删了，
别人 clone 过的话本地还有）。

### 7.4 建 GitHub Release 并上传 APK（维护者手动）

**首选网页操作**：仓库 → Releases → Draft a new release → 选 tag → 拖入 `dist/` 里的 APK →
正文粘贴 `docs/releases/vX.Y.Z.md` 里分隔线以下的内容 → Publish。

下面的命令行方式只在需要批量或脚本化时使用（**当前维护流程不使用**，留作参考）；

```bash
# 创建 Release（中文正文用 python 生成 JSON，避免 shell 转义出错）
python - << 'PY'
import json
body = open("release-notes.md", encoding="utf-8").read()
json.dump({
    "tag_name": "v1.0.1",
    "target_commitish": "master",
    "name": "SAGE 按键机 v1.0.1",
    "body": body,
    "draft": False,
    "prerelease": False,
}, open("/tmp/rel.json", "w", encoding="utf-8"), ensure_ascii=False)
PY

curl -X POST \
  -H "Authorization: Bearer $TOKEN" \
  -H "Accept: application/vnd.github+json" \
  -H "Content-Type: application/json" \
  --data-binary @/tmp/rel.json \
  https://api.github.com/repos/<owner>/<repo>/releases

# 上传附件（显式写文件名，不要通配）
curl -X POST \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/octet-stream" \
  --data-binary @"dist/SAGE-keyphone-v1.0.1-release.apk" \
  "https://uploads.github.com/repos/<owner>/<repo>/releases/<id>/assets?name=SAGE-keyphone-v1.0.1-release.apk"
```

体验上的两个坑：

- `uploads.github.com` 会偶发断连（表现为 `HTTP 000`，10 秒就断）。
  加 `--retry 3 --retry-delay 3 --retry-all-errors`，重试基本都能过。
- 上传成功后 GitHub 会返回 `digest: sha256:...`，**与脚本打印的 SHA-256 对一下**。
  一致才说明文件在传输中没损坏。

Release 正文里至少要有：版本变化、两个 APK 的 SHA-256、签名证书指纹、必需的手动授权项
（无障碍、所有文件访问）。可以直接抄上一个版本的 Release。

### 7.5 同步国内网盘（国内用户的主要下载渠道）

**这一步由发布者手动完成，工具链不参与。** 脚本、文档里都不存网盘账号或凭据——
蓝奏云没有官方上传 API，也不应该为省一次点击把账号密码塞进仓库。
脚本会在这里打印一条提醒，仅此而已。

**这一步不能省。** GitHub Releases 在国内经常连不上或速度极慢，实际用户几乎都从网盘下载。
发完 Release 必须把同一批 APK 同步到网盘，否则等于没有发布。

当前渠道：

| 项 | 值 |
| --- | --- |
| 平台 | 蓝奏云 |
| 链接 | <https://wwaxv.lanzouc.com/b01jtmoqpi> |
| 提取码 | `1cfu` |
| 内容 | 每个版本两个包：`SAGE-keyphone-vX-release.apk`（主）、`-debug.apk`（辅） |

操作要点：

1. **用「文件夹分享」，不要用「单文件分享」**。文件夹分享的链接在增删内部文件后保持不变，
   README 里那一行就不用改；单文件分享一旦删除重传，链接就会变，旧链接变死链。
2. 文件名与 tag 严格一致（`SAGE-keyphone-v1.0.1-release.apk`），方便用户对照版本。
3. 上传完成后**自己下一次**，核对 SHA-256 与脚本输出一致 —— 网盘上传偶尔会静默截断。
4. 旧版本包留在网盘里无妨，但**必须能一眼分清哪个是最新**：在网盘里给最新包加个
   「最新」前缀，或把旧版本移进归档子目录。
5. 如果换了平台或新建了分享，**同步改三处**，否则用户拿到死链：
   - `README.md` 的「下载」表
   - 本次 GitHub Release 的说明文字
   - 本文件这一节的表格

> 蓝奏云的域名有多个镜像（`lanzou*.com`），官方原域名被墙时会临时换备用域名。
> 用户反馈打不开时，先确认是不是域名问题，再判断链接失效。
> 免费版单文件上限 100 MB，本项目 release 包 4.6 MB、debug 包 12 MB，都远低于上限。

---

## 8. 设计取舍

| 决定 | 原因 |
| --- | --- |
| 校验失败就退出，不「警告后继续」 | 发错包的代价远大于重跑一次的等待 |
| 构建 release 和 debug 一起 | 只构建 release 会把**上一个版本的 debug 包**复制成新版本名——文件名是新的、内容是旧的，最难发现 |
| 复查 APK 而不是只信 Gradle | Gradle 可能缓存旧配置；`aapt`/`apksigner` 读的是最终文件本身 |
| 不自动 commit / tag / push | 发布不可逆，必须有人确认；也避免脚本在没检查过的状态下推进版本库 |
| 显式文件名，不用通配 | `dist/_archive/` 里有历史包，且用的是已废弃的 demo 证书，通配极易抓错 |
| `--offline` | 本机构建环境受限；CI 需先联网灌缓存，已在 §6.5 说明 |

---

## 9. 故障速查

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| `[safe-delete][SAFE_DELETE_INVALID_PATH] embedded drive prefix is not allowed` | 某些 Windows 环境下删除临时文件时的环境提示，**无害** | 忽略；构建结果以退出码和 `✓` 为准 |
| `xargs: environment is too large for exec` | 本机 Gradle 环境提示，**无害** | 忽略 |
| `构建失败` + 一屏 `Unresolved reference` | 本机偶发的增量编译问题（见 HANDOFF §6） | 删 `app/build` 重跑；仍不行则把逻辑内联进已有文件 |
| 装包报 `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | 设备上装的是另一种签名的包（debug ↔ release） | `adb uninstall` 再装 |
| 装包报 `INSTALL_FAILED_VERSION_DOWNGRADE` | `versionCode` 没递增 | 提升 `versionCode`（脚本本该拦住，说明绕过脚本了） |

---

维护提示：改了脚本的校验规则，请同步更新本文件 §3、§4 两张表，否则文档会和实际行为对不上。
