# Assistant Launcher

An Arabic-first Android launcher foundation for the Assistant personal AI project.

## Current launcher features
- Android HOME / DEFAULT launcher intent and launcher app shortcut.
- Runtime app discovery through PackageManager and Android 11+ package visibility queries.
- Four-column app drawer with live search by application label or package name.
- Opens installed launchable applications.
- Animated original cyan HUD avatar drawn with Android Canvas; no external image assets.
- Arabic resources, locale-aware RTL layout, dark theme, adaptive icon.
- Button to request the Android HOME role on Android 10+.
- Unit tests for application filtering.

## Build requirements
- JDK 17
- Android SDK Platform 34
- Gradle 8.7
- Android Gradle Plugin 8.6.1
- Kotlin 2.0.21

Open in Android Studio or run:
```bash
gradle testDebugUnitTest
gradle assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
The GitHub Actions workflow builds it on pushes and pull requests targeting `main`, and uploads it as an artifact.

## Make Assistant the default launcher
Install the APK, open Assistant, tap **Set as default launcher**, and select Assistant in Android's Home app chooser. You can also change the Home app in Android Settings.

## Compatibility notes
- The app drawer lists activities that declare MAIN/LAUNCHER and filters duplicate packages.
- Some OEM launchers or managed profiles may hide apps from third-party launchers.
- The chat action is currently a clearly labelled integration placeholder; AI chat, overlay, voice and provider services belong to later project stages.
- This stage does not request overlay, microphone, accessibility, contacts, or network permissions.

## Version checks
Before upgrading build tooling, check the current stable Android Gradle Plugin and Kotlin versions in the official Android Developers and Kotlin release documentation, and choose a Gradle version compatible with the selected AGP.
