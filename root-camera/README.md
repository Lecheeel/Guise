# 系统虚拟相机

打开 Guise 的「虚拟相机」，选择目标应用和素材，从系统后端启动。Guise App 需要在设备的 root 管理器中获得超级用户授权。启动时 CameraService 必须空闲。停用后恢复由 init 管理的相机服务，目标应用可重新打开相机获取实拍画面。

- K50 `OS2.0.10.0.ULNCNXM` 支持原厂相机的预览、拍照和录像。选择原厂相机或全局时启用 MediaTek ISP 成片处理。
- 小米 11 Ultra `OS2.0.7.0.UKACNXM` 复用 CameraService 后端，支持原厂预览、标准 JPEG 和录像。原厂编码器使用高通 NV12 UBWC 缓冲。CameraService 等待原厂输出栅栏后，通过 EGL 将同一素材帧写入编码器原有的缓冲区，再交回原厂管线。

APK 构建用 NDK `30.0.16248370` 从固定的 Android 14 平台快照编译系统后端。相机服务保留系统 UID 和 SELinux 域，按 CameraService 认证的包名和 UID 关联合格的 Camera1 或 Camera2 客户端与其相机设备。异步创建的输出流沿用该设备的作用域。独立媒体进程提供图片和循环视频。CameraService 与 ISP 在私有挂载命名空间读取同一份素材，按捕获时间戳选帧。MediaTek 扩展在 RAW 重处理阶段为当前客户端的拍照请求选帧，在最终 JPEG 交付时沿用该帧。

## 命令行验证

原厂相机仍使用原厂 HAL。扩展在 CameraService 将输出缓冲区交给消费者前写入预览、分析、录像、标准 JPEG 和 RAW16。RAW16 的 Bayer 排列和黑白电平取自流对应的物理或逻辑相机元数据。MIUI 的 YV12 调参流和原厂捕获元数据原样交付 ISP。K50 原厂相机的主摄、前摄、超广角均实测取景和普通 JPEG 成片。非对称测试图的成片方向、前摄镜像和取景一致。主摄实测 1080p 循环录像和录像快照。以下命令行入口用于单独验证 CameraService 扩展。

独立前台测试应用在该固件实测 Camera1 NV21 和 Camera2 YUV 分析帧，以及两种 API 的标准 JPEG。另一个未选中的应用获取实拍 JPEG。撤销目标应用的相机权限后，CameraService 拒绝开启相机。

### 本机编译

连接 K50 后运行。构建脚本校验 ROM 指纹和 CameraService 库哈希，获取固定版本的 AOSP VNDK 头文件，并从测试设备读取链接所需的平台库。

```powershell
python root-camera/probe/build_k50.py --sdk "$env:LOCALAPPDATA/Android/SDK" --ndk 30.0.16248370 --serial DEVICE_SERIAL --out build/guise-camera/k50-output-probe
```

### 真机验证

测试前停止 Guise 的应用侧虚拟相机并清除其目标，退出相机应用。使用设备的 `adb` 执行以下命令，然后在 60 秒内打开原厂相机。验证结束后恢复原来的 Guise 目标和会话状态。

```sh
adb shell 'mkdir -p /data/local/tmp/guise-camera-load/upper'
adb push build/guise-camera/k50-output-probe/libguise_camera_diag.so /data/local/tmp/guise-camera-load/upper/
adb push build/guise-camera/k50-output-probe/camera-service-probe-launcher /data/local/tmp/guise-camera-load/
adb push build/guise-camera/k50-output-probe/run-k50.sh /data/local/tmp/guise-camera-load/
adb shell 'su -M -c "cd /data/local/tmp/guise-camera-load && chmod 700 camera-service-probe-launcher && chmod 644 upper/libguise_camera_diag.so && chcon u:object_r:system_lib_file:s0 upper/libguise_camera_diag.so && sh run-k50.sh"'
```

测试进程使用 CameraService 的 UID 和 SELinux 域。扩展库及素材只在该进程的私有挂载命名空间中可见。脚本超时或者退出后恢复由 init 管理的 CameraService。验证期间可将 `debug.guise.camera.root_probe` 设为 `0`，检查同一进程内恢复实拍。

实测保存了 3000×4000 JPEG 和 1920×1080 MP4。录像为 135 帧、约 4.5 秒，三个抽样帧的八个色条各通道最大误差为 2。JPEG 保留了同一组色条和对应顺序，厂商 ISP 处理后的亮度和色调仍有差异。

### 本地素材

用 FFmpeg 生成帧文件，启动验证前上传。图片使用 `--image`。处理视频时省略这个选项，CameraService 会按捕获时间戳循环取帧。预览、录像和 RAW16 共用同一帧源。帧文件上限为 128 MiB，可通过 `--width`、`--height` 和 `--fps` 控制输出大小。

```sh
python root-camera/probe/pack_media.py source.png build/guise-camera/frames.gvc --image
adb push build/guise-camera/frames.gvc /data/local/tmp/guise-camera-load/frames.gvc
adb shell 'su -M -c "cd /data/local/tmp/guise-camera-load && cp frames.gvc upper/frames.new && chown 0:0 upper/frames.new && chmod 644 upper/frames.new && chcon u:object_r:system_lib_file:s0 upper/frames.new && mv upper/frames.new upper/frames.gvc"'
```

K50 已从本地图片生成预览和 3000×4000 JPEG。另用一段约 2.4 秒的红绿蓝视频连续录制 4.57 秒，保存的 1080p MP4 有 126 帧，解码确认三个颜色按原顺序重复。将 `upper/frames.gvc` 从验证目录移除即可在下次启动时使用内置色条。
