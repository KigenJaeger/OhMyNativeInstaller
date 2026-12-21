#!/usr/bin/env bash
# Emergency controls for the v1.2 system-framework hooks (system_server). Use only if the phone is
# bootlooping after enabling the 「系统框架」 scope, or to pre-verify recovery paths (status).
# Usage: scripts/rollback-v1.2.sh status|restore-config <backup-dir>|disable-lsposed|enable-lsposed|uninstall-module
set -uo pipefail
export MSYS_NO_PATHCONV=1
ADB=${ADB:-/d/MyAndroid/runtime/runtime/platform-tools/adb.exe}
LSPD_MOD=/data/adb/modules/zygisk_lsposed

case "${1:-status}" in
  status)
    echo "-- root --"; $ADB shell su -c id
    echo "-- lspd module dirs --"; $ADB shell su -c "ls -d /data/adb/modules/*lsposed* 2>/dev/null; ls -la $LSPD_MOD 2>/dev/null"
    echo "-- module installed --"; $ADB shell pm path com.ohmy.nativeinstaller
    ;;
  restore-config)
    BK=${2:?usage: restore-config <backup-dir>}
    $ADB push "$BK/modules_config.db" /data/local/tmp/modules_config.db >/dev/null || exit 1
    $ADB shell su -c "cp /data/local/tmp/modules_config.db /data/adb/lspd/config/modules_config.db && rm -f /data/adb/lspd/config/modules_config.db-wal /data/adb/lspd/config/modules_config.db-shm && chown system:system /data/adb/lspd/config/modules_config.db"
    echo "config restored; restart zygote/system_server to apply (soft reboot that restarts zygote/system_server works; hard reboot also clears temporary root and iptables rules): $ADB reboot"
    ;;
  disable-lsposed)
    $ADB shell su -c "touch $LSPD_MOD/disable" && echo "LSPosed disabled for next zygote/system_server start; remove $LSPD_MOD/disable to re-enable"
    ;;
  enable-lsposed)
    $ADB shell su -c "rm -f $LSPD_MOD/disable" && echo "LSPosed re-enabled for next boot"
    ;;
  uninstall-module)
    $ADB uninstall com.ohmy.nativeinstaller
    ;;
  *)
    echo "usage: $0 status|restore-config <backup-dir>|disable-lsposed|enable-lsposed|uninstall-module"; exit 2 ;;
esac
