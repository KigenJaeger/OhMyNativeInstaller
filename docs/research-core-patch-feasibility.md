# 核心破解（降级/覆盖安装等）+ 遥测阻断 可行性调研

设备：moto X70 Air Pro（XT2603-1，国行 retcn，Android 17，A171WVH.21-57-17）
环境：LSPosed 2.2.1 正常；当前模块 `OhMyNativeInstaller` v1.0 仅作用域 `com.android.packageinstaller`（进程 uid `u0_a129`，不是 system uid），hook `MotoUtils.shouldUseNativeFlowForPackage` → 强制走 AOSP v2 原生安装流程（`InstallLaunch` / `UninstallLaunch`）。root 为 LSPrivilege 临时方案（重启失效，su 为 shell uid 2000 时权限受限）。
日期：2026-12-21。状态：**调研，未改代码、未安装任何东西**。以下 Android 17 系统侧源码来自从本机 `services.jar` 反编译出的 `_probe/svc_src/*.java`，安装器侧来自 `_probe/jadx_out/sources`。

> 重启方式补充（2026-12-21）：机主手机上都是**软重启**（不重开内核，只重启 zygote / system_server 一类）。LSPosed 作用域在 system_server 启动时读取，软重启真正重启了 zygote / system_server 即可注入，日志照旧看 `/data/adb/lspd/log/modules_*.log`；软重启下内核 / failsafe 仍在，临时 root 一般仍在（不必重新激活 LSPrivilege），iptables 规则预期保留，届时只读核实即可；若软重启工具只重启了 surfaceflinger 等导致日志无注入，则提示用户真正重启 zygote / system_server 或硬重启，不自行重启/改配置。本文中「重启失效」均指硬重启或内核重开。

---

## 0. 一句话结论

- **降级安装**：系统校验在 `system_server`（`com.android.server.pm.*`），安装器进程内**改不了**（`PackageInstallerService.createSessionInternal` 会把普通调用者的 `0x100000` 标志清掉）。要支持必须让模块新增 **「系统框架」作用域** hook `PackageManagerServiceUtils` / `InstallPackageHelper`，或走 root/adb shell 的 `pm install -r -d`（临时方案，不能从 UI 触发）。= **中等难度，中风险**。
- **不同签名覆盖安装**：核心只需 hook `PackageManagerServiceUtils.verifySignatures(...)` 让它返回 true；但同样必须进 `system_server`。= **难度中等（hook 本身极易），风险中高**（system_server 崩溃会卡开机动画/重启；换签后数据、Keystore、账号、签名权限可能异常）。
- **testOnly / 低 targetSdk / 未知来源**：属于安装器/会话参数层面，部分可在本模块（packageinstaller 进程）内做，但 `testOnly` 标志会被 `PackageInstallerService` 按 `INSTALL_TEST_ONLY_PACKAGE` 权限清掉，需要实测或仍走 system_server；未知来源 AppOps 校验在安装器进程内，**容易**。= **易～中，低风险**。
- **遥测阻断**：安装器侧**已随原生流程自动阻断绝大部分**——Moto 流程的 3 个 lenovomm 联网接口（备案查询 / 安全云查 / 推荐应用，后两者带 OAID `user-info`）与本地安全引擎调用全在 Moto 类里，走 AOSP v2 原生流程后不再执行；原生流程自身**无任何网络请求/第三方 SDK**，只有一个系统级 StatsLog 本地埋点 atom 1320（`PiaStagesLatencyTracker.stopRecordingAndLog()`，仅 sessionId/阶段耗时，不含包名/账号/设备标识，不出设备），可用 1 个零风险 hook 关掉（见 §7）。系统级 Moto/Lenovo/Play Protect 遥测不在本模块作用域，要另做且需用户授权。= **安装器侧：Moto 段已阻断，原生 stats 埋点可选清掉；系统级需另立项**。

---

## 1. 系统安装校验点（Android 17 AOSP，反编译自本机 services.jar）

| 能力 | 关键类/方法（文件:行） | 逻辑 | 调用方 |
|---|---|---|---|
| 版本降级 | `PackageManagerServiceUtils.checkDowngrade(long j, int i, String[] strArr, int[] iArr, PackageInfoLite packageInfoLite)`（`_probe/svc_src/com.android.server.pm.PackageManagerServiceUtils.java:878`） | 若 `packageInfoLite.getLongVersionCode() < j` → 抛 `PackageManagerException(-25, "Update version code ... is older than current ...")`（`INSTALL_FAILED_VERSION_DOWNGRADE`）；同版本比 revisionCode / split revision | `InstallPackageHelper.verifyReplacingVersionCode`（`InstallPackageHelper.java:2814`，检测在 2860/2873/2891） |
| 是否允许降级 | `PackageManagerServiceUtils.isDowngradePermitted(int i, boolean z)`（`PackageManagerServiceUtils.java:617`） | `(installFlags & 128)!=0`（`INSTALL_ALLOW_DOWNGRADE`）且 `（Build.IS_DEBUGGABLE \|\| z(app debuggable) \|\| (installFlags & 1048576)!=0）` | 同上；`0x100000` 标志由 `PackageInstallerService.createSessionInternal`（`PackageInstallerService.java:666-670`）只给 `Build.IS_DEBUGGABLE \|\| isSystemOrRoot(callingUid)` 的调用者 → **普通应用/packageinstaller 拿不到**，故仅靠安装器改 session flag 无法在 user build 降级；adb shell（uid 2000，isSystemOrRootOrShell 在别处放行）用 `pm install -d` 可以 |
| 系统预装 App 降级 | `InstallPackageHelper.java:2875-2900` | 即使允许降级，若 `packageLPr.isSystem()` 且 `!Build.IS_DEBUGGABLE && !pkg.isDebuggable()` → 仍 `checkDowngrade` 对比预装版本，抛 -25 "System app: ... cannot be downgraded to older than its preloaded version..." | 同上 |
| APEX 降级 | `InstallPackageHelper.verifyReplacingVersionCodeForApex`（`InstallPackageHelper.java:2920` 附近） | -25 "Downgrade of APEX package ... is not allowed" | 同上 |
| 签名不一致 | `PackageManagerServiceUtils.verifySignatures(PackageSetting, SharedUserSetting, PackageSetting, SigningDetails, boolean z, boolean z2, boolean z3)`（`PackageManagerServiceUtils.java:335`） | 检查 `checkCapability(...,1)/(...,8)`、`matchSignatureInSystem`、`matchSignaturesCompat`、`matchSignaturesRecover`、`hasAncestorOrSelf`；不匹配 → `Settings$$ExternalSyntheticBUOutline0.m("Existing package ", packageName, " signatures do not match newer version; ignoring!", -7)`（`INSTALL_FAILED_UPDATE_INCOMPATIBLE`） | ① `InstallPackageHelper.java:2038`（新装/更新准备，失败转 `PrepareFailure`）；② `ReconcilePackageUtils.reconcilePackages`（`ReconcilePackageUtils.java:131`） |
| keySet 升级 | `KeySetManagerService.shouldCheckUpgradeKeySetLocked` / `checkUpgradeKeySetLocked`（`InstallPackageHelper.java:2033-2037`） | 若包声明 `upgrade-certificate-sets` 且不匹配 → -7 "upgrade keys do not match..."；仅影响 key rotation 应用 | 同上 |
| sharedUserId 签名 | `verifySignatures` 内部（`PackageManagerServiceUtils.java:363-410`） | 加入共享 uid 时要求签名与 sharedUser 一致 | 同上 |
| 权限冲突 | `InstallPackageHelper.java:2072-2120` | 新 APK 若重新声明别人的权限/权限组且签名不符 → -112 / -126 / -127（覆盖安装带原包声明的权限也会撞） | 同上 |
| 测试包 testOnly | `InstallPackageHelper.java:1944` | `packageFromPackageLite.isTestOnly() && (installFlags & 4)==0` → `PrepareFailure(-15, "Failed to install test-only apk. Did you forget to add -t?")`；且 `PackageInstallerService.java:657-659` 若调用者没有 `android.permission.INSTALL_TEST_ONLY_PACKAGE` 会把 `installFlags` 的 4 清掉 | 同上 |
| targetSdk 过低 | `InstallPackageHelper.java:1911-1918` | `targetSdkVersion < PackageManagerService.MIN_INSTALLABLE_TARGET_SDK` → `PrepareFailure(-29, "App package must target at least SDK version ...")`；若 `installFlags & 16777216`（或 testOnly）则跳过此检查；`PackageInstallerService.java:738-740` 会清掉非 system/root/shell 的 16777216 | 同上 |
| 最低签名方案 | `InstallPackageHelper.assertPackageIsValid`（`InstallPackageHelper.java:4577`）→ `ScanPackageUtils.assertMinSignatureSchemeIsValid(androidPackage, i)`（知道就行） | 新版 targetSdk 要求 APK 至少 v2/v3 签名；不能靠 verifySignatures hook 绕过 | 扫描阶段 |
| 未知来源（侧载） | 安装器进程内：`InstallRepository.performPreInstallChecks` → 未知来源阶段 + `InstallLaunch` 的 `AppOpsManager.startWatchingMode(OP_REQUEST_INSTALL_PACKAGES, ...)`（`_probe/jadx_out/sources/com/android/packageinstaller/v2/ui/InstallLaunch.java` 与 `.../model/InstallRepository.java`） | 检查发起方 App 的 `REQUEST_INSTALL_PACKAGES` AppOps；不通过弹「允许来自此来源的应用」 | 仅 UI 层 |
| 安装校验/Play Protect | `InstallRepository` 验证阶段（`PackageInstaller` 的 verification 回调 / `InstallViewModel` track stage） | 系统验证器结果（可选 "仍要安装"）；未深挖 | 安装器 + 系统 |

> 说明：`INSTALL_FAILED_OLDER_SDK`（minSdk 高于系统）不在上面 5 个反编译类里（在解析/扫描阶段，推测 `ParsedPackage`/`ScanPackageUtils` 或 `PackageManagerServiceUtils` 其它方法），**本次未定位到确切行**；静态分析上它属于解析层硬校验，hook 面更散，列为不可行/不建议。

---

## 2. 逐项可行性评估

### 2.1 降级安装（versionCode 更低仍可覆盖）

- **原理**：安装时 `InstallPackageHelper.verifyReplacingVersionCode(PackageInfoLite, long, int)`（`InstallPackageHelper.java:2814`）对同包已安装版本调用 `PackageManagerServiceUtils.checkDowngrade`，低版本抛 -25。`isDowngradePermitted` 只放行 debuggable ROM/App 或 `installFlags & 128 && & 0x100000`；`0x100000` 只给 system/root（`PackageInstallerService.java:667`），非 debuggable 普通 App 降级一律被拦。
- **可行路径**：
  1. **system_server hook（推荐但要加作用域）**：hook `com.android.server.pm.PackageManagerServiceUtils.isDowngradePermitted(int, boolean)` 直接 `return true`（或 `checkDowngrade` 空实现）。优点：一处即可放行所有降级（含系统 App 预装版本检查，因为 2875-2900 的 `checkDowngrade` 也会被跳过？注意其外层在允许降级分支内仍调用 checkDowngrade——需要同时 hook `checkDowngrade` 或让它 no-op，最稳是 hook `checkDowngrade` 两个重载直接返回）。风险：作用域扩到「系统框架」，写错签名/类名找不到时 hook 失败不影响开机（LSPosed 会跳过），但 hook 回调内异常可能导致 system_server 崩溃重启。
  2. **仅 installer 侧**：不可行。因为 `0x100000` 被 system_server 按调用 uid 清掉；且 `checkDowngrade` 在 PMS 内执行。
  3. **root/adb 兜底**：`su -c pm install -r -d <apk>`（调用者 uid 2000/0，可拿 0x100000 + 128）。但需临时 root（重启失效）+ 命令行，不是「点 APK 就能降级」的体验，只适合作为手动救急。
- **分级**：中（需新作用域）；风险：中。**建议**：若用户要「点安装器就能降级」，做 system_server hook；否则不做。

### 2.2 覆盖安装签名不一致（不同签名覆盖同包名）

- **原理**：`PackageManagerServiceUtils.verifySignatures`（`PackageManagerServiceUtils.java:335`）返回 false → 调用方抛 -7。
- **可行路径**：hook `com.android.server.pm.PackageManagerServiceUtils.verifySignatures` 直接 `return true`（或 hook `InstallPackageHelper` 的调用点不现实，因为还有 `ReconcilePackageUtils.reconcilePackages` 第二处调用 `ReconcilePackageUtils.java:131`，两个都走 `verifySignatures`，所以 hook 该静态方法覆盖面最好）。
  - 注意：`KeySetManagerService.checkUpgradeKeySetLocked`（key rotation 应用）在 verifySignatures 之前单独检查（`InstallPackageHelper.java:2033`），如用户只覆盖普通 App 不受影响；也需同时 hook 才能覆盖全部。
  - `doesSignatureMatchForPermissions`（`InstallPackageHelper.java:2482`）用于权限冲突检查，如覆盖的修改版 APK 重新声明了原包/系统权限，可能仍报 -112/-126/-127；与签名替换无关的常规包不触发。
  - 新包必须带 v2+ 签名（`assertMinSignatureSchemeIsValid`）。
- **副作用/风险**：
  - 安装器会保留旧数据（`-r` 语义），但新 App 与原签名关联的 Keystore 密钥、账号 token、签名级权限、与其他 App 的共享签名校验都会失效（App 自身若做了签名校验可能拒绝运行/丢登录）。
  - 应用商店/官方渠道以后无法直接更新它（签名不一致），需先卸载。
  - 若误覆盖系统关键共享 uid 应用（如 `android.uid.system` 的包）会破坏系统稳定性——所以 hook 应加白名单/开关，不要无条件全放行。
  - 作用域需包含「系统框架」；`system_server` hook 出异常可能卡开机/反复重启。LSPosed 对系统框架没有自动禁用保护，需要提前准备恢复手段（见 §4）。
- **分级**：中（hook 本身易，部署面重）；风险：中高。**建议**：作为「高级开关」可选做，默认关闭；只对非系统包放行（在 hook 里检查 packageName 不以 `android`/`com.android.*`/`com.motorola.*` 开头，或只对用户安装包生效）。

### 2.3 其它常见「核心破解」点

| 点 | 可行性 | 做法 | 风险 | 建议 |
|---|---|---|---|---|
| 忽略 testOnly（`-t`） | 中 | `PackageInstallerService.java:657` 会按 `INSTALL_TEST_ONLY_PACKAGE` 权限清 `installFlags & 4`；packageinstaller 是否持有该权限未实测（大概率不持有，因为权限是 signature\|privileged）。可用 system_server hook `PackageFromPackageLite`/`isTestOnly` 或 hook `InstallPackageHelper` 的 testOnly 判断；也可 hook `PackageInstallerService.createSessionInternal` 强制加回 4 | 低 | 可选；普通用户价值低 |
| 忽略 targetSdk 过低（-29） | 中 | `installFlags & 16777216` 在 PIS 被非 system/root/shell 清掉（`PackageInstallerService.java:738`）→ 同样需要 system_server hook（`createSessionInternal` 或 `InstallPackageHelper` 的 `MIN_INSTALLABLE_TARGET_SDK` 判断）。installer 侧改 flag 无效 | 低 | 可选，老 App 才用到 |
| 忽略未知来源 AppOps | **易** | 纯 packageinstaller 进程内：hook `InstallRepository` 的未知来源检查 / `InstallLaunch` 的 `AppOpsManager.unsafeCheckOpNoThrow(OP_REQUEST_INSTALL_PACKAGES)` 或 `AppOpsManager.noteOpNoThrow`；或者系统设置里给对应来源开权限（正规做法）。无需 system_server | 低 | 想做可顺手做，但正规做法已够 |
| 忽略 Play Protect / 安装验证 | 中 | 安装器侧验证阶段可尝试跳过（`InstallRepository` verification 处理）；系统验证器在 `system_server`/GMSCore，另需 hook 或用户点「仍要安装」 | 中 | 不建议 hook，点「仍要安装」即可 |
| 绕过 minSdk 过高（`OLDER_SDK`） | 难/不可行 | 解析阶段硬校验，未在服务端定位到单一方法；改 APK manifest 更现实 | 高 | 不建议 |
| 绕过 `INSTALL_PACKAGES` 权限限制 / 改默认安装器 | 已由现有模块解决流程问题；改默认 handler 已尝试 `appops set` 失败（临时 root uid 2000 被拒），用户启用模块后走 hook | — | — | 已完成 |

---

## 3. 遥测阻断可行性

### 3.1 安装器侧（本模块作用域内）

- **Moto 流程遥测/联网推荐**：`_probe/jadx_out/sources/com/motorola/packageinstaller/model/MotoInstallRepository.java:235-265`：`getRecommendApp` 在 `MotoUtils.isNetworkAvailable` + 乐商店版本/开关条件满足时请求
  `http://ams.lenovomm.com/ams/api/recommendapps4rom?code=SafeInstall&si=1&c=10&pn=<包名>`，
  带 header `user-info: mfr=<MANUFACTURER>;model=<MODEL>;devid=<MotoUtils.oaid>;devidty=oaid;osty=android;osver=<RELEASE>;ol=<SDK>`。
  `MotoUtils.oaid`（`.../utils/MotoUtils.java:32`）在 Moto 安装确认页多处被使用（`MotoInstallConfirmationFragment.java:135/488/670/965` 等）。
  **结论**：用户启用本模块后走 AOSP v2 原生流程，`MotoInstallLaunch/MotoInstallRepository` 不被使用 → 上述联网推荐/设备信息上报**不会发生**（`shouldUseNativeFlowForPackage` 在 `InstallStart.onCreate` 与 `UninstallerActivity` 入口都生效）。已实测原生流程启动 path（hook 生效日志 + `v2.ui.InstallLaunch` 启动）。**不需要再加代码。**
- **AOSP v2 安装器统计**（修正早先说法）：`InstallLaunch.java:305` `piaStagesLatencyTracker = new PiaStagesLatencyTracker(new StatsdLogger())`；`StatsdLogger` 本 ROM 是**空类**，但 `PiaStagesLatencyTracker.stopRecordingAndLog()`（`_probe/jadx_out/sources/com/android/packageinstaller/stats/PiaStagesLatencyTracker.java:50-63`）会通过系统 `StatsLog.write(StatsEvent)` 写入 atom 1320：`sessionId`、`apkSize`（`mApkSize` 从未赋值，恒为 0）、阶段码数组（1/8/3/4/5/6）、耗时毫秒数组；**不含包名/账号/设备标识、无网络请求**，属于进程内向系统 statsd 的本地埋点。**结论**：默认无害；要清零可 hook `stopRecordingAndLog()` 空实现（易、零风险）。详见 §7。

### 3.2 系统级 Moto/Lenovo 遥测（本模块作用域外）

本模块只注入 `com.android.packageinstaller`，碰不到系统服务。设备上存在的候选遥测/数据通道包（`pm list packages` 只读实测，用途需逐个确认，未验证联网行为）：
`com.motorola.datachannel.service`、`com.motorola.ccc.devicemanagement`、`com.motorola.ccc.notification`、`com.motorola.motointelligence`、`com.motorola.regservice`、`com.motorola.iotservice`、`com.motorola.bug2go`、`com.motorola.help`、`com.motorola.moto`、`com.motorola.wifi.motowifimetrics`、`com.motorola.appforecast`、`com.motorola.systemserver`、`com.motorola.aiservices`、`com.motorola.aicore`、`com.motorola.genie`、`com.lenovo.lsf.device`、`com.lenovo.leos.cloud.sync`、`com.zui.browser`、`com.android.devicediagnostics`。
阻断路径与代价：
1. **停用包**（`pm disable-user --user 0 <pkg>`，需用户授权）：最彻底、可撤销；但可能影响系统功能（如 OTA/设备管理/推送/帮助），且 `disable-user` 属于写操作，需逐个评估，**不要批量乱停**。
2. **禁止联网 AppOps**（`appops set <pkg> ...` 或系统设置里禁流量）：只挡网络请求，服务仍在后台；部分厂商通道可能用别的 uid/共享 uid 上报。
3. **system_server/系统框架 hook**（如拦 `StatsLog`/特定服务方法）：面最大、升级易碎、高风险，不建议。
4. **私有 DNS/防火墙**只挡域名，不解决系统服务本地采集。
- **结论**：安装器相关遥测已随原生流程阻断；系统级遥测如需做，建议单独立项（先确认目标包、用可撤销的停用/禁网，再评估风险），**不要塞进这个安装器模块**。

---

## 4. 风险与落地建议（给用户拍板）

| 方案 | 改动面 | 难度 | 风险 | 建议 |
|---|---|---|---|---|
| A. 只保留现状（原生安装器替换） | 无 | — | 低 | 默认 |
| B. + 未知来源校验 hook（installer 侧） | 1 个 hook，仍在 packageinstaller | 易 | 低 | 可顺手加 |
| C. + 降级安装（system_server hook `isDowngradePermitted`/`checkDowngrade`） | 新增「系统框架」作用域 | 中 | 中（system_server 崩溃→重启/卡开机；OTA 后类名若变需维护） | 用户明确要才做 |
| D. + 签名不一致覆盖（system_server hook `verifySignatures`，加非系统包白名单/开关） | 同上 + 白名单逻辑 | 中 | 中高（Keystore/账号/签名权限异常、误覆盖系统包、应用商店后续不能更新） | 默认关闭的高级开关，明确告知副作用再做 |
| E. 系统级遥测阻断 | 停用/禁网多个系统包 | 中 | 中（可能影响系统功能） | 单独立项，逐个确认 |
| F. 安装器侧遥测清零 | 现有 hook（Moto 段已跳过）+ 可选 1 个 hook 清掉原生 StatsLog atom 1320 | 易 | 零（纯埋点，不影响安装/OTA） | 可顺手做，待用户拍板 |

**恢复手段（做 C/D 之前准备）**：system_server hook 若导致无法开机，需能在不进系统 UI 的情况下撤销——LSPosed 管理器可能打不开；可提前准备 root shell 能执行的 `pm`/文件操作命令，或确认 LSPosed 的安全模式（开机按键组合禁用模块）在本机可用；临时 root 重启失效不影响 LSPosed 已加载模块（实测重启后 lspd 仍运行、模块仍注入 `com.android.packageinstaller`）。

---

## 5. 实测 vs 静态分析 vs 未验证

- **实测（adb 只读）**：本机重启后（09:58:23 起）LSPosed 模块日志 `modules_2026-12-21T09:58:23.61826.log` 显示 `loaded: pkg=com.android.packageinstaller` 与 `hook installed: com.motorola.packageinstaller.utils.MotoUtils.shouldUseNativeFlowForPackage`；此前 09:42 批日志含 `shouldUseNativeFlowForPackage(...) -> true (forced)` 及 `v2.ui.InstallLaunch` 启动。设备用户 `0/900/901/902/903`（4 个「应用分身」用户，仅 9~16 个包且均已存在于 user 0，无分身残留第三方包）；`pub list packages -u` 仅多出 `com.android.privatespace`、`com.lenovoimage.MotoZXPrint`（后者 `dumpsys` 显示 user 0 `installed=true`，是 `/product/preinstall/MotoPrint` 预装）；当前 APK VIEW 默认仍是 `com.quark.clouddrive/com.ucpro.apk_installer`。
- **静态分析（反编译本机 APK / services.jar）**：§1 表内全部行号/错误码/标志位；Moto 联网推荐 URL 与 `user-info`；`StatsdLogger` 空类；AOSP v2 `InstallRepository.isAppUpdating` 逻辑。
- **遥测专项只读实测（2026-12-21 追加）**：`com.android.packageinstaller` 已授 `INSTALL_PACKAGES`/`INTERNET`/`ACCESS_NETWORK_STATE`（未见 `INSTALL_TEST_ONLY_PACKAGE`）；`settings list global` 无 `prc_pi*` 键（取默认）；`persist.sys.lenovo_setup_privacy=false`；乐商店 versionCode=122100；`com.motorola.deviceguard` 与 `com.motorola.deviceshield.engine` 进程在跑；`pm list packages -d` 命中 `com.google.android.gms`（禁用）；`dumpsys package` 含 `com.android.vending/com.google.android.finsky.verifier.impl.PackageVerificationReceiver` 等验证组件；`package_verifier_enable=null`、`verifier_timeout=17000`、`package_verifier_user_consent=1`。
- **未验证**：本机未实际安装任何测试包验证降级/换签 hook（只调研）；system_server 作用域能否被 LSPosed 2.2.1 正常注入与 `PackageManagerServiceUtils` 在 ART 上的方法内联情况未验证；`INSTALL_TEST_ONLY_PACKAGE` 当前 packageinstaller 是否持有未在权限清单中确认（初步看未持有）；`pm install -r -d` 在本机 user build 上的实际行为未测（仅按源码推导 shell 可拿 0x100000）；未对 Moto/Lenovo 系统服务做抓包或联网行为验证。

## 6. 附：安装器「卸载后仍显示更新」相关 AOSP v2 逻辑（本次顺带确认）

- `_probe/jadx_out/sources/com/android/packageinstaller/v2/model/InstallRepository.java:1111` `public final boolean isAppUpdating(PackageInfo packageInfo)`：`getApplicationInfo(str2, 8192)`（`MATCH_UNINSTALLED_PACKAGES`）成功时返回 `applicationInfo2.isArchived || (applicationInfo2.flags & 8388608) != 0`（`0x800000 = FLAG_INSTALLED`）；`NameNotFoundException` → false。
- 调用点 `InstallRepository.java:445/709/752/969`（`performPreInstallChecks` 预检查阶段）赋值 `this.isAppUpdating`；`InstallationFragment` 依 `actionReason==2` 且 `isAppUpdating` 选 `title_update` / `title_install`。
- `InstallLaunch.onCreate`（`InstallLaunch.java:280-360`）：每个新 Activity 实例都会新建 `InstallRepository` 并 `performPreInstallChecks`（仅 `isPreprocessed && intent.filterEquals(savedIntent)` 时跳过）→ **全新打开一次 APK 会重新判断**；但 **Activity 没有 onResume 重算**，若安装器界面在卸载操作前已打开并留在后台/任务栈，返回后仍显示旧的「更新」。
- 标题「更新」不改变实际安装结果：卸载后 `pm install` 走全新安装路径（`checkDowngrade/verifySignatures` 不触发），仅文案陈旧。

---

## 7. 安装器遥测专项（追加调研，2026-12-21）

### 7.1 安装器自身有没有遥测/上报

`com.android.packageinstaller`（uid `u0_a129`/appId 10129）权限实测：`INSTALL_PACKAGES`、`INTERNET`、`ACCESS_NETWORK_STATE` 均已授予（前两者为 Moto 流准备；`INTERNET` 已授权但原生流不用）。反编译 `_probe/jadx_out/sources`（含 `com/android`、`com/motorola`、`com/zui`）后的完整清单：

| 类别 | 位置（静态分析） | 行为/数据 | 原生流（我们 hook 后）是否发生 |
|---|---|---|---|
| Moto ① 应用备案查询 | `.../ui/fragments/MotoInstallConfirmationFragment$$ExternalSyntheticLambda2.java`（classId 0），线程在 `MotoInstallConfirmationFragment.java:1036-1042` | GET `https://sams.lenovomm.com/ams/api/appinfo4thirdparty?pn=<pkg>&cid=3b9aca6e3b9aca6f`，Cookie `channelid=3b9aca6e3b9aca6f`；Moto 确认页创建时触发 | **不走**（原生流不经过 Moto 确认页） |
| Moto ② 安全安装云查 | 同上 lambda（classId 2/default） | GET `http://ams.lenovomm.com/ams/api/checksafeinstall?pn=<目标包>&vc=<versionCode>&inspn=<来源包>&fi=<是否更新 0/1>&size=<APK 字节>`，header `user-info: mfr=<MANUFACTURER>;model=<MODEL>;devid=<oaid>;devidty=oaid;osty=android;osver=<RELEASE>;ol=<SDK>;pn=com.lenovo.leos.appstore;vc=<商店vc>;`。门控：有网、乐商店 vc≥80611 且启用、`persist.sys.lenovo_setup_privacy == false`（本机实测 false）、`MotorolaSettings.Global.prc_pi_safeinstall_switch` 非 0（本机未设→代码默认 1）、来源包名非空 | **不走** |
| Moto ③ 推荐应用 | `.../model/MotoInstallRepository.java:248-260` `getRecommendApp`（:1473），由 `.../viewmodel/MotoInstallViewModel.java:252` 调用；返回图标 `downloadIcon` 在 `MotoInstallRepository.java:431` | GET `http://ams.lenovomm.com/ams/api/recommendapps4rom?code=SafeInstall&si=1&c=10&pn=<pkg>`，header 同上；门控：有网、乐商店 vc≥90632 且 ≠90900 且启用（本机实测 `com.lenovo.leos.appstore` versionCode=122100 → 满足）、`prc_pi_recommendapp_switch` | **不走** |
| Moto ④ 本地安全引擎 | `MotoInstallConfirmationFragment.java:1008`（query `content://com.motorola.deviceguard.illegalapp.provider/illegal_apps`），`:630-631` bind `com.motorola.deviceshield.engine` action `deviceshield.tmengine` → `ITMInterface.scanUninstallApks`（lambda classId 1） | 调摩托本地安全引擎查恶意/黑名单；`com.motorola.deviceguard`（u0_a286）与 `com.motorola.deviceshield.engine`（u0_a285）两进程实测在跑 | **不触发调用**（引擎进程自身是否后台联网另论，见 §7.3） |
| OAID 读取 | `com/zui/.../OpenDeviceId.getOAID()` via `content://com.zui.deviceidservice.provider` call `getOAID` / bind `com.zui.deviceidservice/.DeviceidService`；`MotoInstallViewModel.java:191-205`；`InstallStart.java:60`、`UninstallerActivity.java:92` | 取 OAID | Moto 流才取；**原生入口也调了一次但存入未使用的局部变量、只写 logcat**（`LogUtils` tag `PrcPackageInstaller`）；无任何网络发送 |
| AOSP v2 statsd 埋点 | `_probe/jadx_out/sources/com/android/packageinstaller/stats/PiaStagesLatencyTracker.java:50-63`；创建于 `v2/ui/InstallLaunch.java:305`；`mSessionId` 见 `v2/model/InstallRepository.java:1396`；阶段上报见 `v2/viewmodel/InstallViewModel.java:89-110` | `StatsLog.write(StatsEvent)` atomId **1320**：`sessionId`、`apkSize`（`mApkSize` 从未赋值→0）、阶段码数组（1/8/3/4/5/6）、耗时 ms 数组；`StatsdLogger` 是空类 | **发生**：写入系统 `statsd`（进程内 binder，无网络、无包名/账号/设备 ID、不出设备）；可 hook 清掉 |
| 本地结果文件 | `.../internal/EventResultPersister.java` | 把每个 session 的 PendingIntent 结果写 `noBackupFilesDir/install_results.xml`、`uninstall_results.xml` | **发生**：仅本地文件、供 `PackageInstaller` 会话回调，无上传 |
| 本地日志/EventLog | `com/motorola/packageinstaller/utils/LogUtils.java`（仅 `Log.d/Log.w` tag `PrcPackageInstaller`）；`v2/ui/InstallStart.java:284` `EventLog.writeEvent(1397638484, "236687884", uid, "Invalid EXTRA_INSTALLER_PACKAGE_NAME")` | 装/卸时把包名、来源包名写 logcat；非法 extra 写系统 EventLog | **发生**：仅本机 logcat/EventLog 环形缓冲，无持久化外发 |
| 本地通知/清理 | `PackageInstalledReceiver`（仅 `shouldShowNewAppInstalledNotification()` 为 true 时弹本地通知）、`UninstallFinish`（本地 Toast/通知）、`TemporaryFileManager`（BOOT_COMPLETED 清理临时文件） | 本地 UI/清理 | **发生**：无上报 |
| 广播 / JobScheduler / 第三方 SDK | 原生 `com/android/packageinstaller` 代码内请求网络的 API 调用 0 个；只有受 `INSTALL_PACKAGES` 权限保护的内部接收器（`InstallEventReceiver`/`UninstallEventReceiver`/`PackageInstalledReceiver`）；无 `JobScheduler`、无 `WebView`/OkHttp/Volley/Socket、无 Firebase/Umeng/AppsFlyer 等 | — | **无** |
| Moto 跳乐商店 | `MotoInstallInstallingFragment$$Lambda1`、`MotoInstallSuccessFragment$$Lambda2`、`RecommendAppAdapter` 点击 | startActivity 打开 `com.lenovo.leos.appstore` | **不走** |

> 全 APK 内 `lenovomm` 域名仅上述 3 个接口（外加 xmlpull 命名空间字符串）；`MotoInstallSettings`（`com.android.packageinstaller/com.motorola.packageinstaller.ui.MotoInstallSettings`）里 `prc_pi_safeinstall_switch` / `prc_pi_recommendapp_switch` 是本机全局设置项，实测均未设（`settings list global` 无 `prc_pi*` 键）→ 取代码默认 1。

**小结**：安装器 APK 内**没有任何第三方埋点/后台任务/上传**；唯一联网行为是 Moto 改的那段（3 个 lenovomm 接口 + OAID 作 header），而这段在我们 hook `shouldUseNativeFlowForPackage` 返回 true（`InstallStart.java:62` 与 `UninstallerActivity.java:96`）后**整个 Moto 流程都不实例化**，所以自然不走。原生流保留的仅有系统内部 `StatsLog` atom 1320（本地、匿名）与本地结果文件/通知。

### 7.2 安装器层面能拦什么（`com.android.packageinstaller` 作用域内）

| 目标 | 做法 | 难度 | 风险/是否影响安装 |
|---|---|---|---|
| Moto 三个联网接口 + OAID 上报 + 安全引擎调用 + 跳乐商店 | 现有 `MotoUtils.shouldUseNativeFlowForPackage` hook 已让整个 Moto 流不执行 | **已完成**（无需新代码） | 安装/卸载正常（已实测原生 v2 流程跑通） |
| 原生 StatsLog atom 1320 | hook `com.android.packageinstaller.stats.PiaStagesLatencyTracker.stopRecordingAndLog()` 为空实现（或 hook `StatsLog.write(StatsEvent)` 过滤 atom 1320） | 易 | 零，纯耗时埋点，不影响功能/OTA |
| logcat 包名/来源日志 | hook `LogUtils` 或不动；建议不动（本地 logcat，调试有用） | 易 | 零 |
| `install_results.xml`/`uninstall_results.xml` | hook `EventResultPersister`；意义低 | 易 | 若拦错会破坏 PendingIntent 结果回调，**不建议** |
| 禁掉安装器联网能力（AppOps/防火墙） | 系统级设置，非 hook | 易（但需写操作授权） | 原生流不发请求，收益 0；且若以后切回 Moto 流会坏安全查询 |
| 未知来源 AppOps 校验 | 见 §2.3（属于安装权限，不是遥测） | 易 | 低 |

**不应拦的**：`PACKAGE_ADDED`/`PACKAGE_REPLACED`/`PACKAGE_REMOVED` 系统广播、包可见性（`queryIntentActivities`/`getPackageInfo` 由 system_server 服务）、`PackageInstaller` 会话提交/回调 —— 这些在系统进程侧或属安装必需逻辑，安装器 hook 拦了会破坏功能。

### 7.3 拦不住的（明确边界）

1. **system_server 侧记录**：安装完成广播（`PACKAGE_ADDED`/`PACKAGE_REPLACED`/`PACKAGE_REMOVED`）、`installerPackageName` 记录、系统 statsd 对包变更的统计（由 `PackageManagerService`/`InstallPackageHelper` 直接写），**与安装器进程无关**，hook 安装器挡不住；要动得进系统框架（风险见 §2）。
2. **Play Protect / Play 商店验证**（实测 `dumpsys package` 可见）：本机有 `com.android.vending`，其内有 `com.google.android.finsky.verifier.impl.PackageVerificationReceiver`、`...scan.adi.AdiWarnModeTrampolineActivity`、`...consent.ConsentDialog` + `com.google.android.vending.verifier.REQUEST_CONSENT`；`settings global`：`package_verifier_enable=null`、`verifier_timeout=17000`、`package_verifier_user_consent=1`；`com.google.android.gms` 处于 **disabled**（`pm list packages -d` 命中），另装了 `app.revanced.android.gms`。验证由系统在会话提交时触发（`PackageManagerService`/`PackageInstallerService` 调 verifier），安装器进程内拦不了；要关只能停用 `com.android.vending` / 改验证设置（写操作，需用户授权，且会影响 Play 商店功能）。
3. **系统级 Moto/Lenovo/Google 遥测**（不在安装器进程）：候选包（只读 `pm list packages` 实测存在，用途/联网行为未逐个验证）：`com.motorola.deviceguard`（进程在跑）、`com.motorola.deviceshield.engine`（进程在跑）、`com.motorola.prcaisafety`、`com.motorola.datachannel.service`、`com.motorola.ccc.devicemanagement`、`com.motorola.ccc.notification`、`com.motorola.motointelligence`、`com.motorola.regservice`、`com.motorola.iotservice`、`com.motorola.bug2go`、`com.motorola.moto`、`com.motorola.wifi.motowifimetrics`、`com.motorola.appforecast`、`com.lenovo.lsf`、`com.lenovo.lsf.device`、`com.lenovo.club.app`、`com.lenovo.leos.cloud.sync`、`com.google.android.gms`（已禁用）等。这些的 analytics/DM/推送上传需另立项（可撤销的停用/禁网/私有DNS，逐项评估），**不要把这个安装器模块说成能挡系统遥测**。
4. **OTA 更新服务端行为、运营商侧数据、网络层 IP 关联**：安装器 hook 完全触达不到。

### 7.4 遥测专项结论

- **安装器内**：Moto 段所有上报（3 个 lenovomm 接口、OAID 作 header、deviceguard/deviceshield 调用、乐商店跳转）已被现有 hook 自然阻断；原生段无网络、无第三方 SDK，只剩系统 statsd 本地埋点 atom 1320 与本地结果文件/通知，**要彻底清零可加 1 个 `PiaStagesLatencyTracker.stopRecordingAndLog()` 空实现 hook（易、零风险、不破坏安装/OTA）**。
- **安装器外**：系统广播/installer 记录、Play Protect 验证、Moto/Lenovo 系统服务遥测、OTA 都不在本模块作用域，拦不住；需要另立项并逐项评估。
- **会不会破坏安装/OTA**：上述安装器侧可选 hook 均不影响安装卸载与 OTA；扩到系统框架/停用系统包才有风险。
