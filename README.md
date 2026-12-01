# Pixel Watch → Pixel phone UWB finder

**UWB Find** shows how far your Pixel phone is from your Pixel Watch, using Ultra-Wideband (UWB) ranging.
Tap **Find phone** on the watch (or its tile, or double pinch). The phone wakes up in the background,
even when locked, and the two start measuring the distance between them. On the watch, a Material 3 Expressive
shape grows to fill the screen as you get closer, with haptic ticks that speed up as you go.

<p align="center">
  <img src="docs/screenshots/watch-idle.png" width="180" alt="Watch, ready: Find phone">
  <img src="docs/screenshots/watch-moving-away.png" width="180" alt="Watch, 8 m: moving away">
  <img src="docs/screenshots/watch-nearby.png" width="180" alt="Watch, 3.5 m: phone nearby">
  <img src="docs/screenshots/watch-getting-closer.png" width="180" alt="Watch, 1.2 m: getting closer">
  <img src="docs/screenshots/watch-right-here.png" width="180" alt="Watch, 0.2 m: right here">
</p>
<p align="center"><sub>Watch: ready → moving away (8 m) → nearby (3.5 m) → getting closer (1.2 m) → right here (0.2 m)</sub></p>

<p align="center">
  <img src="docs/screenshots/phone-finder.png" width="240" alt="Phone finder screen during a search">
  &nbsp;&nbsp;
  <img src="docs/screenshots/phone-setup.png" width="240" alt="Phone setup screen with permissions">
</p>
<p align="center"><sub>Phone: the finder opens by itself when the search starts · one-time setup</sub></p>

<p align="center">
  <img src="docs/screenshots/watch-ringing.png" width="180" alt="Watch: bell button lit while the phone rings">
  &nbsp;&nbsp;
  <img src="docs/screenshots/phone-ring-card.png" width="360" alt="Phone: Ring settings with volume slider and Vibrate switch">
</p>
<p align="center"><sub>Ring: the bell on the watch rings the phone · the volume and vibration are set on the phone</sub></p>

Colors follow the watch's theme. These screenshots use a sand-colored watch face.

- **Watch:** an animated proximity shape (clover → cookie → full circle "Right here"), green when you're getting closer
  and coral when you're moving away. Haptic ticks while you close in, and a thud when you arrive.
- **Phone:** starts from the watch with no taps, including when locked. If the screen is locked, it runs as a quiet
  background service. If the phone is in use, it opens an animated "looking" screen with a **Found it** button.
- **Ring the phone:** tap the bell next to Stop on the watch and the phone rings and vibrates, even on
  silent. Set the volume and turn vibration on or off on the phone. Ringing stops when you tap the bell
  again, press Found it or Stop, or after a minute.
- **Tile:** a static "Find phone" tile that does nothing until you tap it.
- **Double pinch** (Wear OS 7 one-handed gesture) starts and stops a search.
- **Colors follow your watch theme.** The watch sends its theme color to the phone, so both screens match.
- Distance only. A direction arrow was tried and shelved; see [`attic/direction-arrow`](attic/direction-arrow).

## Requirements

| Device | What you need |
|---|---|
| Phone | A Pixel with UWB: 6 Pro, 7 Pro, 8 Pro, 9 Pro / Pro XL / Pro Fold, 10 Pro / Pro XL / Pro Fold, 11 Pro / Pro Fold |
| Watch | A Pixel Watch with UWB: Pixel Watch 3, 4 or 5 |
| OS | Android 16+ on the phone and Wear OS 6+ (Android 16 base) on the watch (`android.ranging` API) |
| Pairing | The watch must be paired with that phone |

Tested on **Pixel Watch 4 + Pixel 8 Pro**. Other combinations should work, but nobody has tried them yet.
Double pinch needs Wear OS 7. Base Pixel phones, "a" models and Pixel Watch 1/2 have no UWB.

## Install from a release

Each [release](../../releases) has a ready-made `uwb-find-<version>.apk`. Install that same file on
both devices, so the phone and the watch copies are signed with the same key:

```powershell
adb -s <phone> install -r uwb-find-<version>.apk
adb -s <watch> install -r uwb-find-<version>.apk
```

Then follow step 4 below. If you installed a build from somewhere else before, uninstall it first
on both devices, because Android won't update an app signed with a different key.

## Build and install

One APK runs on both devices. The watch and phone copies must be signed with the **same key**,
so install both from the same computer.

1. Install [Android Studio](https://developer.android.com/studio) (it includes the JDK and SDK).
2. Turn on **Wireless debugging** on the phone and the watch, and pair both with `adb pair`.
3. Build and install on every connected device:

   ```powershell
   .\gradlew assembleDebug
   adb -s <phone> install -r app\build\outputs\apk\debug\app-debug.apk
   adb -s <watch> install -r app\build\outputs\apk\debug\app-debug.apk
   ```

   Or run `.\tools\sync.ps1 -NoPush`, which builds the APK and installs it on every connected device.

4. Open **UWB Find** on the phone once and allow **Nearby devices**, **Notifications** and **Display over other apps**.
   The last one lets the finder open by itself when the phone is in use.
5. On the watch, open **UWB Find** and tap **Find phone**. You can also add the tile.

## How it works

```
watch: Find  ──/uwb/start (session ID + key + theme color)──►  phone: WearableListenerService
                       Wearable Data Layer                       └─ foreground service (connectedDevice)
                                                                    └─ UWB initiator (android.ranging)
watch: UWB responder ◄──────────── UWB ranging (channel 9) ──────────────┘
watch: distance → ProximityView + haptics          /uwb/stop ends it on either side
```

- A raw UWB session: unicast DS-TWR, channel 9, preamble 10, static STS. Each search uses a fresh random session ID and key.
- The phone is the controller/initiator and the watch is the controlee/responder.
- No Compose and no UI libraries: every screen is a custom-drawn `View` with spring physics.

| File | What it does |
|---|---|
| `MainActivity` | Watch finder screen. On the phone, the setup and permissions screen |
| `ProximityView` | Watch proximity shape, status text, idle button |
| `FindingActivity`, `LookingView` | Phone finder screen |
| `PhoneMessageService`, `FindingService`, `FindingSession` | Phone side: starting from the watch, the background service, the session |
| `RangingRunner`, `UwbParams` | UWB session setup |
| `FindTileService` | Watch tile |
| `RingButton`, `Ringer` | Watch bell button. Phone ringing on the alarm channel, at the chosen volume and with vibration |
| `ExpressiveSlider`, `ExpressiveSwitch`, `CheckBadge` | Hand-drawn M3 Expressive slider, switch and permission check badge |
| `PinchGesture` | Double pinch, through the watch's `wear-sdk` system library |
| `Palette` | Tonal color roles generated from the watch theme color (CIE Lab/LCh) |
| `Motion`, `Spring`, `ColorFade` | Shared spring tokens, spring physics and smooth color fades |
| `Ui`, `Haptics`, `Trend` | Type and buttons, vibration, closer/further detection |

## Range

Untested beyond about 1 m. With a clear line of sight, phone UWB usually reaches about 10–30 m indoors.
Walls, pockets and bodies cut that down. The watch-to-phone start message also needs the normal
Bluetooth or Wi-Fi link between the two. The watch shape reaches its smallest size at 10 m.

## License

[MIT](LICENSE)
