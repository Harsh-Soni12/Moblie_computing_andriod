Indian Railway Simulator 2D - SDK 36 update

Changes:
- compileSdk 36 and targetSdk 36; minSdk remains 24.
- Application namespace: com.indianrailway.simulator2d.
- Installation package: com.indianrailway.simulator2d.sdk36.
- This installs separately from the original app to avoid a signing/package conflict.
- The separate app has its own saved progress.
- SDK path corrected for this build machine.

Rebuild:
1. Install Android Studio and Android SDK Platform 36, plus Build Tools 36.0.0.
2. Open this project in Android Studio. Let it create local.properties for your SDK path.
3. Use the JDK 17 with Gradle 8.11.1 and Android Gradle Plugin 8.10.1.
4. Run gradlew.bat :app:assembleRelease (Windows), or ./gradlew :app:assembleRelease (macOS/Linux).
5. APK output: app/build/outputs/apk/release/app-release.apk.

The original signing configuration and keystores are retained. Keep the source archive private.



=== Build 
1. Open this project folder in Android Studio.
2. Allow Gradle to sync dependencies automatically.
3. Connect an Android device (USB debugging enabled) or launch an emulator.
4. Click Run, or build a debug APK via terminal: gradlew assembleDebug
