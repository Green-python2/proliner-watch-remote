# Watch Remote for Proliner

A Wear OS app that turns a watch into the four-button Bluetooth remote for a Proliner measuring device.

> **Unofficial.** This project is not affiliated with, endorsed by or supported by Prodim. Proliner is a trademark of Prodim. The app contains no Prodim code, images or logos.

[Кратко на русском](#кратко-на-русском)

| Connected | Power saving | No link | Connection |
|---|---|---|---|
| ![Connected](docs/screenshots/main-connected.png) | ![Power saving](docs/screenshots/main-eco.png) | ![No link](docs/screenshots/main-offline.png) | ![Connection](docs/screenshots/connection.png) |

The images are rendered by the project's own tests. Button labels come from the device.

## Tested with

One Proliner and one Galaxy Watch Ultra 2. Version 1.2 works with both. Other devices and watches may or may not work. Wear OS 3 (Android 11) or newer is required.

## Buttons

The screen is split into four quarters. The labels below are the ones our Proliner sent; yours may differ by mode.

| Quarter | Short press | Hold for 0.5 s |
|---|---|---|
| 1, top left | Add point | command 1 (no label, disabled on our device at the time) |
| 2, top right | Start continuous mode | none |
| 3, bottom left | New contour | New layer |
| 4, bottom right | Undo | **Clear contour** |

> **Warning:** holding button 4 clears the current contour at once, without confirmation. The button fills up while you hold it; slide your finger away before it is full to cancel.

- Two fingers scroll to the connection screen. One finger never scrolls.
- After 10 s without touches the screen dims. A touch in this state still counts as a normal press.
- While connected the screen stays on. Close the app or switch the Proliner off when you finish, otherwise the battery keeps draining.
- To exit, use the Back action twice.
- From version 1.3 the remote can work over the watch lock. This is off by default, see [Lock screen](#lock-screen).

## Lock screen

*From version 1.3. Tested only in automated tests so far, not yet checked on a real watch.*

A watch with a PIN or pattern locks when you take it off your wrist, and the remote disappears behind the lock. If you use the remote in your hand, scroll to the connection screen with two fingers and turn on "Work over the lock screen". The switch is off by default and is shown only on a watch that has a screen lock. It can be turned on only while the watch is unlocked and turned off at any time.

When it is on and the watch locks with the remote open, the remote stays visible. **Anyone holding the watch can then press its buttons, including the one that clears the contour,** and open its connection and diagnostics screen. Everything else, including the wallet, stays locked: the app does not unlock the watch or change its lock settings. After you exit the remote, the lock screen is shown. Use it at your own risk.

"Make visible" and permission requests open system windows, so over the lock they work only after you unlock the watch.

## Security

The Bluetooth link has no PIN, encryption key or device check, because the Proliner protocol does not use them. Any nearby Bluetooth device that knows the watch address and the service UUID can connect in place of the Proliner. It could occupy the link, show its own labels and messages and make the watch vibrate, and it would receive your button presses. It does not gain control of the Proliner this way.

## Install

There is no store version. Download [proliner-watch-remote-1.2.apk](apk/proliner-watch-remote-1.2.apk) or build your own. SHA-256: `2d3086d09325ac356cc7a12c3a8b3fe0a89200669d64d9d8ef1332a28b51f660`.

The interface is in English, or in Russian on a Russian-language watch. The diagnostics log is in English from version 1.3; in 1.2 it is in Russian.

1. On the watch, turn on Developer options, then ADB debugging and Wireless debugging.
2. Choose "Pair new device" on the watch and pair, using the address and code it shows:
   ```
   adb pair WATCH_IP:PAIRING_PORT
   ```
3. Connect, using the address on the main Wireless debugging screen (the port is different):
   ```
   adb connect WATCH_IP:PORT
   ```
4. Install:
   ```
   adb -s WATCH_IP:PORT install proliner-watch-remote-1.2.apk
   ```
5. Turn debugging off again on the watch.

On first start, allow Bluetooth access and visibility. Then tap the Bluetooth icon on the Proliner and choose the watch. The Proliner connects to the watch, not the other way round. After you switch the Proliner off and on, tap its Bluetooth icon again: ours does not reconnect by itself. Visibility is not needed for later connections. Do not run another Proliner remote app on the same watch at the same time.

## Build

JDK 17 and Android SDK platform 36 are needed. Set `ANDROID_HOME` first.

```
./gradlew testDebugUnitTest lintDebug assembleDebug
```

For a signed release, put `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in a properties file outside the repository, set `PROLINER_KEYSTORE_PROPERTIES` to its path and run `./gradlew assembleRelease`.

## Protocol

Worked out for interoperability with a device we own, and checked against it except where noted.

- Classic Bluetooth RFCOMM. The remote is the server: service name `Prodim remote control`, UUID `f7698feb-0808-4734-be01-ab7454021499`, insecure socket. There is no handshake.
- A command is the number in ASCII, a space and a zero byte. "Undo" is `35 20 00`.

| Button | Short | Hold |
|---|---|---|
| 1 | 0 | 1 |
| 2 | 2 | – |
| 3 | 3 | 4 |
| 4 | 5 | 6 |

- The device sends XML in UTF-8. Our device puts no zero byte between documents, so the app finds the end by the closing root tag.

```xml
<buttons>
  <button id="5" enabled="1" text="Undo"/>
  <button id="6" enabled="1" text="Clear contour"/>
</buttons>
```

Not yet seen on a real device:

- `<buttons>` may contain `<message id title text>`, with reply buttons that have ids 32–34. The answer is `32@MESSAGE_ID`, a space and a zero byte.
- `<sounds><signal>N</signal></sounds>`: 0 warning, 1–2 error, 3–4 confirm, 5/6 alarm on/off, 7/8 low battery on/off, 9/10 continuous mode on/off.

## License

[MIT](LICENSE)

## Кратко на русском

Приложение для часов на Wear OS: четыре кнопки пульта Proliner по Bluetooth. **Неофициальное, с компанией Prodim не связано. Proliner — товарный знак Prodim.**

- Проверено на одном Proliner и одних Galaxy Watch Ultra 2 (версия 1.2).
- Экран разделён на 4 кнопки. Короткое нажатие и удержание 0,5 с дают разные команды. Два пальца прокручивают к экрану подключения.
- **Долгое нажатие на кнопку 4 сразу стирает контур, без подтверждения.** Чтобы отменить, сдвинь палец, пока кнопка не заполнилась.
- **Защиты у связи нет:** вместо Proliner к часам может подключиться другое Bluetooth-устройство рядом, если знает их адрес и UUID сервиса. Управлять самим Proliner оно так не сможет.
- Пока есть связь, экран не гаснет, только тускнеет. После работы закрой приложение или выключи Proliner.
- **Блокировка (с версии 1.3, на аппарате ещё не проверено):** чтобы пульт не пропадал, когда снятые с руки часы блокируются, включи на экране подключения «Работать поверх блокировки». По умолчанию выключено; пункт есть только на часах с блокировкой экрана, включить его можно только на разблокированных часах. Пока пульт открыт, взявший часы сможет нажимать его кнопки, в том числе стереть контур, и открыть экран подключения и диагностики. Остальное, включая кошелёк, остаётся заблокировано, после выхода виден экран блокировки. Включаешь на свой риск. «Сделать видимыми» и запрос разрешений поверх блокировки не работают, сначала разблокируй часы.
- Установка: скачай [APK](apk/proliner-watch-remote-1.2.apk), включи на часах отладку по Wi-Fi, затем выполни `adb pair`, `adb connect` и `adb install` (команды выше). При первом запуске разреши Bluetooth и видимость, потом нажми значок Bluetooth на Proliner и выбери часы. После выключения Proliner подключай его так же вручную: наш сам не переподключается. Видимость повторно включать не нужно.
