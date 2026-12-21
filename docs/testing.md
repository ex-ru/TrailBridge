# Проверка TrailBridge 0.7.1

## Воспроизведение

1. Установите Android SDK 37, JDK и Connect IQ SDK с профилями venu3 и venu445mm. Укажите в `$env:TRAIL_TEST_DIR` отдельный каталог с тестовыми файлами [cyprus.map](https://download.mapsforge.org/maps/v5/europe/cyprus.map) и [monaco.map](https://download.mapsforge.org/maps/v5/europe/monaco.map). Запустите симулятор и укажите в `$env:CIQ_KEY` путь к своему ключу DER. Карты не входят в репозиторий.
2. Запустите из корня проекта в PowerShell.

```powershell
./tools/build.ps1 -SigningKey $env:CIQ_KEY
./android/gradlew.bat -p android :app:testDebugUnitTest --rerun-tasks :app:lintDebug -PtrailSimulator=false
python tools/fixtures.py $env:TRAIL_TEST_DIR
$sdk = (Get-Content "$env:APPDATA/Garmin/ConnectIQ/current-sdk.cfg" -Raw).Trim()
Set-Location watch
foreach ($device in 'venu3', 'venu445mm') {
    & "$sdk/bin/monkeyc.bat" -f test.jungle -d $device -w -t -y $env:CIQ_KEY -o "../dist/$device-test.prg"
    if ($LASTEXITCODE) { throw "Ошибка сборки $device" }
    & "$sdk/bin/monkeydo.bat" "../dist/$device-test.prg" $device /t
    if ($LASTEXITCODE) { throw "Ошибка тестов $device" }
}
Set-Location ..
```

3. Для транспортной проверки используйте отдельную сборку Android с `-PtrailSimulator=true` на эмуляторе. Запустите приложение, настройте `adb -s emulator-5554 forward tcp:7381 tcp:7381`, подставив свой идентификатор устройства. Запустите PRG в симуляторе Venu 3 и выберите adb Connection → Start. После теста уберите перенаправление командой `adb -s emulator-5554 forward --remove tcp:7381`. Для физического телефона нужна сборка с `-PtrailSimulator=false`.

## Подпись Android

Сборка для телефона использует WIRELESS. Для локальной проверки подходит debug. Для релиза из корня проекта соберите APK и подпишите своим постоянным ключом. Укажите путь к хранилищу в `$env:TB_KEYSTORE`, пароль вводите по запросу apksigner. Не публикуйте ключи и пароли.

```powershell
./android/gradlew.bat -p android :app:assembleRelease -PtrailSimulator=false
if ($LASTEXITCODE) { throw "Ошибка сборки" }
$sign = "$env:ANDROID_HOME/build-tools/36.0.0/apksigner.bat"
New-Item -ItemType Directory -Force dist/release | Out-Null
& $sign sign --ks $env:TB_KEYSTORE --out dist/release/TrailBridge.apk android/app/build/outputs/apk/release/app-release-unsigned.apk
if ($LASTEXITCODE) { throw "Ошибка подписи" }
& $sign verify --verbose --print-certs dist/release/TrailBridge.apk
```

Отпечаток SHA-256 сертификата Android выпуска 0.7.1 — `72b479991ad360fd699606e01138c3529dde12a887c03791f32c41efb70af638`. Контрольные суммы отдельных файлов приведены в SHA256SUMS.txt каждого выпуска. На Windows используйте `Get-FileHash .\TrailBridge.apk -Algorithm SHA256`.

## Результаты

GitHub Actions собирает неподписанный Android Release, запускает Lint и тесты без внешних карт. Тесты, требующие TRAIL_TEST_DIR, пропускаются в CI. Полный прогон с картами и симуляторами выполняется локально.

- 12 тестов JVM без пропусков. Проверены подготовка атласа, неизменившиеся и новые фрагменты, сохранение очереди, исключение GPX и участка. Android Lint сообщил 0 ошибок и 38 предупреждений. Проверена подпись APK v2.
- Для Venu 3 и Venu 4 45 мм предусмотрено по пять тестов. При движении с линейкой 40 и 80 м проверяются обновление кадра, сохранение масштаба и повороты в обоих режимах ориентации. При сдвиге и последующем приближении тестовой карты дополнительные чтения с диска не потребовались.

### Предыдущие проверки 0.7.0

- В Android API 37 проверены импорт .map через системный диалог, обзор, переход к деталям, выбор GPX и сохранение участка. Тестовые данные синтетические и не предназначены для похода.
- При передаче через ADB первая попытка повторного использования карты вызвала Watchdog Tripped. В исправленной сборке обработка распределена по таймеру. После перезапуска восстановлено 11 ранее принятых частей, ещё 52 взяты с часов. Удаление GPX оставило 61 часть карты и сохранило GPX в Android. При [повторном добавлении GPX](sync-07.png) переданы только две новые части из 63. Повторная сверка без изменений дала ноль переданных частей. Служебные команды в эти счётчики не входят.

## Проверка на физическом устройстве

Отключите USB, запустите обе части 0.7.1, убедитесь в подключении Garmin Connect и синхронизируйте пробный участок. Проверьте появление местных дорог при линейке 80 м, перезапуск, повторную синхронизацию, прерывание Bluetooth, удаление отдельного GPX и сохранение FIT. Прогон через ADB не подтверждает качество Bluetooth, GPS и автономность в походе.


На Venu 3 ранее подтверждена передача тестовой активности в Garmin Connect. Точность записи не оценивалась. Для Venu 4 45 мм проверка на реальных часах ещё нужна. На каждой модели пройдите маршрут с развилками в двух масштабах и с поворотами. Проверьте отсутствие пустых кадров, работу «+», «−», паузы и сохранения, затем сравните дистанцию и время с контрольным треком.

## Добавление модели

Сверьте форму, разрешение, сенсорный ввод, кнопки, память и версию API в профиле SDK. Обе текущие модели имеют круглый экран 454 × 454. Для другого разрешения пересмотрите расположение кнопок, области касаний и размеры тестового буфера в AtlasTest.mc. Добавьте идентификатор в manifest.xml и отдельную цель сборки. Проверьте тесты, установку, синхронизацию, GPS и FIT. До проверки на устройстве указывайте экспериментальный статус.
