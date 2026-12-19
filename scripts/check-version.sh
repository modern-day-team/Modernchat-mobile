#!/usr/bin/env sh
# ============================================================================
# 版本一致性校验（mobile 版）
#
# 基准：buildSrc/src/main/java/Version.kt（Kuikly / Kotlin / Ktor 版本）
#       androidApp/build.gradle.kts 的 versionName / versionCode
#       CHANGELOG.md 最新正式版（形如 ## [1.0.0]）
# 一致要求：
#   1. 根 build.gradle.kts 里所有 Kotlin 插件版本 = Version.kt 的 KOTLIN_VERSION
#   2. KSP 版本 = <KOTLIN_VERSION>-<KSP 修订号>
#   3. wrapper 发行版 = 7.6.3，distributionUrl 走腾讯云镜像（本机 PKIX 问题）
#   4. versionName = CHANGELOG 最新正式版；versionCode 为正整数
#   5. 无密钥 / 签名配置入库（keystore.properties / *.jks / *.keystore）
# ============================================================================
set -eu

fail() {
    echo "::error::$*"
    exit 1
}

VERSION_FILE="buildSrc/src/main/java/Version.kt"
ROOT_BUILD="build.gradle.kts"
APP_BUILD="androidApp/build.gradle.kts"
WRAPPER="gradle/wrapper/gradle-wrapper.properties"
CHANGELOG="CHANGELOG.md"

for f in "$VERSION_FILE" "$ROOT_BUILD" "$APP_BUILD" "$WRAPPER" "$CHANGELOG"; do
    [ -f "$f" ] || fail "缺少文件 $f"
done

# --- 1. Kotlin 插件版本一致 ---
kotlin_version=$(sed -n 's/.*KOTLIN_VERSION *= *"\([^"]*\)".*/\1/p' "$VERSION_FILE" | head -n 1)
[ -n "$kotlin_version" ] || fail "无法从 $VERSION_FILE 读取 KOTLIN_VERSION"

bad=$(grep -n 'kotlin(".*")\.version(' "$ROOT_BUILD" | grep -v "\"$kotlin_version\"" || true)
[ -z "$bad" ] || fail "以下 Kotlin 插件版本与 Version.kt 的 $kotlin_version 不一致：\n$bad"

# --- 2. KSP 版本前缀 = Kotlin 版本 ---
ksp_version=$(grep -n 'devtools.ksp' "$ROOT_BUILD" | sed -n 's/.*version("\([^"]*\)").*/\1/p' | head -n 1)
case "$ksp_version" in
    "$kotlin_version"-*) ;;
    *) fail "KSP 版本 $ksp_version 必须以 Kotlin 版本 $kotlin_version- 开头" ;;
esac

# Kuikly 版本由 KUIKLY_VERSION-KOTLIN_VERSION 拼接，禁止在模块里写死
kuikly_version=$(sed -n 's/.*KUIKLY_VERSION *= *"\([^"]*\)".*/\1/p' "$VERSION_FILE" | head -n 1)
[ -n "$kuikly_version" ] || fail "无法从 $VERSION_FILE 读取 KUIKLY_VERSION"
if grep -rn "core[-a-z]*:$kuikly_version-[0-9]" --include='*.gradle.kts' . 2>/dev/null; then
    fail "检测到写死的 Kuikly 版本，请统一用 Version.getKuiklyVersion()"
fi

# --- 3. Gradle wrapper 版本与镜像 ---
grep -q 'gradle-7\.6\.3-bin\.zip' "$WRAPPER" || fail "Gradle wrapper 版本应为 7.6.3"
grep -q 'mirrors\.cloud\.tencent\.com/gradle/' "$WRAPPER" || fail "Gradle wrapper 应走腾讯云镜像（官方地址 PKIX 失败）"

# --- 4. 应用版本与 CHANGELOG 基准 ---
version_name=$(sed -n 's/.*versionName *= *"\([^"]*\)".*/\1/p' "$APP_BUILD" | head -n 1)
version_code=$(sed -n 's/.*versionCode *= *\([0-9][0-9]*\).*/\1/p' "$APP_BUILD" | head -n 1)
[ -n "$version_name" ] || fail "无法从 $APP_BUILD 读取 versionName"
case "$version_code" in
    ''|*[!0-9]*) fail "versionCode 必须是正整数" ;;
esac
[ "$version_code" -ge 1 ] || fail "versionCode 必须 >= 1"

changelog_base=$(awk '/^## \[[0-9]/{gsub(/[\[\]]/, "", $2); print $2; exit}' "$CHANGELOG")
[ -n "$changelog_base" ] || fail "CHANGELOG.md 缺少正式版条目（形如 ## [1.0.0]）"
[ "$version_name" = "$changelog_base" ] || fail "versionName $version_name 与 CHANGELOG 基准 $changelog_base 不一致"

# --- 5. 禁止密钥入库 ---
if git ls-files 2>/dev/null | grep -E '(^|/)(keystore\.properties|.*\.(jks|keystore))$'; then
    fail "检测到签名密钥配置入库，请从版本控制移除"
fi

echo "版本一致性校验通过：Kotlin $kotlin_version / Kuikly $kuikly_version-$kotlin_version / 应用 $version_name($version_code) / CHANGELOG $changelog_base"
