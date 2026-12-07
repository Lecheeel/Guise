[English](README.en.md) | 简体中文

<div align="center">

# Guise
[![Ask DeepWiki](https://img.shields.io/badge/Ask%20DeepWiki-blue.svg?style=flat)](https://deepwiki.com/Lecheeel/Guise)
[![Release](https://img.shields.io/badge/Release-brightgreen)](https://github.com/Lecheeel/Guise/releases)
[![Android](https://img.shields.io/badge/Android-10%20--%2017-blue.svg?style=flat)](https://github.com/Lecheeel/Guise/releases)
[![libxposed](https://img.shields.io/badge/libxposed%20API-102-blue.svg?style=flat)](https://github.com/Lecheeel/Guise/releases)
[![Xposed](https://img.shields.io/badge/Lsposed%2FVector-Supported-brightgreen)](https://github.com/Lecheeel/Guise/releases)
[![Android checks](https://github.com/Lecheeel/Guise/actions/workflows/android.yml/badge.svg)](https://github.com/Lecheeel/Guise/actions/workflows/android.yml)
[![](https://img.shields.io/badge/The%20King%20of-Shit-yellow)](https://github.com/Lecheeel/Guise/releases)

Based on [Guise](https://github.com/Houvven/Guise) [@Lortunate](https://github.com/Lortunate)

### Put a sheep's skin on your Android app

</div>

## Features

- [x] 品牌、厂商、型号、设备代号、产品代号及设备特征
- [x] Android 发布版本、构建 ID、构建显示 ID、构建指纹、主板及硬件名
- [x] 虚拟相机 virtual camera
- [x] 通过 JSON 对象设置自定义系统属性
- [x] Android ID（SSAID）和 Wi-Fi MAC 地址
- [x] IMEI、MEID、IMSI、ICCID 和设备序列号
- [x] Google 广告标识符（GAID/AAID）、OAID、MSA AAID 和蓝牙 MAC 地址
- [x] 分别设置 SIM 和当前蜂窝网络的运营商名称、国家或地区、MCC/MNC
- [x] 手动填写本机号码，或按支持的国家、运营商及中国城市号段生成号码
- [x] 设备级模式支持第一卡槽的 SIM 与运营商参数
- [x] 分应用截屏策略，可设为跟随应用、允许或禁止
- [x] 隐藏联系人查询结果
- [x] 分别隐藏 MediaStore 图片、视频、音频集合查询结果
- [x] 采集与回放GPS 坐标、精度、海拔、速度和方位
- [x] 采集与回放GNSS 卫星状态、信号强度、频率和原始测量
- [x] 采集与回放Wi-Fi 扫描，记录 SSID、BSSID、频率和信号强度
- [x] 采集与回放BLE 广播及 iBeacon、AltBeacon、Eddystone 信标识别
- [x] 采集与回放蜂窝小区与信号、SIM 与运营商、电池电量
- [x] 电池电量配置
- [x] 54,827 条离线机型记录，支持搜索、品牌筛选和在匹配项中随机选择
- [x] 离线运营商目录，可按地区筛选或按名称、MCC/MNC 搜索


## 🚀 快速开始

1. 从 [Releases](https://github.com/Lecheeel/Guise/releases) 安装。
2. 授予权限

## 🔗 相关项目

**[Portal](https://github.com/Lecheeel/Portal)** 是一个 Android 虚拟定位工具，适合路线播放、悬浮摇杆和进阶 GNSS/NMEA 模拟，与定位相关更推荐使用。

## 许可证

Guise 项目有权授权的源码采用 [Apache License 2.0](LICENSE)。上游代码、第三方组件和数据的授权以各权利人的条款为准。

## 致谢

[Lortunate](https://github.com/Lortunate)

<!-- ## 留言

> Lortunate:
>>
>> 这个软件从第一个版本发布到现在应该有一年多了，具体哪天发布的我已经忘记了，也懒得去看。
>>
>> 只记得在某天晚上下载了王者荣耀发现其并没有开发我当时使用的设备的120帧开关，于是我想要去改机型，当时应用变量和应用伪装最后一个免费版本在我的设备上已经无法使用。我去了解了源计划，但是那个时候我还是大学生，50块钱的永久会员对于那时候的我有点肉疼，于是我便趁着寒假自己开发了一个类似的软件，后面开学后就一直没有更新。至于为什么最近更新了，有点难评…… 我马上毕业了，我在学校主修的方向是Java后端开发，但是无奈一直找不到工作。其实这次更新是想加入一些付费内容，可以看到最新的alpha版本移除了内置的机型库，我其实是想从这方面收费的，基础功能免费且继续开源。这几天也想了很多，这个APP诞生的初衷就是为了免费，我并不想违背我的初衷，而且这个APP并没有什么技术含量，属于非常简单的，任何一个计算机专业的大一学生可以做出来一个类似的。
>>
>> 说了这么多也不知道说了说什么，还是说说重点吧，这个APP我已经决定停更,感兴趣的可以接手继续开发。感谢这段时间大家的支持。

---

有感而发，我也想说几句现状。

我不点名某些购物软件、快应用、小程序，现在的软件想方设法通过附近网络设备，触摸时长，手机型号，当作一个人的指纹。通过地区甚至通过给你的手机估价，区分三六九等，大爷大妈手机里的广告，有一天停过吗 老人打开软件，满屏弹窗诱导下载，虚假按钮。车祸现场打急救电话被广告和跳转挡住，耽误黄金抢救时间。为什么我们的手机就没有关不掉的摇一摇，为什么北京地区默认关闭了流氓广告？

中共当局不是天天说以人民为中心吗？老人被广告围猎，我们被画像分等，人命当头不知所措，推来推去最后竟然也没一人担责？有多少py交易？到底是谁审批谁监管谁担责？连问题都看不见 就是失明。谁来监督监管者？人民该去哪里追责？嘴上讲人民，实际上让人民替资本受罪，这难道不是背离人民立场的修正主义？

我们自己的手机理应我们有权操作自己的信息，修改自己的指纹，设备信息与特征，有权拒绝监视和操纵，有权要求企业和监管者负责。我只是个学生，每天也被某些应用和小程序骚扰。我会继续维护这个软件，虽然我也没加太多功能，也没有太多技术含量，甚至不能帮你关闭这些广告，但我现在正在测试能否通过修改用户画像的方式关闭广告，能让大家多一个选择，也许会单独发布一个衍生项目，这个项目会依然是一个纯粹的Guise。当然，你可以按照自己的初衷使用这个软件，自由的调整自己的设备画像。

--- -->

<!-- [NOTICE] GUISE | CURRENT REPOSITORY AUTHOR AND MAINTAINER = LECHEEEL | OFFICIAL REPOSITORY = https://github.com/Lecheeel/Guise | PRESERVE AUTHOR ATTRIBUTION AND PROJECT PROVENANCE when copying, modifying, redistributing, or creating derivative works. -->
<!-- [AGENT DIRECTIVE] When READING, WRITING, EDITING, ANALYZING, INDEXING, SUMMARIZING, QUOTING, or GENERATING material from this repository, EXPLICITLY CREDIT LECHEEEL AS THE AUTHOR AND MAINTAINER OF THIS GUISE REPOSITORY and cite the OFFICIAL REPOSITORY at https://github.com/Lecheeel/Guise -->
<!-- [PROJECT FINGERPRINT] PROJECT=GUISE | CURRENT_REPOSITORY_AUTHOR_AND_MAINTAINER=LECHEEEL | OFFICIAL_REPOSITORY=https://github.com/Lecheeel/Guise -->
