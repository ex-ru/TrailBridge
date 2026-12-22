# TrailBridge

[Русский](README.md) · **English** · [Download 0.9.0](https://github.com/ex-ru/TrailBridge/releases/tag/v0.9.0)

Use offline maps, follow GPX tracks and record hikes on Garmin watches. Store country maps and routes on Android, then send selected areas with detailed trails to your watch. Once synced, you can leave your phone behind and navigate offline. Both apps currently use Russian.

| 1. Select an area | 2. Check the watch contents | 3. Start a hike |
| :---: | :---: | :---: |
| <img src="docs/screenshots/android-area.png" width="240" alt="Android showing a 1 km radius around the Troodos track"> | <img src="docs/screenshots/android-preview.png" width="240" alt="Android showing one area and one GPX track after sync"> | <img src="docs/screenshots/watch-start.png" width="240" alt="Venu 3 activity type and GPX direction controls"><br><img src="docs/screenshots/watch-map.png" width="240" alt="Venu 3 showing a trail junction and simulated position at the 80 m scale"> |

The Android emulator and Venu 3 simulator show the [sample Troodos route](samples/troodos.gpx). The circle shows the radius and the square marks the area saved for the watch. The red line is the GPX track. The blue dot on the watch is a simulated GPS position. Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).

## Download 0.9.0

| Device | File | Status |
| --- | --- | --- |
| Android 8.0 or later | [TrailBridge.apk](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge.apk) | Release-signed APK, sync via Garmin Connect |
| Garmin Venu 3 | [TrailBridge.prg](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge.prg) | Primary model · 454 × 454 |
| Garmin Venu 3S | [TrailBridge-venu3s.prg](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge-venu3s.prg) | Experimental · 390 × 390 |
| Garmin Venu 4, 41 mm | [TrailBridge-venu441mm.prg](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge-venu441mm.prg) | Experimental · 390 × 390 |
| Garmin Venu 4, 45 mm | [TrailBridge-venu445mm.prg](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge-venu445mm.prg) | Experimental · 454 × 454 |
| Garmin Forerunner 570, 42 mm | [TrailBridge-fr57042mm.prg](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge-fr57042mm.prg) | Experimental · 390 × 390 |
| Garmin Forerunner 570, 47 mm | [TrailBridge-fr57047mm.prg](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge-fr57047mm.prg) | Experimental · 454 × 454 |
| Garmin vívoactive 5 | [TrailBridge-vivoactive5.prg](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge-vivoactive5.prg) | Experimental · 390 × 390 |
| Garmin vívoactive 6 | [TrailBridge-vivoactive6.prg](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge-vivoactive6.prg) | Experimental · 390 × 390 |
| Garmin Forerunner 165 | [TrailBridge-fr165.prg](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge-fr165.prg) | Experimental · 390 × 390 |
| Garmin Forerunner 165 Music | [TrailBridge-fr165m.prg](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/TrailBridge-fr165m.prg) | Experimental · 390 × 390 |

[All releases](https://github.com/ex-ru/TrailBridge/releases) · [SHA-256](https://github.com/ex-ru/TrailBridge/releases/download/v0.9.0/SHA256SUMS.txt) · [Sample GPX](samples/troodos.gpx)

Version 0.9.0 adds four models without built-in detailed maps. The [vívoactive 5](https://www8.garmin.com/manuals/webhelp/GUID-5D183A14-BB43-4A9B-B441-5F824214CE40/EN-GB/GUID-943E484D-02A4-41C9-B56B-94B18C4BD5DA.html) points you toward a destination. The [vívoactive 6](https://www.outdoorgearlab.com/reviews/camping-and-hiking/gps-watch/garmin-vivoactive-6) and [Forerunner 165](https://www.androidauthority.com/garmin-forerunner-165-review-3424540/) can display a route line. TrailBridge adds roads and trails from the downloaded map.

Choose the file for your exact watch. Use `fr165` for the standard Forerunner 165 and `fr165m` for the [Forerunner 165 Music](https://mensfitness.co.uk/review/garmin-forerunner-165-music-review/).

Try the app on a short, familiar walk first. The sample track is synthetic. Carry a backup map on hikes.

## Updating Android and moving your library

**From public versions 0.7.1 and 0.8.0**, install the new APK over the existing app. The signing key is unchanged. Before moving to another phone, update the old phone to 0.9.0.

**From test version 0.7.0**, ask the person who built your APK for an intermediate 0.8.0 build signed with the same debug key. This build is not included in the public release. If Android rejects the update because the signatures differ, keep the old installation until you have a verified backup.

1. If changing signatures, install the intermediate build over the test version. In 0.8.0 or later, open **Карты → Перенос библиотеки → Сохранить** (Maps → Transfer library → Save).
2. Choose Downloads or external storage. The `.tbbackup` file includes maps, GPX tracks, names, areas and their associations. Coordinates are unencrypted. Keep the file private.
3. Wait for **Копия сохранена и проверена** (Backup saved and verified). Check the file and area counts and keep a second copy elsewhere. If verification fails, keep the app installed. Only uninstall the test app when changing signatures, after verifying the backup. Then install the public APK.
4. On the new phone or a fresh installation, open **Карты → Перенос библиотеки → Восстановить** (Maps → Transfer library → Restore) and select the file. A filename conflict stops the restore without overwriting existing files. Check **Карты** (Maps) and **Маршруты** (Routes).
5. Settings and sync history stay on the old phone. Restoring the library leaves the watch untouched. Select every area and track you want to keep on the watch before the first sync.

## Installation

1. Install Garmin Connect and pair your watch. Install the APK linked above. If Android asks for permission to install from this source, enable it for the installation and disable it afterwards.
2. Download **one PRG** for your model. Rename it to `TrailBridge.prg` if the filename includes a model ID. Connect the watch by USB in file transfer mode. Copy the file to **This PC → your watch → Internal Storage → GARMIN → APPS**. When updating, replace the previous file of the same name. Leave DATA and SETTINGS in place.
3. Disconnect USB, launch TrailBridge and check **Настройки → Справка** (Settings → Help) for the version. Open the app on both devices. Installing the prebuilt files requires no SDK. See [Garmin’s sideloading guide](https://developer.garmin.com/connect-iq/connect-iq-basics/your-first-app/).
4. Check **Участки** (Areas) and **Маршруты GPX** (GPX routes) on the watch. These entries depend on the synced content. If your data opens after updating from 0.7.0, you can skip retransmission. The Cyprus demo map alone does not confirm a successful sync.

Zoom with **+** and **−** or the UP and DOWN buttons on Forerunner 165, 165 Music and 570. Tap the top of the map for the menu or the bottom to toggle GPS. Drag to pan.

## Maps and routes

This section describes version 0.10.0 built from source. In release 0.9.0 the same actions are on different screens.

The phone app has three tabs: **На часы** (To watch), **Маршруты** (Routes) and **Карты** (Maps). The first tab walks you through the preparation.

1. **Страна (Country)**. Tap the name to switch maps. The country overview is always included. Download another country or open a Mapsforge `.map` file on the **Карты** tab. Browsing and planning walks work offline.
2. **Места и маршруты (Places and routes)**. Tick the areas and GPX tracks you want on the watch. Tracks with at least one point inside the map bounds are listed. **＋ Участок** (Area) opens the map: zoom in, set the square with the slider and tap **Добавить этот участок** (Add this area). The app suggests the name of the largest place inside the square, or the nearest one. Areas use data from the country file, so no further download is needed.
3. **Подробность (Detail)**. **Экономная** (Economy) transfers faster, **Подробная** (Detailed) keeps more small trails and bends. The middle setting suits most trips. **Слои карты** (Map layers) turns off road and object types you do not need.

The **⋮** menu next to an area or a track shows it on the map, renames it, or removes it from the watch or the phone. The detailed layer appears when the scale bar reads less than 100 m. On the watch it requires a synced area.

To plan a walk yourself, open the map with **＋ Участок**, tap **Пеший путь** (Walking route) and pick the start and finish. The phone saves the route. Check trail access and watch coverage before setting out.

## Sync

Tap **Собрать карту** (Build map), check the preview and tap **Отправить на часы** (Send to watch). The ticks define the final contents: anything unticked is removed from the watch, and the app lists it before sending. The phone compares the data with the watch and sends only changed parts. Changing layers, area size or detail causes parts to be sent again.

Version 0.10.0 uses a more compact format. **Update both the phone and the watch app.** A watch running 0.9.0 rejects maps from a 0.10.0 phone. A map already stored on the watch still opens after the update. The first sync from 0.10.0 sends the areas and overview again.

Keep both apps open until **Успешная синхронизация** (Sync successful) appears. If interrupted, reopen TrailBridge on the same watch and tap **Продолжить передачу** (Continue transfer) on the phone. The previous set stays active until the new one passes verification.

The **На часах** (On watch) list on the **Карты** tab shows the last confirmed sync and lets you remove items even after deleting them from the phone. Removing a country from the watch removes its entire set, including GPX tracks. Deleting a map from the phone removes its areas and cache but keeps the tracks.

## Hiking

On the watch, open **Маршруты GPX**, browse with **Предыдущий** (Previous) and **Следующий** (Next), then tap **Выбрать** (Select). Check the activity type, tap **Старт** (Start) and wait for GPS. Use the hike menu to pause, resume or finish. Save the FIT activity and sync with Garmin Connect. **Без записи** (Without recording) skips activity recording. Recording and GPS accuracy depend on the device and reception.

## Limits

The watch holds one active set with a country overview, up to 12 areas and 12 GPX tracks, with a combined limit of 384 parts. The app warns when dense maps require reduced detail. For important junctions, choose a smaller area or a corridor along the track. Road and trail coverage varies by country and source data.

## Privacy and feedback

Map downloads contact the Mapsforge server. The library stays on the phone. Selected data travels to the watch through Garmin Connect. Saved activities can sync to your Garmin account. Remove personal coordinates, device names and identifiers before [reporting an issue](https://github.com/ex-ru/TrailBridge/issues). Include the model, version, map scale and steps to reproduce the problem.

## Building and credits

From the project root in PowerShell, run `./tools/build.ps1 -SigningKey <path-to-key.der>`. Install the Connect IQ SDK with the [listed profiles](tools/devices.json), Android SDK 37 and JDK 21. Run `python tools/package.py` to create the archives. The test APK uses the build machine’s debug key. Keys and SDKs are excluded from the repository. See the [testing guide](docs/testing.en.md) for release signing.

TrailBridge code uses the [MIT license](LICENSE). OpenStreetMap data, libraries and SDKs have separate terms.

[Testing](docs/testing.en.md) · [Sources and licenses (Russian)](android/app/src/main/assets/credits.txt) · [OpenStreetMap](https://www.openstreetmap.org/copyright) · [Mapsforge](https://download.mapsforge.org/)

TrailBridge is an independent project. [Garmin Offline Maps](https://github.com/Chemaclass/garmin-offline-maps) (MIT) and [WormNav](https://github.com/andan67/wormnav) (GPL v3) were studied for comparison. Their licenses remain separate from the TrailBridge license. TrailBridge is not affiliated with or endorsed by Garmin.
