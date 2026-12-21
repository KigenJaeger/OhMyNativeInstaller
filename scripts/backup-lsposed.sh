#!/usr/bin/env bash
# Backup LSPosed config + installed module APK before touching 「系统框架」 scope (v1.2 prep).
# Usage: scripts/backup-lsposed.sh
set -uo pipefail
export MSYS_NO_PATHCONV=1
ADB=${ADB:-/d/MyAndroid/runtime/runtime/platform-tools/adb.exe}
HERE="$(cd "$(dirname "$0")/.." && pwd)"
STAMP=$(date +%Y%m%d-%H%M%S)
OUT="$HERE/backup/pre-v1.2-$STAMP"
mkdir -p "$OUT"
for f in modules_config.db modules_config.db-wal modules_config.db-shm; do
  $ADB exec-out su -c "cat /data/adb/lspd/config/$f" > "$OUT/$f" 2>/dev/null || true
done
$ADB shell su -c "ls -la /data/adb/lspd/config /data/adb/modules" > "$OUT/file-list.txt" 2>&1 || true
$ADB shell pm path com.ohmy.nativeinstaller > "$OUT/module-path.txt" 2>&1 || true
APK=$($ADB shell pm path com.ohmy.nativeinstaller | tr -d '\r' | sed 's/^package://')
if [ -n "$APK" ]; then
  $ADB pull "$APK" "$OUT/OhMyNativeInstaller-installed.apk" >/dev/null 2>&1 || true
fi
echo "saved to $OUT"
ls -la "$OUT"
