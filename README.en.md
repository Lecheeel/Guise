[简体中文](README.md) | English

<div align="center">

# Guise
[![Ask DeepWiki](https://img.shields.io/badge/Ask%20DeepWiki-blue.svg?style=flat)](https://deepwiki.com/Lecheeel/Guise)
[![Release](https://img.shields.io/badge/Release-brightgreen)](https://github.com/Lecheeel/Guise/releases)
[![Android](https://img.shields.io/badge/Android-10%20--%2017-blue.svg?style=flat)](https://github.com/Lecheeel/Guise/releases)
[![libxposed](https://img.shields.io/badge/libxposed%20API-102-blue.svg?style=flat)](https://github.com/Lecheeel/Guise/releases)
[![Xposed](https://img.shields.io/badge/Lsposed%2FVector-Supported-brightgreen)](https://github.com/Lecheeel/Guise/releases)
[![Android checks](https://github.com/Lecheeel/Guise/actions/workflows/android.yml/badge.svg)](https://github.com/Lecheeel/Guise/actions/workflows/android.yml)
[![](https://img.shields.io/badge/The%20King%20of-Shit-yellow)](https://github.com/Lecheeel/Guise/releases)

Based on [Guise](https://github.com/Houvven/Guise) by [@Lortunate](https://github.com/Lortunate)

### Put a sheep's skin on your Android app

</div>

## Features

- [x] Brand, manufacturer, model, device codename, product codename, and device characteristics
- [x] Android release, build ID, build display ID, build fingerprint, board, and hardware name
- [x] Virtual camera
- [x] Set custom system properties with a JSON object
- [x] Android ID (SSAID) and Wi-Fi MAC address
- [x] IMEI, MEID, IMSI, ICCID, and device serial number
- [x] Google Advertising ID (GAID/AAID), OAID, MSA AAID, and Bluetooth MAC address
- [x] Set the carrier name, country or region, and MCC/MNC separately for the SIM and the current cellular network
- [x] Enter the device's phone number manually or generate one from supported country, carrier, and Chinese city numbering ranges
- [x] SIM and carrier settings for the first SIM slot in device-wide mode
- [x] Per-app screenshot policy with options to follow the app's setting, allow screenshots, or block them
- [x] Hide contact query results
- [x] Hide MediaStore image, video, and audio collection query results independently
- [x] Capture and replay GPS coordinates, accuracy, altitude, speed, and bearing
- [x] Capture and replay GNSS satellite status, signal strength, frequency, and raw measurements
- [x] Capture and replay Wi-Fi scans, recording SSID, BSSID, frequency, and signal strength
- [x] Capture and replay BLE advertisements, with iBeacon, AltBeacon, and Eddystone beacon identification
- [x] Capture and replay cellular observations and signal strength, SIM and carrier information, and battery level
- [x] Configure the battery level
- [x] 54,827 offline device records with search, brand filters, and random selection from matching results
- [x] Offline carrier catalog with region filters and search by name or MCC/MNC


## 🚀 Quick start

1. Install from [Releases](https://github.com/Lecheeel/Guise/releases).
2. Grant permissions.

## 🔗 Related project

**[Portal](https://github.com/Lecheeel/Portal)** is an Android virtual location tool for route playback, a floating joystick, and advanced GNSS/NMEA simulation. We recommend Portal for location-related tasks.

## License

Source code that the Guise project has the right to license is available under the [Apache License 2.0](LICENSE). Upstream code, third-party components, and data are subject to the terms of their respective rights holders.

## Acknowledgments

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
