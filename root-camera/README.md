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
adb push build/guise-camera/k50-output-probe/run-k50.sh /data/local/tmp/guise-camera-load/
adb shell 'su -M -c "cd /data/local/tmp/guise-camera-load && chmod 700 camera-service-probe-launcher && chmod 644 upper/libguise_camera_diag.so && chcon u:object_r:system_lib_file:s0 upper/libguise_camera_diag.so && sh run-k50.sh"'
```

测试进程使用 CameraService 的 UID 和 SELinux 域。扩展库及素材只在该进程的私有挂载命名空间中可见。脚本超时或者退出后恢复由 init 管理的 CameraService。验证期间可将 `debug.guise.camera.root_probe` 设为 `0`，检查同一进程内恢复实拍。

实测保存了 3000×4000 JPEG 和 1920×1080 MP4。录像为 135 帧、约 4.5 秒，三个抽样帧的八个色条各通道最大误差为 2。JPEG 保留了同一组色条和对应顺序，厂商 ISP 处理后的亮度和色调仍有差异。

## 本地素材

用 FFmpeg 生成帧文件，启动验证前上传。图片使用 `--image`；视频省略该选项，由 CameraService 按捕获时间戳循环取帧。预览、录像和 RAW16 共用同一帧源。帧文件上限为 128 MiB，可通过 `--width`、`--height` 和 `--fps` 控制输出大小。

```sh
python root-camera/probe/pack_media.py source.png build/guise-camera/frames.gvc --image
adb push build/guise-camera/frames.gvc /data/local/tmp/guise-camera-load/frames.gvc
adb shell 'su -M -c "cd /data/local/tmp/guise-camera-load && cp frames.gvc upper/frames.new && chown 0:0 upper/frames.new && chmod 644 upper/frames.new && chcon u:object_r:system_lib_file:s0 upper/frames.new && mv upper/frames.new upper/frames.gvc"'
```

K50 已从本地图片生成预览和 3000×4000 JPEG。另用一段约 2.4 秒的红绿蓝视频连续录制 4.57 秒，保存的 1080p MP4 有 126 帧，解码确认三个颜色按原顺序重复。将 `upper/frames.gvc` 从验证目录移除即可在下次启动时使用内置色条。图片和视频的 APK 选择入口仍待接入。
