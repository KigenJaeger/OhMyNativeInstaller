# OhMy Native Installer

把 moto X70 Air Pro（XT2603-1，国行 PRC ROM，Android 17 / A171WVH.21-57-17）的「自带安装器」换成 AOSP 原生 PackageInstaller 界面的 LSPosed 模块。

## 结论

摩托罗拉国行 ROM 的 `com.android.packageinstaller` 里内置了 AOSP 原生安装流程，但 `InstallStart.onCreate()` / `UninstallerActivity.onCreate()` 在 `Build.IS_PRC_PRODUCT` 为真时会跳到 Moto 自己的 `MotoInstallLaunch` / `MotoUninstallLaunch`（「此安装包不是来自 Moto 官方应用商店，请谨慎安装」、权限推荐页等）。判断条件：

```java
if (Build.IS_PRC_PRODUCT && !MotoUtils.shouldUseNativeFlowForPackage(ctx, callingPackage)) {
    // -> com.motorola.packageinstaller.ui.MotoInstallLaunch
}
```

而 `MotoUtils.shouldUseNativeFlowForPackage()` 只对 CTS 签名白名单包（或自身）返回 true。模块把该方法 hook 成恒返回 `true`，代码自然落到已有的下一分支 `PackageUtil.isVersionTwoEnabled()`（Android 17 上为 true），进入未被 Moto 改动的原生 AOSP v2 流程 `com.android.packageinstaller.v2.ui.InstallLaunch` / `UninstallLaunch`。安装、卸载都覆盖。

## 为什么不是别的方案

- **刷入 Magisk/KernelSU 模块替换 system APK**：原 APK 用摩托 platform key 签名（`CN=MAP5 Platform 466-1-333, O=Motorola`）；重打包后签名不匹配，覆盖 system/priv-app 有启动循环、`packages.xml` 签名冲突、需要清数据等高风险，而且这台机器 KernelSU 只是管理器，实际 root 来自临时性的 LSPrivilege（DirtyWrap，重启失效）。
- **改默认打开者**：夸克是 `VIEW application/vnd.android.package-archive` 的用户默认项（第三方 App，不是系统自带），那是「默认应用」设置问题，不是安装器本体；且就算把默认改回系统安装器，点 APK 仍会进 Moto PRC 流程。
- **LSPosed 模块**（本方案）：非侵入、不碰系统分区、可随时关掉恢复；设备上 LSPosed 2.2.1（`lspd` / `zygisk_lsposed`）已在运行。
- 2026-12-21 后续：机主已在 LSPosed 启用模块 + 作用域 + 重启；实测日志确认 hook 生效（`shouldUseNativeFlowForPackage(...) -> true (forced)`、`v2.ui.InstallLaunch` 启动）。随后按用户拍板做了 v1.1（见上）。

## 真机验证结果（2026-12-21 12:05，详见 `docs/test-matrix.md` §8）

- 已通过：① 受保护包同签降级被拦（`downgrade bypass skipped (protected/unknown)`，失败 `-25`）；② 降级 + 换签同时成功（`checkDowngrade bypassed (-25)` + `verifySignatures/checkCapability bypass`，B-3.0.0 → A-1.0.0）；③ 关闭开关后：跨签升级被拒 `-7`、同签升级成功、降级被拒 `-25`；额外确认关闭换签时受保护包跨签升级失败 `-7`。
- 最终状态：普通测试包 2.0.0/A（vc2），受保护测试包 2.0.0/A（vc2），三开关均已关闭（`settings get global` 全为 0）。
- 未测：`enable_testonly_bypass`（占位未实现，无测试包）。
- 回滚：LSPosed 关闭「系统框架」作用域并重启；或模块 App 关开关；或 `adb shell settings put global ohmy_corepatch_enable_downgrade 0` / `ohmy_corepatch_enable_sig_bypass 0` 立即生效。

## 产物

- `dist/OhMyNativeInstaller-v1.9.apk` — **当前版本**（versionCode 10，2026-12-21 11:58 已装机，sha256 `a395492bcfda7d056cb231a7f8d70791cd8e4e2a7c3f2670ddbd11324ecb3637`）：修复设置页顶部大黑边——为 `SettingsActivity` 指定 `Theme.OhMyInstaller`（`Theme.Material.NoActionBar`，去掉默认 ActionBar 标题栏），状态栏/导航栏透明并开启 edge-to-edge，通过 `OnApplyWindowInsetsListener` 给根布局加系统栏/挖孔 inset 留白，浅色模式状态栏图标深色、深色模式浅色；核心破解/遥测逻辑同 v1.8 未改。
- `dist/OhMyNativeInstaller-v1.8.apk` — （已被 v1.9 取代）（versionCode 9，2026-12-21 11:55 已装机，sha256 `574c64db9deef0c399a69f1bd6aaef2c63c2282e7e07f45de4900a8a24240669`）：修复降级保护缺口——取消 `isDowngradePermitted(2)` 全局放行 hook，改为仅由 `checkDowngrade(5)` 对非保护包吞掉 `-25`（保护前缀/未知包仍抛 `-25` 并记录 `downgrade bypass skipped (protected/unknown)`）；保留 Settings.Global 通道、`verifySignatures`、`SigningDetails.checkCapability`、`preparePackage` 清理。升级后需先打开模块 App/LSPosed 管理器刷新 APK 路径→软重启，hook 才生效。
- `dist/OhMyNativeInstaller-v1.7.apk` — （versionCode 8，已被 v1.8 取代，2026-12-21 11:32 已装机，sha256 `8483b7d7b401d05facadf521bd429ab059a7c8233da038ae73cc7d1279a14da2`）：在 v1.6 基础上补充 Android 17 换签覆盖的第二道校验——`InstallPackageHelper.preparePackage()` 在 `verifySignatures` 返回 true 后还会直接调用 `SigningDetails.checkCapability()` 并抛 `-7 New package has a different signature`。v1.7 新增 `SigningDetails.checkCapability(2)` hook（仅对当前安装线程在 `verifySignatures` 绕过时记录的同一对旧/新 `SigningDetails` 对象生效，`preparePackage` 结束时清理 ThreadLocal，受保护包不进入该状态；日志 `checkCapability -> true (bypass): pkg=… capability=…`）以及 `InstallPackageHelper.preparePackage(1)` 清理 hook。
- `dist/OhMyNativeInstaller-v1.6.apk` — （versionCode 7，开关通道/卡顿修复，已被 v1.7 取代）（versionCode 7，2026-12-21 11:24 已装机，sha256 `5a9e32945b9ef02a467b9030f133bf845243baf9544f66d3ddb3d0547a23daf2`）：修复 v1.5 诊断日志在开机 `verifySignatures` 对 ~600 个系统包逐条刷日志导致 `system_server` 卡顿/ANR（现在 `th==null` 的 reconcile 调用直接返回、不读偏好不写日志，只在真实签名不匹配 `-7` 时检查）；修复错误码反射字段名（AOSP `PackageManagerException.error`，之前读 `errorCode` 恒为 `MIN_VALUE`）；system_server 读开关改为 `Settings.Global` 镜像（`ohmy_corepatch_enable_downgrade` / `ohmy_corepatch_enable_sig_bypass`），由设置页写入（已 `pm grant WRITE_SECURE_SETTINGS`），因实测 `XSharedPreferences` 在 system_server 返回空 map（`all={}`）；升级后记得先打开模块 App/LSPosed 管理器刷新 APK 路径再软重启。
- `dist/OhMyNativeInstaller-v1.5.apk` — （versionCode 6，诊断版，已废止），2026-12-21 已装机，sha256 `b7dac7803f71e8d31eb7a8aaa7644d2c4134e7bafdd1424af1cec0ee2dd50bef`）：界面同 v1.4 蓝色 Muse；仅增加 system_server 核心破解诊断日志——`CorePatchPrefs` 输出 `prefs diag:`（XSharedPreferences 解析到的路径/是否存在/全部键值），`verifySignatures` 输出 `verifySignatures ok/failed`（含 `switch=` 实际读到的开关值），`checkDowngrade`/`isDowngradePermitted` 也在失败时记录 `switch=`，用于定位「hook 已安装但换签失败无日志」问题。
- `dist/OhMyNativeInstaller-v1.4.apk` — （versionCode 5）（versionCode 5，2026-12-21 已装机）：代码同 v1.3（核心破解与遥测清零逻辑未改），仅界面改为 Muse **蓝色系**（冷调浅蓝白 `#F3F6FA` / 深蓝灰 `#151B24`、蓝灰明度分层表面 `#E6EDF6`/`#212B3A`、低饱和雾蓝主色 `#3F6588`/`#8FB4D9`、深蓝灰文字 `#1F2A36`/`#E6EDF4`、低饱和蓝胶囊强调底，跟随系统深色模式；不再使用暖米白/陶土橙）。
- `dist/OhMyNativeInstaller-v1.3.apk` — （versionCode 4）：设置界面改为 Muse 风格（暖米白/深暖灰，已被 v1.4 蓝色系取代），3 个开关卡片（降级 / 不同签名覆盖 / testOnly 占位）整卡可点、立即写入 `com.ohmy.nativeinstaller` / `corepatch`，底部有保护名单与回滚说明。
- `dist/OhMyNativeInstaller-v1.2.apk` — （versionCode 3）：v1.1 全部内容 + 系统框架（system_server）核心破解 hook（默认全关，读不到配置=全关）：`enable_downgrade`（降级安装）、`enable_sig_bypass`（不同签名覆盖），`SettingsActivity` 程序化开关界面；包名前缀保护 android/com.android./com.motorola./com.lenovo./com.zui./com.google./com.qualcomm.、共享 uid 不绕过、每 hook try/catch fail-safe。testOnly 开关为预留未实现。
- `dist/OhMyNativeInstaller-v1.1.apk` — （versionCode 2）：在 v1.0 基础上增加 ① 安装器自身遥测清零（hook `PiaStagesLatencyTracker.stopRecordingAndLog()` 空实现，不再写 StatsLog atom 1320）② 修复「卸载后仍显示更新」的陈旧文案（`InstallationFragment.onResume` 重查 `InstallRepository.isAppUpdating` 并刷新）
- `dist/OhMyNativeInstaller-v1.0.apk` — 首版（仅强制走 AOSP 原生 v2 流程）
- `module/` — 模块源码与无 Gradle 构建脚本 `module/build.sh`（javac + d8 + aapt2 + zipalign + apksigner）。签名口令不写在脚本里：构建前 `export OHMY_KS_PASS=<口令>`；首次运行会用该口令生成本地的 `module/ohmyinstaller.keystore`（已在 .gitignore 忽略，勿上传）
- `scripts/installer-network-block.sh` — v1.1 网络层阻断：用 root iptables/ip6tables 拦截 uid 10129（`com.android.packageinstaller`）的所有外联，`apply|remove|status`，可撤销；硬重启失效，软重启（重启 zygote/system_server 不重开内核）预期保留，以 `status` 实测为准
- `scripts/backup-lsposed.sh` / `scripts/rollback-v1.2.sh` — 为 v1.2「系统框架」作用域准备的 LSPosed 配置备份与紧急恢复脚本
- `docs/research-core-patch-feasibility.md` — 核心破解/遥测调研（含 §7 安装器遥测清单）
- `docs/plan-v1.2-corepatch.md` — v1.2 方案与实现状态（降级安装/不同签名覆盖已实现；testOnly 仅预留、未知来源沿用系统弹窗）
- `docs/test-matrix.md` — v1.4 测试壳子 APK 清单（sha256、versionCode、签名指纹）与手动测试矩阵（正常升级/降级/换签/保护名单/占位开关 + 预期结果与日志关键字）
- `testapps/` + `dist/testapps/` — 测试壳子源码、构建脚本、测试密钥（`keys/testkey-a.jks`、`keys/testkey-b.jks`，密码 `test123456`，仅测试用）与 7 个 APK 产物
- `_probe/` — 从设备拉取的原始 APK、apktool/jadx 反编译产物（分析依据）

### v1.1 新增行为与验证

- 遥测：原生 v2 流程唯一的上报是系统内部 `StatsLog` atom 1320（只含 sessionId 与阶段耗时），v1.1 已将其空实现；Moto 流程的 3 个 lenovomm 接口在 v1.0 强制原生流程后本就不执行。
- 网络层：`adb shell su -c "iptables -I OUTPUT 1 -m owner --uid-owner 10129 -j REJECT"`（及 `ip6tables` 同规则）；`pm revoke INTERNET` 因该权限非 changeable 被系统拒绝，故用 iptables。规则重启失效，需用脚本重新 apply。
- UI 刷新：在安装确认页所在 Activity 重新 onResume 时重算 `isAppUpdating`，若与缓存的 stage 不一致则更新并重绘；任何异常只记日志不打断安装。
- 模块加载日志见 `/data/adb/lspd/log/modules_*.log`（`XposedBridge.log` 不写 logcat 的 `OhMyNativeInstaller` tag；`Log.i` 仍试写 logcat）：`hook installed: com.android.packageinstaller.stats.PiaStagesLatencyTracker.stopRecordingAndLog -> no-op`、`hook installed: ...InstallationFragment.onResume -> refreshAppUpdating`。

## 安装 / 激活（需要设备机主本人确认后执行）

```bash
ADB=/d/MyAndroid/runtime/runtime/platform-tools/adb.exe
export MSYS_NO_PATHCONV=1
$ADB install -r dist/OhMyNativeInstaller-v1.0.apk
```

1. 打开手机上的 **LSPosed 管理器 → 模块**，启用 **OhMy Native Installer**。
2. 进入模块的作用域，勾选 **软件包安装程序**（`com.android.packageinstaller`）。
3. 让改动生效：强制停止安装器（或重启；机主手机上用的是软重启，见下文「重启方式：软重启」——软重启后临时 root 一般仍在，不必重新激活 LSPrivilege；硬重启后临时 root 会失效，需在 LSPrivilege 里重新激活）：
   ```bash
   $ADB shell su -c am force-stop com.android.packageinstaller
   ```
4. 关于「默认打开者」（2026-12-21 实测）：
   - `cmd package resolve-activity --brief -a android.intent.action.VIEW -t application/vnd.android.package-archive -d content://media/external/file/1` → `com.android.packageinstaller/.InstallStart`（`isDefault=true`）——带 `content://` 的真实 APK 打开请求本来就落到系统安装器。
   - 不带 data 的裸 intent（`-a VIEW -t application/vnd.android.package-archive`）→ 只有 `com.quark.clouddrive/com.ucpro.apk_installer` 一个组件匹配，所以它「命中」；这不是用户设置的默认映射（`dumpsys package preferred` 里没有 APK MIME 的条目），`cmd package clear-package-preferred-activities com.quark.clouddrive` 已执行，结果不变。
   - 带 `file://` URI → `ResolverActivity`（系统选择器，无默认）。
   - 结论：无法用命令把「裸 intent 的夸克」改成系统安装器（除非禁用夸克组件，而那样裸 intent 会无处理者，不建议）；如果从夸克 App 内点 APK，会走夸克自己的界面，需在夸克内点「用其他应用打开」或从系统文件管理器打开。选择器里选「软件包安装程序 → 始终」即可。

## 验证

- 模块生效日志：`adb logcat -s OhMyNativeInstaller`，打开一次安装界面应出现
  `shouldUseNativeFlowForPackage(...) -> true (forced)`。
- 现象：点 APK 后出现 AOSP 原生的「要安装此应用吗？」v2 界面（白色/系统主题，显示应用图标、版本、所需权限，按钮「取消 / 安装」），不再出现 Moto 的红色来源警告 / 推荐应用 / 「应用安装」设置页。
- 卸载流程同样走原生 `UninstallLaunch`。

## 重启方式：软重启（机主手机实际使用，2026-12-21 补充）

机主手机上都是**软重启**（不重开内核，只重启 zygote / system_server 一类），验收与文档都按这个前提考虑：

- **作用域生效**：LSPosed 在 zygote / system_server 启动时读取作用域配置并注入；软重启只要真正重启了 zygote / system_server，新勾的「系统框架（android）」作用域就会注入，日志照旧看 `/data/adb/lspd/log/modules_*.log`（`loaded: pkg=android process=android`、3 条 `hook installed: ...PackageManagerServiceUtils.*`、`system_server core-patch hooks installed (all switches default OFF)`）。
- **内核 / failsafe 仍在**：软重启不重开内核，内核层与 failsafe 保持有效；临时 root（LSPrivilege）一般仍在，**不要假设已失效**，也不用重新激活 LSPrivilege。
- **iptables 规则预期保留**：网络阻断规则（uid 10129 REJECT）按内核网络命名空间存活，软重启后预期还在；届时用 `bash scripts/installer-network-block.sh status` 只读核实，缺了再 `apply`。
- **软重启后日志没有注入时**：有些「软重启」工具只重启 surfaceflinger 等进程、并没有重启 zygote / system_server，这种情况下作用域不会加载。若 `modules_*.log` 里看不到 `loaded: pkg=android`，提示用户需要真正重启 zygote / system_server（或硬重启）；不要由助手自行重启或改配置。
- **硬重启（关机/重启整机）才会清掉**内核中的临时 root 与 iptables 规则，需重新激活 LSPrivilege 并按需 `installer-network-block.sh apply`；重启前的恢复手段（`rollback-v1.2.sh`）照旧先备份、先验路径。

## 回滚

LSPosed 管理器里关闭本模块（并取消作用域勾选），然后强制停止 `com.android.packageinstaller` 即可恢复原 Moto 流程；或卸载模块包 `com.ohmy.nativeinstaller`。不改系统文件，无残留。

## 本次执行记录（2026-12-21，实测）

- 已执行 `adb install -r dist/OhMyNativeInstaller-v1.0.apk` → `Success`，包路径 `/data/app/~~T6i7K3nf7_qNXfvha8ExIQ==/com.ohmy.nativeinstaller-_WmErD_jy_RtXAGdrnhJkg==/base.apk`（versionName 1.0，versionCode 1，无 requested permissions）。
- LSPosed 配置库（只读查询设备上的 `/data/adb/lspd/config/modules_config.db`）：`modules` 表已出现 `com.ohmy.nativeinstaller`；`modules_state` / `scope` 表暂无该包记录 → **模块尚未在 LSPosed 管理器里启用、作用域未勾选**，注入不会发生。
- `adb logcat -d -s OhMyNativeInstaller:*` 无任何输出（符合「未激活」预期）。
- 已执行 `adb shell su -c "am force-stop com.android.packageinstaller"`（rc=0，之后 `pidof` 为空）。
- 已执行 `adb shell cmd package clear-package-preferred-activities com.quark.clouddrive`（无报错，系统解析结果无变化，原因见上）。

## 风险 / 边界

- 仅针对当前构建 `A171WVH.21-57-17` 的 `com.android.packageinstaller`（jadx 已确认 `MotoUtils.shouldUseNativeFlowForPackage(Context, String)` 存在且被 `InstallStart` / `UninstallerActivity` 调用）。OTA 升级后类名/行为若变化，hook 会失败并在日志打印 `hook FAILED`（不会崩溃，只是退回 Moto 流程）。
- 依赖 LSPosed 对 `com.android.packageinstaller` 的注入；本机 root 是 LSPrivilege 临时方案：硬重启后需重新激活 root/LSPosed 才会生效；软重启（重启 zygote/system_server）下内核/failsafe 还在，临时 root 一般仍在，只读核实即可（详见「重启方式：软重启」）。
- 尚未在真机上安装/激活实测（按要求未在未确认时安装或改系统状态）；已完成 APK 结构、签名、清单与 dex 内容校验，以及目标方法调用链的反编译核对。
