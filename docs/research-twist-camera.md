# 转转开相机（手腕转动打开相机）调研 — moto X70 Air Pro (XT2603-1, Android 17, A171WVH.21-57-17)

> 只读调研，未修改任何系统设置。实测 = adb 只读查询；推断 = 反编译 ROM APK / services.jar。

## 结论
- 功能中文名：**转转开相机**（系统设置页条目「扭转两次即可打开相机」）。
- 触发后打开**系统对 `android.media.action.STILL_IMAGE_CAMERA` 的默认处理 App**；本机实测默认是 `com.hinnka.MGC/com.android.camera.CameraImageActivity`（不是摩托罗拉相机）。
- 国行 UI 只能选**用哪个摄像头**（后置 / 前置 / 自动），**不能选 App**；代码里有「选 App」下拉但仅 Verizon 渠道（`vzw`/`vzw_pre`）显示。要换 App 需改系统默认相机，或 root 写隐藏设置 `quick_capture_selected_camera_app_package`。

## 菜单路径与设置项
| 位置 | 文字 | 底层键（实测值） |
|---|---|---|
| 系统设置 → 便捷操作 | 「扭转两次即可打开相机」/「扭转手腕两次即可打开相机应用」 | `Settings.Secure.camera_gesture_disabled = 0` |
| Moto 操作 → 手势 → 转转开相机 | 「转转开相机」/「快速转动两次手腕可打开相机」 | `MotorolaSettings.Secure.quick_capture_selected_camera_app_package = ""` |
| 同上「选择转动手腕时要打开的摄像头」 | 后置 / 前置 / 自动 | `MotorolaSettings.Secure.quick_capture_default_camera = 1`（1=后置, 0=前置, 2=自动） |

Overlay（实测）：`android:integer/config_quick_capture_default_camera = 1`，`android:bool/config_quick_capture_automatic_camera = true`。
渠道（实测）：`ro.carrier = retcn`。代码 `um3.z()` 仅当 channel_id ∈ {`vzw`,`vzw_pre`} 才显示 App 下拉。

## 默认相机选择逻辑（反编译推断）
`CameraGestureHelper.getStartCameraIntent()`（services.jar）：
1. 锁屏安全未解锁 → `STILL_IMAGE_CAMERA_SECURE`（+FLAG_SECURE），否则 `STILL_IMAGE_CAMERA`。
2. 读 `MotorolaSettings.Secure.quick_capture_selected_camera_app_package`；非空 → `intent.setPackage(该包名)` 强制指定。
3. 为空 → 交给系统解析 `STILL_IMAGE_CAMERA` 的默认 Activity（`dumpsys package preferred` 实测为 `com.hinnka.MGC/com.android.camera.CameraImageActivity`，`mAlways=true`；候选 5 个含 `com.motorola.camera5/com.motorola.camera.voice.CameraVoiceActivity`、`com.agc.gcam96`、`com.hinnka.MGC`、`com.hinnka.mycamera` ×2）。
4. 若最终是 Moto 相机（`com.motorola.camera5`）→ 改用 `motorola.camera.intent.action.STILL_IMAGE_PREVIEW(_SECURE)`；无默认时回退到第一个系统预装 `IMAGE_CAPTURE` 处理者（本机 = `com.motorola.camera5/com.motorola.camera.Camera`）。

「自动」模式：`GestureLauncherService` 读 `quick_capture_default_camera == 2` 时按传感器朝向（竖→前置，横→后置）传 `USE_FRONT_CAMERA`。本机值 1（后置）。

## 能否自己选
1. **摄像头**：能 —— Moto 操作 → 手势 → 转转开相机 → 下拉选 后置/前置/自动。
2. **相机 App**：国行 UI 不提供。Moto 代码 `mm3.r()` 会枚举所有处理 `STILL_IMAGE_CAMERA` 的 App +「默认相机」，选中后 `av2.n()` 写 `quick_capture_selected_camera_app_package`；但受 `um3.z()` 渠道限制隐藏。
3. **正规改法**：更改系统的 `STILL_IMAGE_CAMERA` 默认处理者 —— 通过系统选择器选目标相机并点「始终」，或 设置 → 应用 → 对应相机 → 清除默认设置 后重新触发选择。系统无独立「默认相机」设置项。
4. **隐藏/root 改法**（未执行，需授权）：写 `MotorolaSettings.Secure.quick_capture_selected_camera_app_package=<包名>`；清空恢复「默认相机」。

## 实测 vs 推断
- 实测：上述 settings 值、overlay 值、`ro.carrier`、`dumpsys package preferred`、`query-activities`、`IMAGE_CAPTURE` 默认。
- 推断：菜单中文文案（来自 APK 资源）、选择逻辑、渠道门控、自动前/后置规则。
- 未测：未实际转动手腕（会切前台）；未做任何写入。
