<!--
     SPDX-FileCopyrightText: The Wotagei Camera contributors
     SPDX-License-Identifier: Apache-2.0
-->

# Wotagei Camera

A video camera for wotagei (glowstick dance), built for dark venues. It is a modified version of
[LineageOS Aperture](https://github.com/LineageOS/android_packages_apps_Aperture), based on commit
`767ab91` of the `lineage-24.0` branch. It is not made or endorsed by the LineageOS Project.

## What it does

- **Wotagei mode**, on by default in Video mode: auto exposure off, 1/25 s shutter, 24 fps,
  fluorescent white balance, ISO 800. The WOTA button switches back to auto.
- **Live ISO slider**, 100 to 3200, also while recording. Above ISO 1600 it warns about noise.
- **Presets**: Outdoor Night (ISO 800), Very Dark (ISO 1600), Dim Studio (ISO 320).
- **Audio**: microphone, silent, or a backing track.
- **Backing track**: pick a file, then drag the handles on its waveform or type the
  times to choose where it starts and ends. The chosen part plays from the countdown on, and is
  merged into the finished video as AAC, replacing the microphone or mixed with it.
- **Grids**: off, thirds, duo, trio, group and 2 to 6 custom lanes. Preview only, never recorded.

The ISO slider is always on the viewfinder. The other controls are in the panel behind the button on
the left above the shutter, together with Aperture's own.

On cameras without manual exposure the app says so, and the slider changes the exposure
compensation instead.

## Good to know

- The recording stops by itself when the chosen part of the song is over. If the part is shorter
  than the countdown, it starts over when the recording starts.
- The volume buttons are the shutter, except during a take with a backing track. There they change
  how loud the music plays.
- The backing track starts at the chosen time when the countdown starts. With a timer, the video
  itself therefore starts later in the song.
- The merged video is saved to `DCIM/Camera` as `<name>-wotagei.mp4` and replaces the raw recording.
  If the merge fails, the raw recording is kept.
- Wotagei mode is always on when the app starts, switching to auto lasts until it is closed.

## Building

```
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew connectedDebugAndroidTest
```

## Changes made to Aperture

New code is in `app/src/main/java/org/lineageos/aperture/wotagei`, new resources have `wotagei` in
their name. These original files were modified, and carry a notice saying so:

| File | Change |
| --- | --- |
| `app/build.gradle.kts`, `gradle/libs.versions.toml` | Application ID `io.github.rjial.wotageicam`, Media3 Transformer, test dependencies |
| `app/src/main/AndroidManifest.xml` | App name |
| `ApertureApplication.kt`, `viewmodels/ApertureViewModel.kt` | Audio merger that outlives the screen |
| `CameraActivity.kt` | Wotagei controls, capture options split from camera binding, countdown cancelled when leaving the app, panel turns with the device and closes when recording |
| `models/Camera.kt` | Manual exposure capabilities |
| `models/Event.kt` | Track playback failure event |
| `models/GridMode.kt`, `ui/views/GridView.kt` | Lane grids, thinner and fainter lines |
| `repositories/PreferencesRepository.kt` | Wotagei settings, Video is the default mode |
| `viewmodels/CameraViewModel.kt` | Wotagei state, backing track around a recording |
| `res/layout/activity_camera.xml` | Wotagei controls, black panel |
| `res/xml/root_preferences.xml` | Shutter speed setting |

The code namespace is still `org.lineageos.aperture`, to keep merging from upstream simple.

Aperture drives CameraX through a `CameraController`, which builds the use cases itself, so
`Camera2Interop.Extender` cannot be used. The exposure is set with `Camera2CameraControl` instead,
which applies to the preview and the recording alike.

## License

Apache License 2.0, see [LICENSES/Apache-2.0.txt](LICENSES/Apache-2.0.txt). The copyright notices of
the LineageOS Project are kept in all original files.
