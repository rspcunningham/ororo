# Ororo for Android TV

Watch [ororo.tv](https://ororo.tv) with your existing account on Android TV or Google TV. The app supports Android 6.0 (API 23) or later and works with a D-pad remote. The [Apple TV client](../OroroTV/) lives in the same repository.

## Build

Use JDK 17, Android SDK Platform 36 and Android SDK Build Tools 35.0.0. Open the `android/` directory in Android Studio, or set `ANDROID_HOME` to your SDK and run the commands below from `android/`. On Windows use `gradlew.bat`. Gradle downloads the pinned build dependencies on first use.

```sh
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. With a TV connected through ADB, you can also install it with `./gradlew installDebug`.

For a private Google Play test, use **Build → Generate Signed Bundle / APK → Android App Bundle** in Android Studio, choose the release variant, and use your own upload key. Keep that key outside this project. Set up Play App Signing, enable the Android TV form factor and use the [internal test track](https://support.google.com/googleplay/android-developer/answer/9845334) with the Google account on your TV. Use the tester opt-in link on that account. The debug APK is for direct installation. Confirm permission for the service, content, and branding before distribution.

## Install on a TV

Build the debug APK first. The preview installs as **Ororo TV** and keeps its sign-in and watch history separate from earlier previews. Menu names vary by TV model.

1. Install [Android SDK Platform Tools](https://developer.android.com/tools/releases/platform-tools) on your computer. Open a terminal in the `android/` directory with `adb` on your `PATH`.
2. On the TV, open **Settings → System → About** or **Settings → Device Preferences → About**. Select **Android TV OS build** or **Build** repeatedly until Developer options are enabled.
3. Connect the computer and TV to the same trusted network. On TVs that offer **Developer options → Wireless debugging**, enable it and select **Pair device with pairing code**. Use the pairing address shown there. Enter the code at the prompt. Use the separate connection address on the main wireless debugging screen for the second command if the TV does not connect automatically.

   ```sh
   adb pair TV_IP:PAIRING_PORT
   adb connect TV_IP:CONNECTION_PORT
   ```

   Older TVs may instead expose **Network debugging** or **Remote debugging**. If yours exposes an ADB address, enable it and run `adb connect` with the displayed address and port. Approve your computer on the TV. If your firmware only offers USB debugging, use a supported debug connection or copy the APK to USB storage and open it with a TV file manager that supports package installation, if permitted by the TV. Enable installation only for that file manager and revoke the permission afterwards.
4. Confirm that one device is listed as **device**, then install and launch.

   ```sh
   adb devices
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   adb shell am start -n ca.rspcunningham.ororo.preview2/ca.rspcunningham.ororo.MainActivity
   ```

5. Disable debugging after installation. Open **Ororo TV** from the TV's Apps screen and sign in. The first catalog load fetches both the show and movie lists.

The debug build uses `ca.rspcunningham.ororo.preview2`. To preserve local data when updating it, sign each build with the same development key. Installing the same package with a different key requires uninstalling the old build first, which clears its data. A signed release uses `ca.rspcunningham.ororo`. Choose the final package name and your own signing setup before relying on persistent data.

## Remote control

| Button | Action |
| --- | --- |
| Arrows and OK | Navigate, select a tab, or open a title |
| Down in the search box or keyboard Search | Focus the first match, then press OK to open |
| OK during playback | Pause or resume |
| Left / Right during playback | Seek by 10 seconds |
| Up / Down during playback | Select main / second subtitles for this video |
| Long press on Continue watching | View details or remove from history |
| Back | Close a picker, leave playback or details, return to navigation |

Settings holds the default subtitle choices. Playback choices also update those defaults. If a title lacks a selected track that line stays hidden. The second line appears above the main one. Episodes advance automatically. A title resumes after 15 seconds with 5 seconds of context. Reaching 92% or leaving less than a minute marks it watched.

## Implementation and limits

- Kotlin, Jetpack Compose, Media3 ExoPlayer with HLS, and Coil artwork. The service API is based on the [Apple client's API notes](../docs/API.md). This unofficial interface can change.
- Only the two configured HTTPS API hosts receive HTTP Basic authentication. The encrypted sign-in uses an Android Keystore AES-GCM key. Catalog responses use ETag revalidation. Playback links are requested afresh for each video. Subtitle downloads carry no account header.
- Watch history and My List stay on this TV, partitioned by account. Sign-out removes the stored sign-in and API catalog cache. It preserves the account's local lists. Clear watch history in Settings or clear app data in Android to remove all local data.
- The tests exercise fixtures, a local mock API and simulated Android TV UI. They require no service account. Verify the live service on your device before relying on the client.

## Device checks

- Sign in and relaunch. Confirm the home rows reappear. Test a search and select a season with the remote.
- Play one film and one episode. Use Up and Down to pick two available languages. Seek and verify both tracks stay aligned.
- Leave after a minute, relaunch, and check Continue watching. Skip near the end of an episode and verify that the next episode starts.
- Add and remove a title from My List. Check that leaving the app pauses audio, then sign out.

[Android TV setup](https://developer.android.com/training/tv/get-started/create) · [ADB connection guide](https://developer.android.com/tools/adb)
