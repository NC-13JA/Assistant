# Assistant Launcher

Arabic-first Android launcher foundation for the Assistant personal AI project.

## Current features
- Android HOME / DEFAULT launcher intent and launcher shortcut.
- Runtime app discovery through PackageManager and Android 11+ package visibility queries.
- Four-column app drawer with live search by app label or package name.
- Opens installed launchable applications.
- Original animated cyan HUD avatar drawn with Canvas.
- Arabic resources, locale-aware RTL layout, dark theme and adaptive icon.
- Android HOME role request on Android 10+.
- Unit tests for application filtering.

## Build
Requirements: JDK 17, Android SDK Platform 34, Gradle 8.7, Android Gradle Plugin 8.6.1, Kotlin 2.0.21.

```bash
gradle testDebugUnitTest
gradle assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions uploads the APK artifact after a successful build.

For persistent GitHub Actions signing, configure these repository secrets using the existing keystore and credentials: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. The workflow validates the keystore, alias, and private-key password before building, then verifies that the APK signature matches that alias. Main-branch builds fail on invalid signing configuration; non-main builds can use Gradle's default debug key.

## Default launcher
Install the APK, tap **Set as default launcher**, and choose Assistant. The Home app can also be changed from Android Settings.

## Current stage boundary
The chat button is intentionally labelled as a next-stage integration placeholder. AI chat, overlay, wake-word, voice, providers and automation services are not part of this launcher-only stage. This build does not request microphone, overlay, accessibility, contacts or network permissions.

Some OEM launchers or managed profiles may hide applications from third-party launchers.

Before updating build tools, check the official Android Gradle Plugin and Kotlin release documentation and select a compatible Gradle version.
