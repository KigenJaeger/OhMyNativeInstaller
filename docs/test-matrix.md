# 测试矩阵：OhMy Native Installer v1.4 核心破解开关（降级 / 换签 / 保护名单）

> 测试壳子仅用于验证安装校验行为，包名 `com.ohmy.installertest`（普通包）与 `com.android.ohmyinstallertest`（受保护前缀测试包），不涉及任何真实应用包名。
> 源码：`testapps/`（`src/com/ohmy/installertest/MainActivity.java`、`manifest-template.xml`、`build.sh`）。重建：`bash testapps/build.sh`。
> 产物：`dist/testapps/*.apk`；手机副本：`/sdcard/Download/ohmy-installer-tests/`（可直接点）。
> **测试密钥**（仅供本轮测试，密码均为 `test123456`，有效期 10000 天，RSA 2048）：
> - 密钥 A：`testapps/keys/testkey-a.jks`（别名 `testa`，`CN=OhMy Installer Test Key A`）→ `dist/testapps/keys/testkey-a.jks`
> - 密钥 B：`testapps/keys/testkey-b.jks`（别名 `testb`，`CN=OhMy Installer Test Key B`）→ `dist/testapps/keys/testkey-b.jks`

## 1. 签名证书指纹（apksigner verify 实测）

| 密钥 | 证书 DN | 证书 SHA-256 |
|---|---|---|
| A | CN=OhMy Installer Test Key A, O=OhMy Test Only, C=CN | `090e8ad1a4fa7d1f9779af8b1d36800936856572bad8bc6b90b1e20a44834f6e` |
| B | CN=OhMy Installer Test Key B, O=OhMy Test Only, C=CN | `8ba9375efe3100ea81a17e90e9549552cbbdf6ff234fe666b6115c93dca5073e` |

壳子 App 打开后会直接显示当前安装实例的「版本名 / versionCode / 签名证书 SHA-256（短码）」，可直观确认装的是哪一份。

## 2. APK 清单（sha256 来自 `dist/testapps/SHA256SUMS.txt`）

| 文件 | 包名 | versionName | versionCode | 签名 | sha256 |
|---|---|---|---|---|---|
| `OhMyTest-A-1.0.0-vc1.apk` | com.ohmy.installertest | 1.0.0 | 1 | A | `4c929106779156f03c781da9686a84b0b607e9c953d131451b645d07cc873609` |
| `OhMyTest-A-2.0.0-vc2.apk` | com.ohmy.installertest | 2.0.0 | 2 | A | `2ade82ac7784757a9fbad5b6293c223b6a4136dabf9855424d1b479d81d8de64` |
| `OhMyTest-B-3.0.0-vc3.apk` | com.ohmy.installertest | 3.0.0 | 3 | B | `2c3edb4d09dca5e92a7129f750dc491990e052c93a36efeb441d6fbc29102b12` |
| `OhMyTest-B-0.9.0-vc1.apk` | com.ohmy.installertest | 0.9.0 | 1 | B | `21480f5057b7ff620bf7891225c55c842ffb7734dd96bdc1bf501109872602cd` |
| `OhMyTest-Protected-A-1.0.0-vc1.apk` | com.android.ohmyinstallertest | 1.0.0 | 1 | A | `140b9f87609f937e16dfb8edaa8402fd335f86be771156f4d7ac5105f6db31a9` |
| `OhMyTest-Protected-A-2.0.0-vc2.apk` | com.android.ohmyinstallertest | 2.0.0 | 2 | A | `de2b919dc48aa85808e923536f43cced807e2ec24d70ef6444127a277d284307` |
| `OhMyTest-Protected-B-3.0.0-vc3.apk` | com.android.ohmyinstallertest | 3.0.0 | 3 | B | `dccc9f8e56e9738cb0c78d7af78a49ff5461efe48f837d101fe69974f498825a` |

全部 APK 已用 `apksigner verify --print-certs` 与 `aapt2 dump badging` 校验通过（包名、版本、签名证书与上表一致）。

## 3. 前置条件

1. 机主已在 LSPosed 中给本模块勾选「系统框架（android）」+「软件包安装器」，并重启手机。机主手机上是**软重启**（不重开内核，只重启 zygote / system_server 一类）：只要真正重启了 zygote / system_server，LSPosed 就会读取作用域并注入 system_server；内核 / failsafe 还在，临时 root 一般仍在（不用重新激活 LSPrivilege），iptables 规则预期也保留——届时只读核实即可（`bash scripts/installer-network-block.sh status`），不要假设已失效。若软重启工具只重启了 surfaceflinger 等而未重启 zygote / system_server，日志会看不到 `loaded: pkg=android`，需改为真正重启 zygote / system_server 或硬重启（由机主操作；硬重启后临时 root 失效、iptables 规则需重新 apply）。
2. 打开模块 App（桌面「OhMy Native Installer」，v1.4 Muse 蓝色界面），按场景切换开关；开关改动在下一次点安装时生效，无需重启。
3. 用手机文件管理器逐个点 `/sdcard/Download/ohmy-installer-tests/` 下的 APK 安装（不要用 `adb install`，adb install 的校验路径可能不同且不走界面）。
4. 想恢复初始状态：在系统设置里卸载测试 App（包名 `com.ohmy.installertest` 或 `com.android.ohmyinstallertest`），或电脑 `adb uninstall com.ohmy.installertest`。

查看日志（只读，需临时 root）：`adb shell su -c "cat /data/adb/lspd/log/modules_*.log" | grep OhMyNativeInstaller`。
也可以 `adb logcat -d | grep -E "INSTALL_FAILED|PackageInstaller"` 辅助看失败码。

失败码速查：`INSTALL_FAILED_VERSION_DOWNGRADE = -25`、`INSTALL_FAILED_UPDATE_INCOMPATIBLE = -7`（系统安装对话框通常显示「安装失败」/「应用未安装」之类的通用提示，具体名字以 AOSP v2 文案为准；以日志里的方法调用和 App 是否变化为准）。

## 4. 场景矩阵

| # | 起始状态（已装） | 点的 APK | 开关状态（降级 / 换签 / testOnly） | 预期结果 | LSPosed 日志关键字（`OhMyNativeInstaller`） |
|---|---|---|---|---|---|
| 0a | 无 | A-1.0.0-vc1 | 全关（或任意） | **成功**，装上 1.0.0 / code 1 / 签名 A | 无 hook 绕过日志（首次安装不触发降级/签名校验） |
| 0b | A-1.0.0-vc1 | A-2.0.0-vc2 | 全关 | **成功**正常升级 → 2.0.0 / code 2 / 签名 A | 不出现 `isDowngradePermitted -> true` / `checkDowngrade bypassed` / `verifySignatures -> true (bypass)` |
| 0c | A-2.0.0-vc2 | A-1.0.0-vc1 | 全部关闭 | **失败** `INSTALL_FAILED_VERSION_DOWNGRADE (-25)`；仍为 2.0.0 | 无 `bypass` 日志（开关关） |
| 0d | A-2.0.0-vc2 | B-3.0.0-vc3 | 全部关闭 | **失败** `INSTALL_FAILED_UPDATE_INCOMPATIBLE (-7)`；仍为 A 2.0.0 | 无 `verifySignatures -> true (bypass)` 日志 |
| 1a | A-2.0.0-vc2 | A-1.0.0-vc1 | 开 / 关 / 任意 | **成功**降级 → 1.0.0 / code 1 / 签名 A | `isDowngradePermitted -> true (bypass), installFlags=...`、`checkDowngrade bypassed (-25): pkg=com.ohmy.installertest` |
| 1b | A-2.0.0-vc2 | B-3.0.0-vc3 | 开 / 关 / 任意 | **仍失败** `-7`（换签未开） | 仅降级相关，无 `verifySignatures -> true` |
| 2a | A-1.0.0-vc1 或 A-2.0.0-vc2 | B-3.0.0-vc3 | 关 / 开 / 任意 | **成功**换签覆盖（保留数据；点击计数若之前点过应保留）；App 显示 3.0.0 / code 3 / 签名 B 短码 `8BA9375E...` | `verifySignatures -> true (bypass): pkg=com.ohmy.installertest` |
| 2b | B-3.0.0-vc3 | A-1.0.0-vc1 | 开(降级) / **关**(换签) | **失败** `-7`（签名不一致、换签关） | 可能先因降级放行，再在 `verifySignatures` 失败；无 bypass 成功日志 |
| 3a | A-2.0.0-vc2 | B-0.9.0-vc1 | 开 / 开 / 任意 | **成功**（降级 + 换签同时生效）→ 0.9.0 / code 1 / 签名 B | `isDowngradePermitted -> true (bypass)`、`checkDowngrade bypassed (-25)`、`verifySignatures -> true (bypass)` |
| 3b | B-3.0.0-vc3 | B-0.9.0-vc1 | 开(降级) / 关(换签) | **成功**降级（同签名 B，只需降级） | `checkDowngrade bypassed (-25)`；无 sig bypass 日志 |
| 3c | B-3.0.0-vc3 | B-0.9.0-vc1 | 关(降级) / 开(换签) | **失败** `INSTALL_FAILED_VERSION_DOWNGRADE (-25)`（同签名，只需降级） | 无 `isDowngradePermitted -> true`；签名本来就一致 |
| 4a | 无 | Protected-A-1.0.0-vc1 | 全开 | **成功**首次安装（保护名单只拦绕过，不拦正常安装） | 无绕过日志 |
| 4b | Protected-A-1.0.0-vc1 | Protected-A-2.0.0-vc2 | 全开 | **成功**正常升级（同签名 A、版本更高） | 无绕过日志（校验本来就通过） |
| 4c | Protected-A-2.0.0-vc2 | Protected-B-3.0.0-vc3 | 降级开 / 换签开 | **仍失败** `-7`（保护名单跳过绕过） | `sig bypass skipped (protected/unknown): pkg=com.android.ohmyinstallertest` |
| 4d | Protected-A-2.0.0-vc2 | Protected-A-1.0.0-vc1 | 降级开 / 任意 | **仍失败** `-25`（保护名单跳过绕过） | `downgrade bypass skipped (protected/unknown): com.android.ohmyinstallertest` |
| 5 | 任意 | 无 testOnly APK | 开关 `enable_testonly_bypass` 开/关 | **无任何行为变化**（v1.4 占位，未实现） | 无相关日志；界面该卡片注明「占位」 |

说明：
- 换签成功后（2a/3a），测试包已属于签名 B；想回到签名 A 验证，可在「换签开 + 降级开」下点 A-2.0.0-vc2（签名不同且 code 更低）回到 A 签名，或先手动卸载 `com.ohmy.installertest` 再重来。
- 保护名单测试包 `com.android.ohmyinstallertest` 安装后和普通 App 一样在桌面出现；测完建议手动卸载（`adb uninstall com.android.ohmyinstallertest`）。
- 场景 4c/4d 直接验证模块的 `isProtected()` 生效；如需验证 `sharedUser` 跳过，需要额外构造 sharedUserId 包（v1.4 未提供，可从日志/源码知该分支会输出 `sig bypass skipped (sharedUser)`）。

## 5. 开机后首先看的 LSPosed 日志（只读）

重启（软重启需真正重启 zygote / system_server；硬重启同样可以）并在 LSPosed 里勾好「系统框架」后，`modules_*.log` 应出现（模块版本 v1.4，tag `OhMyNativeInstaller`）：

```
loaded: pkg=android process=android
hook installed: com.android.server.pm.PackageManagerServiceUtils.checkDowngrade(5)
hook installed: com.android.server.pm.PackageManagerServiceUtils.isDowngradePermitted(2)
hook installed: com.android.server.pm.PackageManagerServiceUtils.verifySignatures(7)
system_server core-patch hooks installed (all switches default OFF)
```

没看到 `pkg=android` 日志 = 作用域没勾上、或软重启工具没有真正重启 zygote / system_server（请让机主真实重启 zygote / system_server 或硬重启，不要由助手自行重启/改配置）；只有 `loaded: pkg=com.android.packageinstaller` = 系统框架未注入（此时开关不会生效，但原生安装器功能仍正常）。
若出现 `prefs read FAILED`，说明 XSharedPreferences 读取失败，按日志里的异常再排查（此时所有开关按关闭处理，不会破坏安装）。

## 6. 本轮验证边界

- **已实测（电脑侧）**：所有测试 APK 编译/签名/`apksigner verify`/`aapt2 dump badging` 通过，sha256 与证书指纹已记录；`bash testapps/build.sh` 可重复构建；`bash module/build.sh` 构建 v1.4 通过；APK 已推到手机 `/sdcard/Download/ohmy-installer-tests/`。
- **未实测（需机主手动）**：真机上表 0a–4d 各场景结果（需勾「系统框架」+重启后由机主点 APK；软重启后临时 root 与 iptables 规则预期仍在，届时只读核实）；模块 v1.4 蓝色界面实际视觉/动效（未截屏，无法在不切前台的情况下截图）。

## 7. 真机实测结果（2026-12-21，模块 v1.6–v1.8 日志只读复盘）

已确认：
- **同签降级成功**：B-3.0.0-vc3 → B-0.9.0-vc1，v1.6+ 日志 `prefs: key=enable_downgrade value=true source=global`、`isDowngradePermitted -> true (bypass)`（v1.7 及之前由该 hook 放行；v1.8 起改由 checkDowngrade 放行）。
- **同版本不同签名覆盖成功**：B-0.9.0-vc1 → A-1.0.0-vc1，日志 `verifySignatures mismatch: pkg=com.ohmy.installertest code=-7 switch=true` → `verifySignatures -> true (bypass)` → `checkCapability -> true (bypass): capability=1` → `verifySignatures mismatch … -> true (bypass)`，安装成功、数据保留（firstInstallTime 10:38:36 未变）。
- **受保护前缀包正常首装成功**：`com.android.ohmyinstallertest` Protected-B-3.0.0-vc3，首次安装成功（11:50:41），无绕过日志。
- **受保护前缀换签被拦**：`com.android.ohmyinstallertest` 换签尝试报 `verifySignatures mismatch … code=-7 switch=true` 后 `sig bypass skipped (protected/unknown): pkg=com.android.ohmyinstallertest`，失败 `-7`，原包保持 B-3.0.0。
- **降级保护缺口（v1.8 修复）**：v1.7 日志中受保护包同样出现 `isDowngradePermitted -> true (bypass)`；v1.8 已删除该 hook，保护判断只留在 `checkDowngrade(5)`，对受保护/未知包抛 `-25` 并记录 `downgrade bypass skipped (protected/unknown)`（该修复本身待在软重启后验证）。

仍待机主手动验证（升级 v1.8 → 打开模块 App 刷新路径 → 软重启后）：
- **3a 降级 + 换签同时**：先点 `OhMyTest-B-3.0.0-vc3.apk` 升到 3.0.0/B，再点 `OhMyTest-A-1.0.0-vc1.apk`（降级且跨签）；v1.8 预期日志 `checkDowngrade caught -25 -> bypass (downgrade)` + `verifySignatures/checkCapability bypass`。
- **关开关行为（0c/0d/2b）**：两开关关；B-3.0.0 覆盖 A 应失败 `-7`（日志 `verifySignatures mismatch … switch=false`，无 bypass）；A-2.0.0 → A-1.0.0 应失败 `-25`，版本保持 2.0.0/A。
- **4d 受保护同签降级**：卸载当前 Protected-B-3.0.0 → 装 Protected-A-1.0.0-vc1 → 装 Protected-A-2.0.0-vc2 → 点 Protected-A-1.0.0-vc1；v1.8 预期失败 `-25`，日志 `checkDowngrade caught -25: pkg=com.android.ohmyinstallertest` → `downgrade bypass skipped (protected/unknown)`。
- **testOnly 占位**：无测试包，未测。


## 8. 全量复测结果（2026-12-21 12:00–12:05，模块 v1.9 / 核心破解逻辑同 v1.8，软重启后）

> 开关均已由机主在模块 App 中实际切换；以下日志原文均来自 `/data/adb/lspd/log/modules_2026-12-21T11:59:27.509711.log`，窗口/安装时间线来自 `logcat -b events`，包状态来自 `dumpsys package`。

**开机加载**：`11:59:29` system_server 输出 `loaded: pkg=android process=android`、`checkDowngrade(5)` / `verifySignatures(7)` / `SigningDetails.checkCapability(2)` / `InstallPackageHelper.preparePackage(1)` hook installed（不再安装 `isDowngradePermitted`）。

### 已通过
| 项 | 操作/结果 | 关键日志 |
|---|---|---|
| ① 受保护包同签降级被拦 | 先卸载旧保护测试包；`12:01:20` 装 Protected-A-1.0.0-vc1，`12:01:47` 升级 Protected-A-2.0.0-vc2；`12:01:50` 点 Protected-A-1.0.0-vc1 → 失败 `-25`，包保持 2.0.0/A | `12:01:50.792 checkDowngrade -25: pkg=com.android.ohmyinstallertest switch=true` → `downgrade bypass skipped (protected/unknown): com.android.ohmyinstallertest` |
| ② 降级 + 换签同时成功 | 普通测试包重置为 B-3.0.0-vc3（`firstInstallTime 12:02:37`）后，在降级/换签双开时点 `A-1.0.0-vc1`：`12:03:49` 起，`12:04:06` 成功完成（通知回调），覆盖为 A-1.0.0-vc1、数据保留 | `checkDowngrade -25: pkg=com.ohmy.installertest switch=true` → `checkDowngrade bypassed (-25)`；`prefs: key=enable_sig_bypass value=true` → `verifySignatures mismatch … code=-7 switch=true` → `verifySignatures -> true (bypass)` → `checkCapability -> true (bypass): capability=1` → 第二次 `verifySignatures … -> true (bypass)` |
| ③ 关闭开关：跨签升级被拒 `-7` | 当前 A-1.0.0-vc1；`12:04:24` 关换签后点 `B-3.0.0-vc3` → 失败 `-7`，包保持 A-1.0.0 | `12:04:40.532 prefs: key=enable_sig_bypass value=false` → `verifySignatures mismatch: pkg=com.ohmy.installertest code=-7 switch=false`（无 bypass） |
| ③ 关闭开关：同签升级成功 | `12:04:57` 点 `A-2.0.0-vc2`（同签 A、版本更高）→ `12:05:14/15` 成功装到 2.0.0/A | 无任何 bypass 日志（`checkDowngrade` 不抛 `-25`） |
| ③ 关闭开关：降级被拒 `-25` | `12:05:23` 点 `A-1.0.0-vc1` → 失败；包保持 A-2.0.0-vc2（lastUpdateTime 12:05:14） | `12:05:24.298 prefs: key=enable_downgrade value=false`；无 `bypassed`/`bypass skipped` 日志（开关关闭按原样抛 `-25`） |
| 额外：关闭换签时受保护包跨签升级也失败 | `12:01:56` 点 Protected-B-3.0.0-vc3 → `12:02:13` 失败 `-7`，保护包保持 Protected-A-2.0.0 | `12:02:13.109 prefs: key=enable_sig_bypass value=false` → `verifySignatures mismatch: pkg=com.android.ohmyinstallertest code=-7 switch=false` |

### 当前最终状态（12:05 之后只读）
- `settings get global`：`ohmy_corepatch_enable_downgrade=0`、`ohmy_corepatch_enable_sig_bypass=0`、`ohmy_corepatch_enable_testonly_bypass=0`；`ohmyinstaller_testonly_enabled=null`。
- `com.ohmy.installertest`：`versionCode=2 / versionName=2.0.0 / lastUpdateTime 12:05:14 / firstInstallTime 12:02:37 / 签名 A [f11c2e]`。
- `com.android.ohmyinstallertest`：`versionCode=2 / versionName=2.0.0 / firstInstallTime 12:01:20 / lastUpdateTime 12:01:47 / 签名 A [f11c2e]`。
- 模块 `com.ohmy.nativeinstaller`：`versionCode=10 / versionName=1.9`，`lastUpdateTime 11:58:12`。
- 测试包列表齐全（`/sdcard/Download/ohmy-installer-tests/` 7 个 APK + keys + SHA256SUMS）。

### 未测 / 异常
- `enable_testonly_bypass`（占位，未实现）无测试包，未测。
- 降级关闭时 hook 不打印 `checkDowngrade` 日志属设计（开关关闭静默放行原异常），失败由版本未变确认；未抓到 UI 文案原文（未切前台）。
- 无 hook error / `PackageManagerException` 以外的异常堆栈；两次失败均为系统预期错误码（`-7` 签名不一致、`-25` 降级）。

### 剩余风险与回滚
- 风险：核心破解 hook 位于 `system_server`；若未来系统 OTA 改动 `PackageManagerServiceUtils` 方法签名，hook 会失败并记 `hook FAILED`（fail-safe 原逻辑，不阻断正常安装）。受保护前缀/系统包仍按原样抛出 `-7`/`-25`；但 `verifySignatures`/`checkCapability` 是全局放行，只建议在需要时开启，测完/日常保持关闭。
- 回滚（任选）：在 LSPosed 管理器关闭本模块的「系统框架」或整模块作用域并软重启/重启；或在模块 App 关闭三个开关；或 `adb shell settings put global ohmy_corepatch_enable_downgrade 0; adb shell settings put global ohmy_corepatch_enable_sig_bypass 0`（立即生效，hook 读取时按关闭处理）。
