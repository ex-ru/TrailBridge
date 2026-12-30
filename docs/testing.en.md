# Testing TrailBridge

[Русский](testing.md) · **English** · [User guide](../README.en.md)

## Reproduce the tests

1. Install Android SDK 37, JDK 21 and the Connect IQ SDK with all the profiles in [devices.json](../tools/devices.json). Set `$env:TRAIL_TEST_DIR` to a separate directory containing [cyprus.map](https://download.mapsforge.org/maps/v5/europe/cyprus.map) and [monaco.map](https://download.mapsforge.org/maps/v5/europe/monaco.map). These maps are downloaded separately. Start the Connect IQ simulator and set `$env:CIQ_KEY` to the path to your DER signing key.
2. Run these commands in PowerShell from the project root.

```powershell
./tools/build.ps1 -SigningKey $env:CIQ_KEY
./android/gradlew.bat -p android :app:testDebugUnitTest --rerun-tasks :app:lintDebug -PtrailSimulator=false
python tools/fixtures.py $env:TRAIL_TEST_DIR
$sdk = (Get-Content "$env:APPDATA/Garmin/ConnectIQ/current-sdk.cfg" -Raw).Trim()
Set-Location watch
foreach ($device in (Get-Content ../tools/devices.json -Raw | ConvertFrom-Json).PSObject.Properties.Name) {
    & "$sdk/bin/monkeyc.bat" -f test.jungle -d $device -w -t -y $env:CIQ_KEY -o "../dist/$device-test.prg"
    if ($LASTEXITCODE) { throw "Build failed $device" }
    & "$sdk/bin/monkeydo.bat" "../dist/$device-test.prg" $device /t
    if ($LASTEXITCODE) { throw "Tests failed $device" }
}
Set-Location ..
```

3. To test the transport, build a separate Android app with `-PtrailSimulator=true` and run it in the Android emulator. Run `adb -s emulator-5554 forward tcp:7381 tcp:7381`, substituting your emulator ID. Launch the PRG in the Venu 3 simulator and choose **adb Connection → Start**. When finished, run `adb -s emulator-5554 forward --remove tcp:7381`. Build with `-PtrailSimulator=false` for a physical phone.

## Sign the Android APK

The phone build uses WIRELESS. A debug build is sufficient for local testing. For a release, build the APK from the project root and sign it with your permanent key. Set `$env:TB_KEYSTORE` to your keystore path and enter the password when prompted by apksigner. Keep keys and passwords private.

```powershell
./android/gradlew.bat -p android :app:assembleRelease -PtrailSimulator=false
if ($LASTEXITCODE) { throw "Build failed" }
$sign = "$env:ANDROID_HOME/build-tools/36.0.0/apksigner.bat"
New-Item -ItemType Directory -Force dist/release | Out-Null
& $sign sign --ks $env:TB_KEYSTORE --out dist/release/TrailBridge.apk android/app/build/outputs/apk/release/app-release-unsigned.apk
if ($LASTEXITCODE) { throw "Signing failed" }
& $sign verify --verbose --print-certs dist/release/TrailBridge.apk
```

The SHA-256 fingerprint of the official Android 0.9.0 signing certificate is `72b479991ad360fd699606e01138c3529dde12a887c03791f32c41efb70af638`. Each release includes file hashes in SHA256SUMS.txt. On Windows, run `Get-FileHash .\TrailBridge.apk -Algorithm SHA256` to check the APK.

## Results

### Version 0.13.0

This version was built and tested from source. It has not been released yet. Only the watch app changed. The map format and the phone protocol are the same.

- The app and tests build for all twelve watch profiles. All five Connect IQ tests passed in the simulator on each profile. New checks: a moved map returns to the user after 15 seconds without touches and only during a hike, a trembling finger does not move it, and no old frame is shown after a large position change.
- The tests also cover course-up rotation: a single heading jump does not turn the map, losing GPS does not reset it to north, dragging accounts for the rotation, and the chosen orientation is saved.
- The compass, course-up rotation and the **Ко мне** (To me) button were viewed in the Venu 3 and Forerunner 265S simulators, and the automatic return on the Forerunner 265S. The buttons do not overlap. The hike scenario ran from start to finish on Venu 3.
- All 40 JVM tests passed with none skipped. Android Lint reported 0 errors and 47 warnings.
- The watch app is 72 to 77 KB. This version has not been tested on a hike with real GPS.

### Version 0.12.0

This version was built and tested from source. It has not been released yet.

- All 40 JVM tests passed with none skipped. Six new ones cover how buildings are packed, how many fit and that they do not push out streets. Android Lint reported 0 errors and 47 warnings.
- The app and tests build for all twelve watch profiles. All five Connect IQ tests passed in the simulator on each profile. They also check that buildings are present when the scale bar reads up to 160 m and that the GPS label fits.
- A dense area holds 4,300 to 5,000 buildings at the medium and highest detail levels, and about 1,500 in Economy. This was measured on areas in Paphos and Nicosia using the real Cyprus map.
- Paphos and Nicosia were viewed in the Venu 3 simulator with the scale bar reading 40 to 320 m. In dense districts the watch at first aborted drawing because it exceeded the operation limit. After drawing was made lighter, the crash did not recur in nine places in Nicosia. A separate check went through 25 dense places with a rotating map and twice the work per step on Venu 3 and Forerunner 165.
- Frame time was measured in the Venu 3 simulator in central Nicosia with an empty cache, excluding the pauses between steps. A physical watch will give different values.

| Scale bar | Without buildings | With buildings |
|---|---|---|
| 40 m | 188 ms | 203–218 ms |
| 80 m | 203 ms | 391 ms |
| 160 m | 328–343 ms | 609–641 ms |

- In the Android emulator, we checked installing over 0.11.0, the Buildings layer turning on by itself, building a set with a city area and the note about buildings that did not fit.
- This version was later used to follow a GPX route on a physical watch. That walk led to the position tracking and map rotation changes in 0.13.0. Drawing speed on the watch and battery use were not measured.

### Version 0.11.0

This version was built and tested from source. It has not been released yet.

- All 34 JVM tests passed with none skipped. They cover retrying and resuming a transfer after a break, duplicate replies and the choice of automatic areas, among other things. Android Lint reported 0 errors and 47 warnings.
- The app and tests build for all twelve watch profiles. All five Connect IQ tests passed in the simulator on each profile.
- The menus and map were viewed in the Forerunner 265 and 265S simulators. Map hints now have a dark background and no longer run under the + button. Their appearance was checked on 360, 390, 416 and 454-pixel screens.
- The map was viewed in the Venu 3 simulator at scales from 41 km to 80 m. Computing a frame took up to 437 ms depending on the scale.
- In the Android emulator, we checked the tabs, area and track statuses, building a set, screen rotation and starting the background service.
- Not checked: a physical watch, Bluetooth, transfer and on-request loading between real devices, and the watch system closing the app.

### Version 0.10.0

This version was built and tested from source. It has not been released yet.

- All 22 JVM tests passed with none skipped. Cyprus used the real map. A synthetic map placed at the coordinates of Monaco stood in for monaco.map. Android Lint reported 0 errors and 42 warnings.
- The regular and test programs build for all ten watch profiles. All five Connect IQ tests passed in the simulator on each profile. Bluetooth transfer and speed on a physical watch were not checked for this version.
- Transfer size was measured on the same Cyprus map. A dense city area with a 5 km radius at the highest detail level takes 200 parts instead of 339, and the country overview takes 20 instead of 27. On the test map with two areas, detailed blocks take 27 parts instead of 41.
- On that test map, the average number of blocks that fall within a frame and are read from storage dropped from 7.2 to 2.7 for a window half-width of 160 m, and from 16.1 to 8.8 for 640 m. These figures are calculated from the map contents. They are not timings.
- Timings were taken in the Venu 3 simulator on the same map for versions 0.9.0 and 0.10.0, with five runs each and an empty cache. The table shows the median time to compute a full frame, excluding the timer pauses between steps. A physical watch will give different values.

| Scale | 0.9.0 | 0.10.0 |
|---|---|---|
| 40 | 1359–1422 ms | 110 ms |
| 80 | 1359–1375 ms | 110–204 ms |
| 160 | 1359–1469 ms | 218–219 ms |
| 800 | 172 ms | 78 ms |
| 3200 | 313–328 ms | 94 ms |

- In the Android emulator, we went through building a map, previewing it, choosing a place, adding an area, and the routes and maps screens.

### Version 0.9.0

GitHub Actions builds an unsigned Android release and runs Lint and unit tests without external maps. Tests that require TRAIL_TEST_DIR are skipped in CI. The full map and simulator tests run locally.

- All 15 JVM tests passed with both maps available. They cover atlas preparation, changed and unchanged map fragments, queue persistence, removal of GPX tracks and areas, and backup recovery. Android Lint reported 0 errors and 40 warnings. APK v2 signing was verified.
- Each of the ten watch profiles has five Connect IQ tests. Movement tests check frame updates, zoom stability and turns at the 40 m and 80 m scale bars in both orientation modes. Panning and then zooming into the test map required no additional disk reads in the cache test.

### Earlier checks in 0.7.0

- Android API 37 tests covered importing a .map file through the system picker, opening the overview, switching to detail, choosing a GPX track and saving an area. The synthetic tracks are for testing only.
- The first ADB map reuse test triggered a watchdog timeout. The fix spread processing across timer callbacks. After restart the app recovered 11 previously received fragments and reused 52 from the watch. Removing a GPX track left 61 map fragments on the watch and preserved the GPX on Android. [Adding the track again](sync-07.png) sent only two of 63 fragments. A subsequent sync with no changes sent zero. These counts exclude control messages.

## Physical watch checks

Disconnect USB, install the same TrailBridge version on the phone and watch, check the Garmin Connect connection and sync a small test area. Check local roads at the 80 m scale bar, restart both apps, sync again, interrupt Bluetooth, remove a single GPX and save a FIT activity. ADB tests cannot establish Bluetooth reliability, GPS accuracy or battery life on a hike.

A test activity from a physical Venu 3 reached Garmin Connect. Its accuracy has not been evaluated. The other models still need field tests. Walk a route with junctions at both zoom levels, make several turns and check for blank frames. Test zoom, pause and save, then compare distance and time with a reference track.

## Library migration

On a disposable copy of an Android API 37 emulator, install the migration APK signed with the original key over 0.7.0. Use a library with a map, a GPX track and a saved area. [Move the library](../README.en.md#updating-android-and-moving-your-library) into a clean release installation and immediately export it again. The two exports had identical SHA-256 hashes in the 0.8.0 test. JVM tests also cover truncated and corrupted files, name conflicts and rollback on commit failure.

## Models added in 0.9.0

Run the full Connect IQ suite separately for `vivoactive5`, `vivoactive6`, `fr165` and `fr165m`. On vívoactive check the on-screen + and − controls. On both Forerunner 165 models also check UP and DOWN. The automated test supplies screen coordinates and key codes. Physical presses and sunlight readability still need testing on a watch.

## Models added in 0.11.0

Run the full test suite for `fr265` and `fr265s`. Check UP and DOWN. The 265S has the smallest screen, 360 × 360, so look at long hints next to the + button, such as «До старта 14.7 км» (distance to the start). The app has not been tested on physical watches of these models.

## Watch profiles

| Round touchscreen | SDK ENTER/MENU/ESC | SDK ENTER/ESC | Five-button Forerunner |
| --- | --- | --- | --- |
| 360 × 360 | — | — | 265S |
| 390 × 390 | Venu 3S, vívoactive 5 | Venu 4 41 mm, vívoactive 6 | 165, 165 Music, 570 42 mm |
| 416 × 416 | — | — | 265 |
| 454 × 454 | Venu 3 | Venu 4 45 mm | 570 47 mm |

The menu uses a 454-pixel reference layout. The screen width determines element scaling and the inverse transformation for taps. The map, marker and scale bar use physical pixels. Cache tests measure reused pixels as a proportion of the screen area. ENTER and ESC are required. UP and DOWN control zoom where available.

1. Prioritize watches without detailed built-in maps. Check Garmin specifications and the Connect IQ profile. Current profiles provide at least 768 KiB of watchApp memory and 10 MiB of storage. For other screen sizes or button-only devices, review fonts, layout and controls.
2. Add the device ID and width to [devices.json](../tools/devices.json), the ID to the [manifest](../watch/manifest.xml) and a separate PRG link in both READMEs. Run `python tools/check_devices.py` and `./tools/build.ps1 -CheckProfiles`. The first also runs in CI. The second uses local SDK profiles.
3. Build and run the tests above. Check the first and last menu rows, zoom, rotation, Bluetooth, GPS and FIT on hardware. Keep the model marked experimental until those checks pass.
