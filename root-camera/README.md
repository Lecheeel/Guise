# K50 CameraService 输出验证

原厂相机仍使用原厂 HAL。测试库在 CameraService 将输出缓冲区交给消费者前，写入预览、分析、录像和 RAW16 色条。MIUI 普通拍照的 YV12 调参流和原厂捕获元数据原样交付 ISP。当前验证覆盖 K50 `OS2.0.10.0.ULNCNXM` 的主摄和 `com.android.camera`。

## 本机编译

连接 K50 后运行。构建脚本校验 ROM 指纹和 CameraService 库哈希，获取固定版本的 AOSP VNDK 头文件，并从测试设备读取链接所需的平台库。

```powershell
python root-camera/probe/build_k50.py --sdk "$env:LOCALAPPDATA/Android/SDK" --ndk 30.0.16248370 --serial DEVICE_SERIAL --out build/guise-camera/k50-output-probe
```

## 真机验证

测试前停止 Guise 的应用侧虚拟相机并清除其目标，退出相机应用。使用设备的 `adb` 执行以下命令，然后在 60 秒内打开原厂相机。验证结束后恢复原来的 Guise 目标和会话状态。

```sh
adb shell 'mkdir -p /data/local/tmp/guise-camera-load/upper'
adb push build/guise-camera/k50-output-probe/libguise_camera_diag.so /data/local/tmp/guise-camera-load/upper/
adb push build/guise-camera/k50-output-probe/camera-service-probe-launcher /data/local/tmp/guise-camera-load/
adb push root-camera/probe/run-k50.sh /data/local/tmp/guise-camera-load/
adb shell 'su -M -c "cd /data/local/tmp/guise-camera-load && chmod 700 camera-service-probe-launcher && chmod 644 upper/libguise_camera_diag.so && chcon u:object_r:system_lib_file:s0 upper/libguise_camera_diag.so && sh run-k50.sh"'
```

测试进程使用 CameraService 的 UID 和 SELinux 域。扩展库只在该进程的私有挂载命名空间中可见。脚本超时或者退出后恢复由 init 管理的 CameraService。验证期间可将 `debug.guise.camera.root_probe` 设为 `0`，检查同一进程内恢复实拍。

实测保存了 3000×4000 JPEG 和 1920×1080 MP4。录像为 135 帧、约 4.5 秒，三个抽样帧的八个色条各通道最大误差为 2。JPEG 保留了同一组色条和对应顺序，厂商 ISP 处理后的亮度和色调仍有差异。这个验证程序使用内置色条，尚未接入 APK 中的图片和循环视频选择。
