<!--
     SPDX-FileCopyrightText: The Wotagei Camera contributors
     SPDX-License-Identifier: Apache-2.0
-->

# Wotagei Camera

A video camera for wotagei (glowstick dance), built for dark venues. It is a modified version of
[LineageOS Aperture](https://github.com/LineageOS/android_packages_apps_Aperture), based on commit
`767ab91` of the `lineage-24.0` branch. It is not made or endorsed by the LineageOS Project.

## What it does

- **Video only**: no photo mode, no code scanner.
- **Wotagei mode**, on by default: auto exposure off, 1/25 s shutter, 24 fps,
  fluorescent white balance, ISO 800. The WOTA button switches back to auto.
- **Brightness**: ISO 100 to 3200, also while recording. Above ISO 1600 it warns about noise.
- **Color temperature**: 2500 K (cold) to 10000 K (warm).
- **Manual focus**: from the closest distance to infinity. Tapping the viewfinder goes back to
  autofocus.
- **Player lines**: 1 to 10 lines that show where everyone stands, with adjustable spacing. Preview
  only, never recorded.
- **Grid**: 4x4 with diagonals and a level line. The other grids are in the panel. Preview only.
- **Presets**: Outdoor Night (ISO 800), Very Dark (ISO 1600), Dim Studio (ISO 320).
- **Glow**: keeps the color of glowsticks, which otherwise burn out to white. The sensor records at up
  to a quarter of the chosen ISO, and a brightness curve makes up for it in the dark parts. It's in
  the panel, off by default, and only there on cameras with manual exposure and brightness curves.
- **Optical stabilization**: can be turned off in the panel, for a tripod. Only there on lenses that
  have it. Aperture's own video stabilization is a separate setting.
- **Exposure lock**: while the exposure is automatic, the lock icon above the shutter keeps the
  brightness and color as they are. Tapping the viewfinder unlocks it. Wotagei mode doesn't need it on
  cameras with manual exposure, because nothing changes on its own there.
- **Audio**: microphone, silent, the phone's sound, or a backing track. Tap the last icon above
  the shutter to choose between them, and to pick or trim the song.
- **Backing track**: pick a file, then drag the handles on its waveform or type the
  times to choose where it starts and ends. The chosen part plays once the recording starts, and is
  merged into the finished video as AAC, replacing the microphone or mixed with it.
- **Phone sound**: adds what another app plays to the video, without the noise of the room. Android 10
  or newer. Android asks for permission every time it's turned on, and other apps can refuse to be
  recorded. The other app has to keep playing, for example in split screen. Pause the song where it
  should begin, it starts to play when the recording does.

The brightness, color, focus and player icons above the shutter open one slider at a time,
tapping the icon again closes it.
The other controls are in the panel behind the button in the top left corner, together with
Aperture's own.

On cameras without manual exposure the app says so, and the slider changes the exposure
compensation instead. Without manual color control the closest white balance preset is used, and
without a movable lens the focus icon is disabled.

## Good to know

- The recording stops by itself when the chosen part of the song is over.
- The volume buttons are the shutter, except during a take with music. There they change
  how loud the music plays.
- With a timer, the music waits for the countdown. It starts with the first frame of the video, so the
  video begins with a fraction of a second of silence. An app that's already playing gets paused
  when the countdown starts. Not every app lets others do that.
- The merged video is saved to `DCIM/Camera` as `<name>-wotagei.mp4` and replaces the raw recording.
  If the merge fails, the raw recording is kept.
- Wotagei mode is always on when the app starts, switching to auto lasts until it is closed.
- Other apps can ask for a video, but not for a photo. The app can still be the default camera, it then
  opens ready to record.

## Installing

Download the APK from the [latest release](https://github.com/rjial/wotacam/releases/latest) and open it
on a phone with Android 8.0 or newer. Versions follow [Semantic Versioning](https://semver.org).

## Building

```
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew connectedDebugAndroidTest
```

## Changes made to Aperture

New code is in `app/src/main/java/io/github/rjial/wotacam/wotagei`, new resources have `wotagei` in
their name.

Photo mode, the code scanner and Google Lens were removed, together with their settings, shortcuts,
strings, icons and libraries, the `lens_launcher` module and the framework overlay that made the app
the system's code scanner. Every original file modified for that carries a notice saying so.

These original files were modified for more than that:

| File | Change |
| --- | --- |
| `app/build.gradle.kts`, `gradle/libs.versions.toml` | Application ID `io.github.rjial.wotacam`, Media3 Transformer, test dependencies, no Coil |
| `app/src/main/AndroidManifest.xml` | App name, phone sound service |
| `ApertureApplication.kt`, `viewmodels/ApertureViewModel.kt` | Audio merger and phone sound that outlive the screen |
| `CameraActivity.kt` | Wotagei controls, capture options split from camera binding, countdown cancelled when leaving the app, volume buttons during a take, panel turns with the device and closes when recording |
| `models/Camera.kt` | Manual exposure, white balance and focus capabilities |
| `models/Event.kt` | Track playback and phone sound failure events |
| `models/GridMode.kt` | Diagonal grid |
| `ext/View.kt` | The panel slides in from the top |
| `ui/views/GridView.kt` | Player lines, diagonal grid, thinner lines |
| `ui/views/LevelerView.kt` | A single line that tilts with the device |
| `repositories/PreferencesRepository.kt` | Wotagei settings |
| `viewmodels/CameraViewModel.kt` | Wotagei state, backing track around a recording |
| `res/layout/activity_camera.xml` | Controls on top of a full screen viewfinder |
| `res/drawable/ic_shutter_base.xml`, `avd_video_start.xml`, `avd_video_end.xml` | Red disc in a white ring |
| `res/xml/root_preferences.xml` | Shutter speed setting |

The code was moved from `org.lineageos.aperture` to `io.github.rjial.wotacam`, so every source file
carries a notice too. When merging from upstream, let git follow the renamed files. The names of the
`org.lineageos.aperture.auto_generated_rro_*` packages stay, LineageOS devices use them to describe
their cameras to Aperture.

Aperture drives CameraX through a `CameraController`, which builds the use cases itself, so
`Camera2Interop.Extender` cannot be used. The exposure, white balance and focus are set with `Camera2CameraControl` instead,
which applies to the preview and the recording alike.

## License

Apache License 2.0, see [LICENSES/Apache-2.0.txt](LICENSES/Apache-2.0.txt). The copyright notices of
the LineageOS Project are kept in all original files.
