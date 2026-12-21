#!/usr/bin/env bash
# Build the OhMy Native Installer LSPosed module APK without Gradle.
# Usage (Git Bash): bash module/build.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
export JAVA_HOME=/d/environment/jdk21/jdk-21.0.13+9
JAVA_WIN="D:\\environment\\jdk21\\jdk-21.0.13+9\\bin\\java.exe"
BT_WIN="D:\\environment\\sdk\\build-tools\\36.0.0"
AJ_WIN="D:\\environment\\sdk\\platforms\\android-37.0\\android.jar"
API_WIN="$(cygpath -w "$ROOT/libs/api-82.jar")"
BT=/d/environment/sdk/build-tools/36.0.0
AJ=/d/environment/sdk/platforms/android-37.0/android.jar
WIN() { cygpath -m "$1"; }
WWIN() { cygpath -w "$1"; }

OUT="$ROOT/build"
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/res" "$OUT/apk"

echo "[1/6] javac"
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 \
  -cp "$(cygpath -w "$AJ");$(cygpath -w "$ROOT/libs/api-82.jar")" \
  -d "$OUT/classes" \
  "$ROOT/src/com/ohmy/nativeinstaller/HookEntry.java" \
  "$ROOT/src/com/ohmy/nativeinstaller/ForceNativeFlow.java" \
  "$ROOT/src/com/ohmy/nativeinstaller/V11Hooks.java" \
  "$ROOT/src/com/ohmy/nativeinstaller/CorePatchPrefs.java" \
  "$ROOT/src/com/ohmy/nativeinstaller/CorePatchHooks.java" \
  "$ROOT/src/com/ohmy/nativeinstaller/SettingsActivity.java"

echo "[2/6] d8"
"$JAVA_HOME/bin/jar" cf "$OUT/classes.jar" -C "$OUT/classes" .
"$JAVA_WIN" -cp "$BT_WIN\\lib\\d8.jar" com.android.tools.r8.D8 \
  --release --min-api 28 \
  --classpath "$API_WIN" --lib "$AJ_WIN" \
  --output "$(cygpath -w "$OUT/dex")" \
  "$(cygpath -w "$OUT/classes.jar")"
ls -l "$OUT/dex/classes.dex"

echo "[3/6] aapt2 link (base apk)"
"$BT/aapt2.exe" compile --dir "$ROOT/res" -o "$OUT/res/res.zip"
"$BT/aapt2.exe" link \
  -I "$(WIN "$AJ")" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --min-sdk-version 28 --target-sdk-version 36 \
  -o "$OUT/apk/base.apk" \
  "$OUT/res/res.zip"

echo "[4/6] add classes.dex + assets/xposed_init"
cp "$OUT/dex/classes.dex" "$OUT/apk/classes.dex"
mkdir -p "$OUT/apk/assets"
cp "$ROOT/assets/xposed_init" "$OUT/apk/assets/xposed_init"
(cd "$OUT/apk" && "$JAVA_HOME/bin/jar" uf base.apk classes.dex assets/xposed_init)

echo "[5/6] zipalign"
"$BT/zipalign.exe" -f -p 4 "$OUT/apk/base.apk" "$OUT/apk/unsigned-aligned.apk"

echo "[6/6] sign"
# 签名口令从环境变量读取，不写进仓库；跑之前先 export OHMY_KS_PASS=<口令>
KS_PASS="${OHMY_KS_PASS:?set OHMY_KS_PASS to your keystore/key password}"
KS="$ROOT/ohmyinstaller.keystore"
if [ ! -f "$KS" ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$(cygpath -w "$KS")" \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -alias ohmyinstaller -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=OhMy Native Installer, O=OhMy, C=CN"
fi
mkdir -p "$ROOT/../dist"
FINAL="$ROOT/../dist/OhMyNativeInstaller-v1.9.apk"
"$JAVA_WIN" -jar "$BT_WIN\\lib\\apksigner.jar" sign \
  --ks "$(cygpath -w "$KS")" --ks-pass "pass:$KS_PASS" \
  --key-pass "pass:$KS_PASS" --out "$(cygpath -w "$FINAL")" \
  "$(cygpath -w "$OUT/apk/unsigned-aligned.apk")"
"$JAVA_WIN" -jar "$BT_WIN\\lib\\apksigner.jar" verify --print-certs "$(cygpath -w "$FINAL")" | head -4
echo "Built: $FINAL"
ls -l "$FINAL"
