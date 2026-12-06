# Android 14 / API 34

AOSP 基线为 `android-14.0.0_r1`。核验日期为 2026-12-06。

- `CameraDeviceImpl.configureStreamsChecked` 创建输出流并保留应用侧的 Surface 与 stream ID 映射。`finalizeOutputConfigs` 为已配置的延迟流绑定 Surface。[CameraDeviceImpl.java](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-14.0.0_r1/core/java/android/hardware/camera2/impl/CameraDeviceImpl.java)
- `OutputConfiguration(Size, Class)` 可以先声明 SurfaceTexture 或 SurfaceView，待 Surface 就绪后再完成绑定。[OutputConfiguration.java](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-14.0.0_r1/core/java/android/hardware/camera2/params/OutputConfiguration.java)
- `CameraDeviceClient` 从 Java 和 NDK 客户端接收流配置及请求。延迟流的 `finalizeOutputConfigurations` 最终调用 `setConsumerSurfaces` 并登记 producer Binder 与 stream ID。[CameraDeviceClient.cpp](https://android.googlesource.com/platform/frameworks/av/+/refs/tags/android-14.0.0_r1/services/camera/libcameraservice/api2/CameraDeviceClient.cpp)
- `Camera3OutputStream` 在 HAL 返回输出缓冲区后排队给消费者。改写此层需处理 fence、gralloc 格式与步幅、时间戳和 JPEG BLOB。BufferQueue 对同一队列只接受一个连接中的 producer。[Camera3OutputStream.cpp](https://android.googlesource.com/platform/frameworks/av/+/refs/tags/android-14.0.0_r1/services/camera/libcameraservice/device3/Camera3OutputStream.cpp) · [BufferQueueProducer.cpp](https://android.googlesource.com/platform/frameworks/native/+/refs/tags/android-14.0.0_r1/libs/gui/BufferQueueProducer.cpp)
- `CameraManager.injectCamera` 提供系统级会话切换。CameraService 检查注入权限，并使用已登记的外部相机 ID。以本地文件为源需要一个提供该相机 ID 的合成 Camera Provider。[CameraManager.java](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-14.0.0_r1/core/java/android/hardware/camera2/CameraManager.java) · [ICameraService.aidl](https://android.googlesource.com/platform/frameworks/av/+/refs/tags/android-14.0.0_r1/camera/aidl/android/hardware/ICameraService.aidl) · [CameraService.cpp](https://android.googlesource.com/platform/frameworks/av/+/refs/tags/android-14.0.0_r1/services/camera/libcameraservice/CameraService.cpp)

K50 的 MediaTek ROM 使用 HIDL Camera Provider 2.6 `internal/0`，枚举的相机设备为 HAL 3.6。MIUI 相机的拍照模式以厂商模式 36869 创建延迟预览，再绑定一个 SurfaceTexture。常规分析读帧和厂商 ISP 重处理 JPEG 走各自的输出路径。

独立 root 后端可以把合成 Camera Provider 接到 CameraService，由系统把同一帧源交给各路输出。使用 AOSP 注入接口时，HIDL 路径要求替代设备实现 HAL 3.7 的 `ICameraInjectionSession.configureInjectionStreams`。移植到 K50 还需验证 Provider 注册、会话格式和厂商拍摄管线。[HidlCamera3Device.cpp](https://android.googlesource.com/platform/frameworks/av/+/refs/tags/android-14.0.0_r1/services/camera/libcameraservice/device3/hidl/HidlCamera3Device.cpp)
