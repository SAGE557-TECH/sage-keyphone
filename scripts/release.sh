#!/usr/bin/env bash
#
# SAGE 按键机 —— 发版检查与构建
#
# 用法：
#   ./scripts/release.sh                # 校验 + 构建 release + 归档 dist + 打印后续步骤
#   ./scripts/release.sh --dry-run      # 只做校验，不构建（改完版本号先跑这个）
#   ./scripts/release.sh --allow-unsigned  # 没有 keystore.properties 时也继续（产出未签名包）
#   ./scripts/release.sh --promote      # 把 dist/candidate 里的候选包提升为正式包（验收通过后再跑）
#
# 它只做「校验 + 构建 + 归档」，**不会**自动 commit / tag / push / 建 Release。
# 版本控制动作留给人确认，避免脚本一时手快把没检查过的包推上去。
#
# 校验项（任何一项不过都直接退出，不会产出 APK）：
#   1. versionCode / versionName 能从 build.gradle.kts 读到
#   2. 对应的 git tag 在本地和远程都不存在
#   3. versionCode 比上一个 tag 更大（防止打出装不上的包）
#   4. dist/ 里没有同名产物（防止覆盖上一个正式包）
#   5. keystore.properties 齐全（否则打出的是未签名包）
#   6. 构建后复查 APK 的版本号与签名指纹，必须与 build.gradle 和公钥证书一致
#
# 环境自检是「就地找 portable 工具链」，所以 clone 到别处也能跑：
#   - JDK：优先 $JAVA_HOME，其次 ../tools/jdk/jdk-17.0.2
#   - Gradle：优先 ../tools/gradle-8.7，其次 ./gradlew
#   - build-tools：优先 $ANDROID_HOME，其次 ../tools/android-sdk

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || { echo "进不了项目根目录"; exit 1; }

DRY_RUN=0
ALLOW_UNSIGNED=0
PROMOTE=0
for arg in "$@"; do
    case "$arg" in
        --dry-run)        DRY_RUN=1 ;;
        --allow-unsigned) ALLOW_UNSIGNED=1 ;;
        --promote)        PROMOTE=1 ;;
        -h|--help)
            sed -n '2,30p' "$0" | sed 's/^# \{0,1\}//'
            exit 0 ;;
        *) echo "未知参数：$arg（-h 看用法）"; exit 2 ;;
    esac
done

FAIL=0
ok()   { printf '  \033[32m✓\033[0m %s\n' "$1"; }
bad()  { printf '  \033[31m✗\033[0m %s\n' "$1"; FAIL=$((FAIL + 1)); }
warn() { printf '  \033[33m!\033[0m %s\n' "$1"; }
step() { printf '\n\033[1m%s\033[0m\n' "$1"; }

# ---------------------------------------------------------------- 0. 提升候选包
# 「构建成功 ≠ 可以发布」：第一版 v1.3.0 包构建、安装、签名全对，
# 但一设壁纸就崩溃。所以构建产物先落在 dist/candidate，真机验收过了再提升，
# 中间任何一步发现问题，正式区一个字节都不受影响。

CANDIDATE_DIR="dist/candidate"
ARCHIVE_DIR="dist/_archive"

if [ "$PROMOTE" -eq 1 ]; then
    step "提升候选包到发布区"
    if [ ! -d "$CANDIDATE_DIR" ] || [ -z "$(ls -A "$CANDIDATE_DIR" 2>/dev/null)" ]; then
        bad "$CANDIDATE_DIR 里没有候选包，先跑一次 ./scripts/release.sh"
        exit 1
    fi
    mkdir -p dist "$ARCHIVE_DIR"
    stamp="$(date +%Y%m%d_%H%M)"
    for f in "$CANDIDATE_DIR"/*.apk; do
        [ -e "$f" ] || continue
        name="$(basename "$f")"
        if [ -f "dist/$name" ]; then
            # 同版本重新构建过：旧包留档，别直接覆盖（回滚时要靠它）
            mv "dist/$name" "$ARCHIVE_DIR/${name%.apk}-prev-$stamp.apk"
            warn "旧包已归档：$ARCHIVE_DIR/${name%.apk}-prev-$stamp.apk"
        fi
        mv "$f" "dist/$name"
        ok "dist/$name"
    done
    printf '\n  SHA-256：\n'
    (cd dist && sha256sum *.apk | sed 's/^/      /')
    printf '\n\033[32m已提升。现在可以上传 Release 与国内网盘。\033[0m\n'
    exit 0
fi

# ---------------------------------------------------------------- 1. 版本号

step "1/6 读取版本号"

GRADLE_FILE="app/build.gradle.kts"
VERSION_NAME="$(sed -n 's/.*versionName *= *"\([^"]*\)".*/\1/p' "$GRADLE_FILE" | head -1)"
VERSION_CODE="$(sed -n 's/.*versionCode *= *\([0-9][0-9]*\).*/\1/p' "$GRADLE_FILE" | head -1)"

if [ -z "$VERSION_NAME" ] || [ -z "$VERSION_CODE" ]; then
    bad "读不到 versionName / versionCode，检查 $GRADLE_FILE"
    exit 1
fi
ok "versionName = $VERSION_NAME，versionCode = $VERSION_CODE"

TAG="v$VERSION_NAME"

# ---------------------------------------------------------------- 2. tag 冲突

step "2/6 检查 tag 是否已存在"

if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null 2>&1; then
    bad "本地已有 tag $TAG —— 同一个版本不能重复发布，请先提升版本号"
else
    ok "本地没有 $TAG"
fi

REMOTE_TAG="$(git ls-remote --tags origin "refs/tags/$TAG" 2>/dev/null | head -1)"
if [ -n "$REMOTE_TAG" ]; then
    bad "远程已有 tag $TAG —— 重复发布会撞车"
else
    ok "远程没有 $TAG"
fi

# ---------------------------------------------------------------- 3. versionCode 递增

step "3/6 检查 versionCode 是否递增"

LAST_TAG="$(git describe --tags --abbrev=0 2>/dev/null || true)"
if [ -z "$LAST_TAG" ]; then
    warn "仓库还没有任何 tag，跳过递增检查（这是首个版本）"
elif [ "$LAST_TAG" = "$TAG" ]; then
    warn "上一个 tag 就是 $TAG 本身，跳过递增检查"
else
    LAST_CODE="$(git show "$LAST_TAG:$GRADLE_FILE" 2>/dev/null \
        | sed -n 's/.*versionCode *= *\([0-9][0-9]*\).*/\1/p' | head -1)"
    if [ -z "$LAST_CODE" ]; then
        warn "读不到 $LAST_TAG 的 versionCode，跳过递增检查"
    elif [ "$VERSION_CODE" -le "$LAST_CODE" ]; then
        bad "versionCode $VERSION_CODE 不大于 $LAST_TAG 的 $LAST_CODE —— 已安装用户会装不上（INSTALL_FAILED_VERSION_DOWNGRADE）"
    else
        ok "versionCode $LAST_CODE → $VERSION_CODE，递增正确"
    fi
fi

# ---------------------------------------------------------------- 4. dist 同名产物

step "4/6 检查 dist 是否已有同名产物"

OUT_NAME="SAGE-keyphone-$TAG-release.apk"
DBG_NAME="SAGE-keyphone-$TAG-debug.apk"
if [ -f "dist/$OUT_NAME" ] || [ -f "dist/$DBG_NAME" ]; then
    warn "dist/ 已有 $TAG 的正式包 —— 本次构建进 candidate；提升时旧包会自动移入 _archive"
else
    ok "dist/ 没有 $TAG 的正式包"
fi

# ---------------------------------------------------------------- 5. 签名配置 + 工作区

step "5/6 检查签名配置与工作区"

if [ -f "keystore.properties" ] && grep -q '^storeFile=' keystore.properties \
        && grep -q '^storePassword=..' keystore.properties \
        && grep -q '^keyAlias=' keystore.properties \
        && grep -q '^keyPassword=..' keystore.properties; then
    ok "keystore.properties 齐全"
    SIGNED=1
else
    if [ "$ALLOW_UNSIGNED" -eq 1 ]; then
        warn "没有完整的 keystore.properties，按 --allow-unsigned 继续，产物将是未签名包"
        SIGNED=0
    else
        bad "缺少完整的 keystore.properties —— 会打出未签名包，无法发布（确需如此请加 --allow-unsigned）"
        SIGNED=0
    fi
fi

if [ -n "$(git status --porcelain 2>/dev/null)" ]; then
    warn "工作区有未提交改动（下面这些会一起进版本库）："
    git status --short | sed 's/^/      /'
else
    ok "工作区干净"
fi

if [ "$FAIL" -gt 0 ]; then
    printf '\n\033[31m校验未通过（%d 项），已中止，没有产出任何包。\033[0m\n' "$FAIL"
    exit 1
fi

if [ "$DRY_RUN" -eq 1 ]; then
    printf '\n\033[36m--dry-run：校验全部通过，未执行构建。\033[0m\n'
    printf '正式发版请跑：./scripts/release.sh\n'
    exit 0
fi

# ---------------------------------------------------------------- 6. 构建

step "6/6 构建 release"

# JDK：优先已有 JAVA_HOME，其次 portable
if [ -z "${JAVA_HOME:-}" ] && [ -d "../tools/jdk/jdk-17.0.2" ]; then
    export JAVA_HOME="$ROOT/../tools/jdk/jdk-17.0.2"
    ok "使用 portable JDK：$JAVA_HOME"
fi

# Gradle：优先 portable（本机网络受限，wrapper 可能拉不到 distribution）
if [ -x "../tools/gradle-8.7/gradle-8.7/bin/gradle" ]; then
    GRADLE="../tools/gradle-8.7/gradle-8.7/bin/gradle"
    ok "使用 portable Gradle"
elif [ -x "./gradlew" ]; then
    GRADLE="./gradlew"
    warn "使用项目自带 gradlew（首次可能联网下载 Gradle）"
else
    bad "找不到 Gradle"
    exit 1
fi

BUILD_LOG="$(mktemp)"
# release 与 debug 一起构建：只构建 release 的话，debug 产物会停留在上一个版本，
# 复制进 dist 就成了「名字是新的、内容是旧的」——这是最隐蔽的一种串版本。
if ! "$GRADLE" assembleRelease assembleDebug --offline -q >"$BUILD_LOG" 2>&1; then
    bad "构建失败，最后 25 行："
    tail -25 "$BUILD_LOG" | sed 's/^/      /'
    rm -f "$BUILD_LOG"
    exit 1
fi
rm -f "$BUILD_LOG"
ok "assembleRelease + assembleDebug 完成"

APK="app/build/outputs/apk/release/app-release.apk"
if [ ! -f "$APK" ]; then
    # 未签名时产物名不同，Gradle 会加 -unsigned
    APK="app/build/outputs/apk/release/app-release-unsigned.apk"
fi
[ -f "$APK" ] || { bad "找不到构建产物"; exit 1; }

# ---------------------------------------------------------------- 复查产物

step "产物复查"

BT=""
for d in "${ANDROID_HOME:-/nonexistent}/build-tools"/* "$ROOT"/../tools/android-sdk/build-tools/*; do
    if [ -d "$d" ] && { [ -x "$d/apksigner" ] || [ -f "$d/apksigner.bat" ]; }; then
        BT="$d"; break
    fi
done

if [ -n "$BT" ]; then
    AAPT="$BT/aapt"; [ -x "$AAPT" ] || AAPT="$BT/aapt.exe"
    APKSIGNER="$BT/apksigner"; [ -x "$APKSIGNER" ] || APKSIGNER="$BT/apksigner.bat"

    BADGING="$("$AAPT" dump badging "$APK" 2>/dev/null | head -1)"
    APK_CODE="$(printf '%s' "$BADGING" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p")"
    APK_NAME="$(printf '%s' "$BADGING" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")"
    if [ "$APK_CODE" = "$VERSION_CODE" ] && [ "$APK_NAME" = "$VERSION_NAME" ]; then
        ok "APK 版本号 $APK_NAME ($APK_CODE) 与 build.gradle 一致"
    else
        bad "APK 版本号 $APK_NAME ($APK_CODE) 与 build.gradle ($VERSION_NAME/$VERSION_CODE) 不一致"
    fi

    if [ "$SIGNED" -eq 1 ] && [ -f "docs/signing/sage-release-cert.pem" ]; then
        CERT_SHA="$(openssl x509 -in docs/signing/sage-release-cert.pem -noout -fingerprint -sha256 2>/dev/null \
            | sed 's/.*=//; s/://g' | tr 'A-Z' 'a-z')"
        APK_SHA="$("$APKSIGNER" verify --print-certs "$APK" 2>/dev/null \
            | grep -m1 'SHA-256 digest' | sed 's/.*digest: *//; s/://g' | tr 'A-Z' 'a-z')"
        if [ -n "$APK_SHA" ] && [ "$APK_SHA" = "$CERT_SHA" ]; then
            ok "签名指纹与 docs/signing/sage-release-cert.pem 一致"
        else
            bad "签名指纹与仓库公钥证书不一致 —— APK 不是用这把证书签的，不要发布"
            printf '      APK : %s\n      证书: %s\n' "${APK_SHA:-读不到}" "${CERT_SHA:-读不到}"
        fi
    else
        warn "跳过签名校验（未签名构建或缺少公钥证书）"
    fi
else
    warn "找不到 Android build-tools，跳过产物版本与签名复查"
fi

if [ "$FAIL" -gt 0 ]; then
    printf '\n\033[31m产物复查未通过（%d 项），未归档。\033[0m\n' "$FAIL"
    exit 1
fi

# ---------------------------------------------------------------- 归档

step "归档到 dist/candidate（候选区，未验收）"

mkdir -p "$CANDIDATE_DIR"
cp "$APK" "$CANDIDATE_DIR/$OUT_NAME"
ok "$CANDIDATE_DIR/$OUT_NAME"

if [ -f "app/build/outputs/apk/debug/app-debug.apk" ]; then
    DBG_APK="app/build/outputs/apk/debug/app-debug.apk"
    # debug 包也要核对版本号：文件名叫 v1.0.1、内容却是 v1.0.0 是最容易蒙混过关的串版本。
    # 注意变量名不能叫 DBG_NAME —— 那已经是目标文件名了，覆盖掉会把包归档成「dist/1.0.1」。
    DBG_VER_OK=0
    DBG_VER=""
    if [ -n "$BT" ]; then
        DBG_VER="$(printf '%s' "$("$AAPT" dump badging "$DBG_APK" 2>/dev/null | head -1)" \
            | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")"
        [ "$DBG_VER" = "$VERSION_NAME" ] && DBG_VER_OK=1
    else
        DBG_VER_OK=1  # 没有 build-tools 就没法查，只能信任构建产物
    fi
    if [ "$DBG_VER_OK" -eq 1 ]; then
        cp "$DBG_APK" "$CANDIDATE_DIR/$DBG_NAME"
        ok "$CANDIDATE_DIR/$DBG_NAME（debug，debug 签名，不能与 release 互相覆盖）"
    else
        warn "debug 包版本是 ${DBG_VER:-未知}，与 $VERSION_NAME 不符，未归档（请复查 assembleDebug）"
    fi
else
    warn "没有 debug 包，跳过（如需：gradle assembleDebug --offline）"
fi

printf '\n  SHA-256：\n'
(cd "$CANDIDATE_DIR" && sha256sum *.apk | sed 's/^/      /')

# ---------------------------------------------------------------- 后续步骤

step "接下来手动完成五步（脚本不代做）"

cat <<EOF
  1) 提交
       git add -A
       git commit -m "release: $TAG（…）"

  2) 打 annotated tag
       git tag -a $TAG -m "SAGE 按键机 $TAG"

  3) 分两次推（不要用 --tags，避免把别的 tag 一起推上去）
       git push origin master
       git push origin $TAG

  4) GitHub Release（显式写文件名，不要通配）
       POST /repos/<owner>/<repo>/releases            tag_name=$TAG
       POST .../releases/<id>/assets?name=$OUT_NAME   （上传 dist/$OUT_NAME）

  5) 国内网盘（国内用户的主要下载渠道，不能省；由发布者手动上传，工具链不参与）
       把 dist/$OUT_NAME 传上去，链接与提取码见 README「下载」
       用「文件夹分享」而不是单文件分享，链接才会跨版本保持不变
       传完自己下一次，核对 SHA-256
EOF

cat <<EOF

\033[36m────────────────────────────────────────────────\033[0m
候选包已就绪：$CANDIDATE_DIR
正式区没有变化，出问题随时丢弃即可。

下一步：
  1) 真机装上候选包，按 HANDOFF §7 验收（重点：相机拍照、壁纸、返回）
  2) 验收通过 → ./scripts/release.sh --promote
  3) 然后 commit / tag / push / Release（见 docs/RELEASE.md §7）
\033[36m────────────────────────────────────────────────\033[0m
EOF
