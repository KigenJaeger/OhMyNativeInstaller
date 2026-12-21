# v1.2 方案：核心破解高级开关（降级安装 / 不同签名覆盖 / 未知来源）

> 状态：**已获用户批准并实现（2026-12-21）**：v1.2 APK 已构建并安装（versionCode 3），system_server hook 已写入但需机主手动在 LSPosed 勾「系统框架」作用域并重启后才会加载。实现差异：testOnly 开关仅预留未实现；未知来源校验未做 hook（沿用系统正常授权弹窗）。备份已执行至 `backup/pre-v1.2-20261221-102431/`。
> 目标设备：moto X70 Air Pro（XT2603-1，Android 17，A171WVH.21-57-17），LSPosed 2.2.1，现有模块 v1.1。

## 1. 一句话

在同一个 APK 里增加「系统框架（`android`）」作用域，于 system_server 内 hook `PackageManagerServiceUtils` 的 3 个静态方法，实现降级安装、不同签名覆盖、testOnly 绕过；全部功能**默认关闭**、**仅对非系统包生效**、可由用户在 LSPosed 里不勾「系统框架」或卸载模块一键退回 v1.1 行为。代价是引入 system_server 进程内的 hook：写错可能让系统卡开机/反复重启，必须按 §5 先备份并准备恢复路径。

## 2. 开关与配置（默认全关，fail-safe）

- 开关存放：模块自己的 SharedPreferences（`ohmy_corepatch`），LSPosed 侧用 `XSharedPreferences` 读取（由 lspd 转发；若实现时实测系统框架进程读不到，就退回由 lspd 可读的 `prefs` 文件方式，仍保证读不到 = 全关）。
- 需要模块加一个极简设置界面（单 Activity，3 个 Switch + 白名单说明），仅在用户手动打开 App 时显示，不是必须常驻。
- 开关列表：
  | key | 默认 | 作用 |
  |---|---|---|
  | `enable_downgrade` | false | 允许 versionCode 更低的包覆盖安装 |
  | `enable_sig_bypass` | false | 允许不同签名覆盖同包名（仅非系统包） |
  | `enable_testonly_bypass` | false | 允许安装 testOnly 包（可选，低优先级） |
  | `allow_system_prefix` | false | 保留项，恒 false：包名以 `android`、`com.android.`、`com.motorola.`、`com.lenovo.`、`com.zui.`、`com.google.`、`com.qualcomm.` 开头的一律**不绕过**任何校验 |
- fail-safe：
  - `handleLoadPackage` 仅当 `lpparam.packageName.equals("android")` 且进程为 `android`（system_server）时安装 hook；`try/catch(Throwable)` 包住每个 hook，任何异常只记日志、不抛出。
  - 每个 hook 先读开关；读不到/异常 → 视为 false，走系统原逻辑。
  - 白名单/保护前缀检查放在 hook 内；受保护包直接放行原方法（不改返回值）。
  - 模块 APK 版本记录 `v1.2`，安装后 LSPosed 里默认作用域仍是已勾的「软件包安装器」；**新增的「系统框架」必须由机主手动勾选并重启后才生效**，不勾就等价 v1.1。

## 3. 具体 hook 点（全部在 `com.android.server.pm`，Android 17 本机源码反编译已核对行号）

### 3.1 降级安装（`enable_downgrade`）

- 改 `com.android.server.pm.PackageManagerServiceUtils.checkDowngrade` 的 5 参数重载（`PackageManagerServiceUtils.java:878`）及两个便捷重载（`:870` `(PackageSetting, PackageInfoLite)`、`:874` `(AndroidPackage, PackageInfoLite)`）：
  - 在 5 参数重载 `afterHookedMethod`：若 `param.getThrowable()` 是 `PackageManagerException` 且错误码为 `-25`（`INSTALL_FAILED_VERSION_DOWNGRADE`）且 `enable_downgrade` 且包名不在保护前缀/白名单外 → `param.setThrowable(null)`（方法为 void，即吞掉异常）。
  - 同时 hook `isDowngradePermitted(int, boolean)`（`:617`）在 `enable_downgrade` 时直接返回 true，避开 `InstallPackageHelper.java:2875-2900` 的系统预装 App 降级分支（该分支里的第二次 `checkDowngrade` 同样已被上面吞掉，双保险）。
  - 覆盖场景包括：普通覆盖安装、卸载保留数据后安装旧版（`:2857-2870`）、系统预装 App 降级。
- 保护：5 参数重载只有 `PackageInfoLite`（字段 `packageName`），用它做保护前缀判断；`isDowngradePermitted` 没有包名参数，因此**只做全局开关 + 依赖 `checkDowngrade` 的包名校验**（若用户对系统包降级，checkDowngrade 的异常不会被吞，但路径会进入系统 App 分支再次 check → 仍抛 -25）。实现时在真机用测试包验证。

### 3.2 不同签名覆盖（`enable_sig_bypass`）

- hook `PackageManagerServiceUtils.verifySignatures(PackageSetting, SharedUserSetting, PackageSetting, SigningDetails, boolean, boolean, boolean)`（`PackageManagerServiceUtils.java:335`）：
  - `before` 或 `after`：当 `enable_sig_bypass` 且旧包 `packageSetting.getName()`（第一个参数）不在保护前缀 → 强制返回 `true`（`after` 里 `param.setResult(Boolean.TRUE)`；或 `before` 直接 `param.setResult(true)` 不执行原方法头）。用 `after` 更稳：不破坏原方法内可能的日志/状态。
  - 覆盖 `InstallPackageHelper.java:2038` 与 `ReconcilePackageUtils.java:131` 两处调用。
- 同时 hook `KeySetManagerService.checkUpgradeKeySetLocked` / `shouldCheckUpgradeKeySetLocked`（仅 key rotation 包）可加，同一开关下；第一版可先不做、写明限制。
- 不做/后续：权限冲突检查（`doesSignatureMatchForPermissions`，仅当修改版 APK 声明了原包/系统权限才可能触发 -112/-126/-127）、`assertMinSignatureSchemeIsValid`（新包必须 v2+ 签名）、sharedUserId 共享 uid 场景（hook 内对 `sharedUserSetting != null` 的情况建议**不绕过**，防止破坏签名共享 uid 的系统稳定性）。
- 保护：保护前缀 + `sharedUserSetting != null` 不绕过；开关默认关。

### 3.3 未知来源校验（可放 v1.2 同版，低风险；也可提前）

- 纯 `com.android.packageinstaller` 进程内（v1.1 已在此进程）：hook `InstallRepository` 的未知来源检查阶段 / `InstallLaunch` 中 `AppOpsManager` 检查，或更简单——不 hook，让用户按系统提示点「允许来自此来源的应用」。建议 v1.2 里仍做 hook 作为可选开关 `enable_unknown_source_bypass`（默认关，易）。

### 3.4 testOnly 绕过（可选，`enable_testonly_bypass`）

- 需要在 system_server 侧 hook `PackageInstallerService.createSessionInternal` 或 `InstallPackageHelper.java:1944` 的 `isTestOnly && (installFlags&4)==0` 判定，让传入的 `-t` flag 不被清掉。第一版可不做。

## 4. 不做清单

- 不绕过 `MIN_INSTALLABLE_TARGET_SDK` / minSdk 过高（解析阶段硬校验，面散且可能破坏系统）；不做 Play Protect / 系统验证器绕过；不改安装结果广播、`EventResultPersister`、logcat（用户 2026-12-21 指示）；不碰系统级遥测包。

## 5. 备份、回滚与崩溃恢复（上真机前必须完成）

1. **上真机前备份（脚本 `scripts/backup-lsposed.sh`）**：
   - 用 root 把 `/data/adb/lspd/config/modules_config.db`（含 `-wal`/`-shm`）复制到 `/data/local/tmp` 再 `adb pull` 到 `backup/pre-v1.2-系统框架-<时间>/`。
   - 同时保存：当前 LSPosed 启用状态（sqlite 查询 `modules_state`/`scope` 导出为文本）、已装模块 APK 路径（`pm path com.ohmy.nativeinstaller`）、v1.1 APK 副本。
   - 记录当前与 LSPosed 相关的模块列表（`/data/adb/modules`、`/data/adb/lspd` 文件清单）。
2. **ADB 一键停用/回滚脚本 `scripts/rollback-v1.2.sh`**（在电脑端执行）：
   - `disable`：用 root 从备份库恢复 `modules_config.db`（或把 `com.ohmy.nativeinstaller` 的 `scope` 表中 `android` 行删除、`modules_state` 保持安装器作用域）→ `adb shell su -c "am force-stop android"`? 不行，force-stop 系统不行；改库后需重启生效。轻量路径：卸载模块 `adb uninstall com.ohmy.nativeinstaller`（若系统仍能起来/能 adb），或把 LSPosed 整个停用（见 3）。
   - `disable-lsposed`（卡开机/Bootloop 恢复）：`adb shell su -c "touch /data/adb/modules/zygisk_lsposed/disable"`（若模块目录名不同需先确认），重启后 LSPosed 不注入，系统恢复正常；恢复时删除该 `disable` 文件。
   - 说明：临时 root（LSPrivilege）重启后失效，卡开机时可能没有 root 可用；因此**改库/停用 LSPosed 的恢复命令最好在启用「系统框架」作用域之前就验证一遍当前 root 下可执行**（仅检查路径与文件是否存在，不做写入）。
3. **恢复路径文字版（给机主）**：
   - 若勾选「系统框架」且重启后卡动画/反复重启：长按电源重启进入安全模式（若本机支持）/ 或按键组合停用 LSPosed；或电脑端 `adb` 执行上述 `disable-lsposed`（若临时 root 已失效，则先在电脑端确认 LSPrivilege 能否重新激活；不行就走恢复出厂/卡刷不属于本方案）。
   - 结论：**只有在机主明确同意并确认恢复手段可用后，才在手机 LSPosed 管理器里勾选「系统框架」并重启**；不勾选 = 零风险维持 v1.1。

### 5.1 软重启说明（机主手机实际使用，2026-12-21 补充）

- 机主手机上的重启都是**软重启**（不重开内核，只重启 zygote / system_server 一类）：LSPosed 作用域配置在 system_server 启动时读取，软重启只要真正重启了 zygote / system_server 即可注入，日志照旧看 `/data/adb/lspd/log/modules_*.log`。
- 软重启下内核 / failsafe 仍在；临时 root（LSPrivilege）一般仍在，不用重新激活；iptables 规则预期保留，届时用 `bash scripts/installer-network-block.sh status` 只读核实，不要假设已失效。
- 若软重启方式（例如某些工具只重启 surfaceflinger 等）后日志显示没有注入，提示用户需要真正重启 zygote / system_server（或硬重启），不要自行重启或改配置。
- 硬重启（关机/重启整机）才会清掉临时 root 与 iptables 规则；`rollback-v1.2.sh` 的 `disable-lsposed`/`restore-config` 生效需要重启，软重启若不含 zygote / system_server 则不算。

## 6. 实现与上真机步骤（获批准后）

1. 模块 `AndroidManifest.xml` 的 `xposedscope` 增加 `android`；`HookEntry` 增加 system_server 分支，调用新类 `CorePatchHooks.install(lpparam.classLoader)`（只在 `android` 进程）。
2. 新增设置 Activity（3 个默认关闭开关）+ `CorePatchPrefs` 读取。
3. 构建 `dist/OhMyNativeInstaller-v1.2.apk`（versionCode 3），先 adb 安装（可撤销）并确认不勾「系统框架」时日志显示 `system_server hook skipped (scope disabled)` 或只有安装器 hook，功能与 v1.1 一致。
4. 机主手动在 LSPosed → 模块 → OhMy Native Installer → 作用域勾选「系统框架」+ 安装器 → 重启（软重启需真正重启 zygote / system_server，见 §5.1）；打开模块 App 打开开关；先用非重要测试包（非系统、可备份数据）验证：正常安装、降级安装（versionCode 调低）、同包名不同签名覆盖；并确认普通安装/系统 App 更新不受影响。
5. 每次测试后核对 LSPosed 日志（`/data/adb/lspd/log/modules_*.log`）与 `logcat` 无异常崩溃，记录结果。

## 7. 风险清单（用户决策参考）

- system_server hook 异常 → 卡开机/重启循环（需 §5 恢复手段）；OTA 后类名/行号变化 → hook 失败默认 fail-safe 不绕过，退回原系统逻辑（不崩）。
- 换签覆盖：旧 App 的 Keystore/账号/签名权限/共享签名校验失效；官方渠道后续不能直接更新；误覆盖系统包风险 —— 用保护前缀 + 默认关 + 用户手动开开关降低。
- 降级：数据库/应用数据可能被旧版 App 写坏（系统不会自动降级数据 schema），属用户自担；对预装系统 App 降级由 checkDowngrade 保护前缀拦截。
- 未知来源/testOnly 绕过：安装门槛降低，仅影响侧载场景，不破坏系统功能。
