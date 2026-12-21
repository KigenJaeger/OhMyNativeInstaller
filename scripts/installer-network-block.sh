#!/usr/bin/env bash
# v1.1 network layer: block com.android.packageinstaller (uid 10129) from opening any socket,
# via iptables/ip6tables owner match on OUTPUT. Reversible. Rules do NOT survive a hard reboot
# (kernel reboot; temporary root also resets then). On the owner's soft reboot (zygote/system_server
# restart only, kernel stays) rules and temporary root are expected to remain -- verify with
# `status` instead of assuming. Usage: installer-network-block.sh apply|remove|status
set -uo pipefail
export MSYS_NO_PATHCONV=1
ADB=${ADB:-/d/MyAndroid/runtime/runtime/platform-tools/adb.exe}
UIP=10129
RULE4="-m owner --uid-owner $UIP -j REJECT"

case "${1:-status}" in
  apply)
    $ADB shell su -c "iptables -C OUTPUT $RULE4 2>/dev/null || iptables -I OUTPUT 1 $RULE4"
    $ADB shell su -c "ip6tables -C OUTPUT $RULE4 2>/dev/null || ip6tables -I OUTPUT 1 $RULE4"
    echo "applied (uid $UIP)"; "$0" status ;;
  remove)
    $ADB shell su -c "iptables -D OUTPUT $RULE4 2>/dev/null; ip6tables -D OUTPUT $RULE4 2>/dev/null"
    echo "removed (uid $UIP)"; "$0" status ;;
  status)
    echo "-- iptables OUTPUT --"; $ADB shell su -c "iptables -S OUTPUT"
    echo "-- ip6tables OUTPUT --"; $ADB shell su -c "ip6tables -S OUTPUT" ;;
  *) echo "usage: $0 apply|remove|status"; exit 2 ;;
esac
