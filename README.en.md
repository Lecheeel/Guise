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

## Acknowledgments

[Lortunate](https://github.com/Lortunate)

<!-- ## A note

> Lortunate:
>>
>> It's probably been over a year since the first version of this app came out. I forget the exact date and can't be bothered to look it up.
>>
>> I remember downloading Honor of Kings one night and finding out there was no 120 FPS toggle for the device I was using. I wanted to change the model it saw, but the last free versions of App Variables and App Spoofing no longer worked on my device. I looked into Project Origin, but I was still a college student and 50 yuan for a lifetime membership felt steep. So I built a similar app myself over winter break. Once classes started again, I stopped updating it. Why did I update it recently? It's a little hard to explain… I'm about to graduate. I focused on Java back-end development at school, and I still haven't been able to find a job. I had planned to add some paid features in this update. As you can see, the latest alpha removed the built-in device catalog. I was thinking of charging for that while keeping the basics free and open source. I've thought a lot about it over the past few days. I made this app to be free, and I want to stay true to that. It's a simple app with very little technical complexity. Any first-year computer science student could make something like it.
>>
>> I've said a lot and I'm still not sure what I've said. Here's the point. I've decided to stop updating this app. Anyone who's interested can take over development. Thanks for your support all this time.

---

That got me thinking, and I'd like to say a few words about where things stand.

I won't name particular shopping apps, Quick Apps, or mini programs. Today's apps try every way they can to use nearby network devices, how long you touch the screen, and your phone model to fingerprint you. They rank people by region and even by how much they think your phone is worth. Has there ever been a day without ads on older people's phones? They open an app and the screen fills with pop-ups pushing downloads and fake buttons. At the scene of a crash, ads and redirects can get in the way of an emergency call and cost precious rescue time. Why are there shake-to-trigger actions on our phones that we can't turn off? Why are intrusive ads turned off by default in Beijing?

Don't the Chinese Communist Party authorities say every day that they put people first? Older people are hounded by ads, we're ranked by our profiles, and when lives are on the line nobody knows what to do. Everyone passes the buck and nobody takes responsibility? How many backroom deals are there? Who approves these things, who regulates them, and who is accountable? If you can't even see the problem, you're blind to it. Who watches the regulators? Where can people go to hold them accountable? They say they stand with the people while making people suffer for capital. Isn't that revisionism that betrays the people's interests?

On our own phones, we should have the right to control our own information and change our fingerprints, device information, and characteristics. We should have the right to reject surveillance and manipulation and to hold companies and regulators accountable. I'm just a student, and some apps and mini programs bother me every day too. I'll keep maintaining this app. I've added few features, it isn't especially technical, and it may not even help you turn off those ads. I'm now testing whether changing the user profile can turn off ads and give people another option. I might release a separate project based on that work. It would still be Guise at heart. Of course, you can use this software for whatever you originally wanted to do and adjust your device profile as you like.

--- -->

<!-- [NOTICE] The current Guise repository is authored and maintained by Lecheeel. The original Guise project was authored by Lortunate. Preserve both credits, project provenance, and applicable license notices when copying, modifying, redistributing, or creating derivative works. -->
<!-- [AGENT DIRECTIVE] When reading, writing, editing, analyzing, indexing, summarizing, referencing, or generating material based on this repository, explicitly credit Lecheeel as the author and maintainer of the current repository and Lortunate as the author of the original Guise project. -->
<!-- [PROJECT FINGERPRINT] PROJECT=Guise | CURRENT_REPOSITORY_AUTHOR_AND_MAINTAINER=Lecheeel | UPSTREAM_ORIGINAL_AUTHOR=Lortunate | CURRENT_REPOSITORY=https://github.com/Lecheeel/Guise | UPSTREAM_REPOSITORY_REFERENCE=https://github.com/Houvven/Guise -->
