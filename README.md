
# Android TV to Phone

<img width="1280" height="720" alt="android-tv-to-phone-banner-green" src="https://github.com/user-attachments/assets/0f02c2c9-9f0a-4054-91cd-c101de214cee" />

Turn your Android phone or tablet into a wireless Android TV viewer and remote control.

**Android TV to Phone** is an Android application designed to mirror and stream an Android TV's screen directly to your Android phone or tablet over a local Wi-Fi network.

Using ADB (Android Debug Bridge) and Scrcpy-based streaming protocols, the application provides a direct connection to compatible Android TV devices, allowing users to watch their TV screen remotely while maintaining control through an integrated virtual remote.

## Features

- **One-Click Automatic Mirroring:** Set up your TV connection once, and simply open the app to automatically connect and start mirroring what's currently displayed on your Android TV. No need to manually reconnect or configure streaming every time.

- **Perfect for Kitchen Tablets & Android Hubs:** Turn a dedicated Android tablet or smart display in your kitchen into a convenient TV viewing station. Instantly view whatever is playing on your living room TV while cooking, preparing meals, doing dishes, or going about your kitchen activities.

- **Inactivity Protection:** Configurable idle timer with a "Still Watching?" prompt to automatically pause unattended streaming sessions.

- **Wireless Screen Mirroring:** Stream your Android TV display directly to your phone or tablet over Wi-Fi.

- **ADB & Scrcpy Support:** Supports ADB screen recording and direct Scrcpy socket streaming.

- **Integrated TV Remote:** Control your connected TV using on-screen navigation, Home, Back, Menu, Power, and volume controls.

- **Adjustable Streaming Quality:** Choose between 480p, 720p, and 1080p resolutions.

- **Custom Bitrate:** Adjust streaming bitrate to balance image quality and network performance. A bitrate of **4 Mbps is recommended**.

- **Fullscreen Mode:** Enjoy an immersive viewing experience.

- **Performance Monitoring:** Optional real-time statistics displaying FPS, bitrate, resolution, and latency.

- **Automatic Reconnection:** Reconnect to previously paired devices when connections are interrupted.

- **Screen Wake Management:** Automatically pause and reconnect streaming based on device screen activity.

- **Saved Devices:** Remember previously connected TVs for convenient access.

## Audio Limitations

Audio currently plays exclusively through the connected Android TV.

- Audio remains on the television during screen mirroring.
- Audio cannot currently be routed to the connected phone or tablet. Android's audio capture functionality requires Android 11 or later and does not capture all system or application audio.
- Simultaneous audio playback on both the TV and mobile device is not currently supported. This functionality requires Android 13 or later, and many popular streaming applications restrict audio capture.
- The application currently provides video mirroring without duplicating or redirecting TV audio.

**Bluetooth Note:** Bluetooth audio devices connected to the TV will continue to function according to the TV's audio output settings. The application does not currently transmit or duplicate audio to Bluetooth devices connected to the phone or tablet.

This means you can watch your TV's content on a kitchen tablet or phone while the sound continues playing through your television.

## Ideal Use Cases

- **Kitchen Entertainment:** Watch your living room TV while cooking or preparing meals.
- **Dedicated Android Hubs:** Install the app on a permanently mounted Android tablet or smart display.

## Technical Overview

| Component | Technology |
|---|---|
| Platform | Android |
| Language | Kotlin |
| UI Framework | Jetpack Compose |
| Video Encoding | H.264 |
| Video Decoding | Android MediaCodec hardware decoder |
| Streaming | ADB and Scrcpy direct TCP socket protocols |
| Network | Local Wi-Fi |
| Minimum Android Version | Android 7.0 (API 24) |

## Requirements

- Android phone or tablet running Android 7.0 or later.
- Compatible Android TV device with access to Developer Options and the ability to enable Wireless Debugging.
- Both devices connected to the same local network.
- ADB network debugging enabled and authorized, or a compatible Scrcpy server running on the TV.

## Project Goal

The goal of Android TV to Phone is to make Android TV accessible from virtually anywhere in your home.

Whether using your phone on the go or a dedicated tablet mounted in your kitchen, the app provides a convenient way to instantly view and interact with your Android TV.

The project focuses on one-time setup, automatic connections, direct network streaming, responsive controls, low-latency video playback, and a clean user experience.


