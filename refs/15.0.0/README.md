# Android 15 / API 35

AOSP 基线为 `android-15.0.0_r1`。核验日期为 2026-12-06。

- Virtual Device 的虚拟相机提供合成帧输入 Surface，并通过 Camera Provider 输出给虚拟设备中的应用。Provider 与设备会话的实现可用于比较输出规格、请求和时间戳管理。[Virtual Camera 源码](https://android.googlesource.com/platform/frameworks/av/+/refs/tags/android-15.0.0_r1/services/camera/virtualcamera/) · [VirtualDeviceManager.java](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-15.0.0_r1/core/java/android/companion/virtual/VirtualDeviceManager.java)
- Android 外接相机参考实现由 Camera Provider 枚举 V4L2 设备。主机 ROM 需要配置相应 Provider、Treble 清单和 SELinux 规则。[外接 USB 相机](https://source.android.com/docs/core/camera/external-usb-cameras)
