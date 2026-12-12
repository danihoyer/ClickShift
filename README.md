# ClickShift

Android-App, die einen **Zwift Click v2** (rechter Controller) mit **MyWhoosh** verbindet.
Die App gibt sich gegenüber MyWhoosh als „MyWhoosh Link“ aus und schickt Schaltbefehle;
MyWhoosh übernimmt das virtuelle Schalten selbst und bleibt direkt mit dem Trainer verbunden
(so funktioniert auch ERG in Trainings weiter).

- **Plus** = hochschalten, **B** = runterschalten (gedrückt halten = mehrere Gänge)
- Der linke Click (Pfeile/Minus) wird nicht genutzt, weil er eine Zwift-Freischaltung braucht.

## Einrichtung
1. App *MyWhoosh Link* auf dem Handy einmal mit MyWhoosh verbinden, danach ganz schließen.
2. In MyWhoosh **Virtual Shifting** einschalten und den echten Trainer koppeln.
3. Zwift-App und BikeControl dürfen nicht gleichzeitig mit dem Click verbunden sein.
4. ClickShift starten → **Starten** → Taste am rechten Click drücken.

## Bauen
```
./gradlew testDebugUnitTest assembleRelease
```
Die APK liegt danach unter `app/build/outputs/apk/release/app-release.apk`.
Auf GitHub baut die Action „APK bauen“ sie bei jedem Push automatisch (unter *Actions* herunterladen).

## Technik
- Click v2: BLE-Dienst `00000001-19ca-4651-86e5-fa29dcdd09d1`, Handshake `RideOn` + `02 03`,
  Tasten als Nachricht `0x23` (Protobuf, Feld 1 = Bitmaske, 0 = gedrückt).
- MyWhoosh Link: TCP-Server auf Port 21587, eine JSON-Zeile pro Befehl, z. B.
  `{"MessageType":"Controls","InGameControls":{"GearShifting":"1"}}`.
