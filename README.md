# galgal tv

Android-TV-Viewer für Fotos aus **öffentlichen Nextcloud-Freigabelinks** (Nur-Lesen reicht) –
Ableger von `../galgal`, aber eigenständig: kein Konto, kein Sync, kein Tagging, kein Editieren,
keine lokalen Medien. Auf dem TV liegen nur die Links und ggf. deren Freigabe-Passwörter.

## Aufteilung der Einstellungen

| Was | Wo |
|---|---|
| Freigabelinks (+ Passwort, Name, Unterordner) | Konfigurationsdatei `config/galgal-tv.yaml` |
| Design, Kacheln pro Zeile, Sortierung, Diashow (Dauer, Zufall, Unterordner, Zoomen & Schwenken, Uhr) | am TV unter *Einstellungen* |

`intervalSeconds`, `shuffle`, `recursive` und `scaleMode` in der Datei sind nur Startwerte für die
TV-Einstellungen – was am TV geändert wurde, hat Vorrang.

## Konfigurationsdatei

Gleiches Format wie `../bravia-screensaver/config/screensaver.yaml`, eine Datei kann für beide dienen:

```yaml
shares:
  - url: https://cloud.example.com/s/AbC123
    password: "geheim"            # optional, in Anführungszeichen
    name: Familie                 # optional, Name in der Seitenleiste
  - url: https://cloud.example.com/s/XyZ789
    folders: [Urlaub, Wandern]    # optional, jeder wird ein eigener Eintrag
intervalSeconds: 30
shuffle: folder                   # folder/true = gemischt, false = Reihenfolge
recursive: false
scaleMode: zoomScrollFill         # zoomScrollFill/scrollFill = zoomen & schwenken, sonst ganzes Bild
```

`config/galgal-tv.yaml` ist gitignored und wird beim Bauen **ins APK eingebaut** (Vorlage:
`config/galgal-tv.yaml.example`). Ohne Neubau überschreiben (App einmal gestartet haben):

```
adb push config/galgal-tv.yaml /sdcard/Android/data/com.galgal.tv/files/galgal-tv.yaml
```

Danach am TV *Einstellungen → Konfiguration neu laden*.

Vorschaubilder: Freigaben ohne Passwort nutzen die Server-Vorschau. Bei Freigaben mit Passwort
lehnt Nextcloud die Vorschau ab und drosselt nach mehreren Ablehnungen (HTTP 429) – dort werden
die Originale geladen (Coil-Disk-Cache, 1 GB).

## Fernbedienung

| Wo | Taste | Aktion |
|---|---|---|
| überall | Grün | zuletzt gehörten Sender starten / Radio stoppen |
| überall | Rot | Bildschirm aus (Radio läuft weiter); jede Taste schaltet ihn wieder an |
| Raster / Viewer | Gelb | gewähltes Bild dauerhaft ausblenden (nur auf diesem TV, auch in Diashows) |
| Galerie in der Seitenleiste | Gelb lange drücken | alle ausgeblendeten Bilder dieser Galerie wieder einblenden |
| Raster | Steuerkreuz / OK | navigieren / öffnen |
| Raster | ⏯ | Diashow ab fokussiertem Bild bzw. über fokussierten Ordner |
| Raster | CH+/CH−, ⏪/⏩, Bild↑/↓ | zum vorherigen/nächsten Monat springen |
| Raster | Zurück | zur Seitenleiste, dort nochmal = beenden |
| Raster (oben) | „Neueste/Älteste zuerst“ | Sortierung umschalten (gilt auch für Einstellungen und Diashow) |
| Viewer | ◀ ▶ | vorheriges/nächstes Bild |
| Viewer | ▲ ▼ | drehen (nur temporär, wird nicht gespeichert) |
| Viewer | OK | Info einblenden (Video: abspielen) |
| Viewer | ⏯ | Diashow an/aus |
| Viewer | 1–9 | in diesen Bildbereich zoomen (1 oben links … 9 unten rechts; Stärke in den Einstellungen) |
| Viewer | CH+/CH− | Zoom stärker/schwächer (ungezoomt: CH+ zoomt in die Bildmitte) |
| Viewer (gezoomt) | ◀ ▶ ▲ ▼ | Bildausschnitt verschieben |
| Viewer (gezoomt) | 0 / Zurück | Zoom aufheben |
| Radio | OK | Sender spielen, auf laufendem Sender: stoppen |
| Radio | OK lange drücken, Menü, Info | Sender als Favorit merken/entfernen (Favoriten stehen ganz oben) |
| Radio (Favorit) | Menü, dann Pfeile, OK | Favorit verschieben |

Unten in der Seitenleiste stehen drei Icons: Diashow über alle Alben (gemischt, mit
Unterordnern je nach Einstellung), Radio und Einstellungen.

## Radio

Internetradio aus dem freien Verzeichnis [radio-browser.info](https://www.radio-browser.info):
die meistgehörten deutschen Sender, Suche nach Namen (weltweit) und Favoriten (am TV gespeichert).
DAB+ selbst kann der TV nicht empfangen, die DAB+-Programme gibt es aber praktisch alle als Stream.
Das Radio läuft beim Blättern und in der Diashow weiter, pausiert während eines Videos und stoppt,
sobald galgal tv verlassen wird.

## Bauen

Siehe `~/.claude/skills/android-dev`. Release (R8, signiert, ~2,5 MB, Kaltstart ~1,7 s statt ~15 s im Debug):

```
gradle :app:assembleRelease   # → app/build/outputs/apk/release/app-release.apk
```

Signiert wird mit `keystore.properties` (gitignored), die auf `~/.android/galgal-tv-release.jks` zeigt.
Den Keystore sichern – ohne ihn lassen sich Updates nicht über die installierte App installieren.
Fehlt die Datei, bleibt der Release-Build unsigniert. Debug und Release haben verschiedene Signaturen:
Wechsel nur per `adb uninstall com.galgal.tv` (TV-Einstellungen der App gehen dabei verloren).

Startbildschirm: Im cleanyourtv-Launcher steht galgal tv im Dock (`~/projects/cleanyourtv`,
`dock_apps` in `launcher/app/src/main/res/values/config.xml`, dann `work/install-launcher.sh`).

## Lizenz und Quellen

Lizenz: [GNU General Public License v3.0](LICENSE).

- **Vorlage:** Ableger der Android-App [galgal](https://github.com/p2kkx/galgal) (GPL-3.0).
- **Bibliotheken** (Apache-2.0, soweit nicht anders angegeben): AndroidX, Jetpack Compose (Material 3), Coil 3, Media3 (ExoPlayer, HLS), OkHttp, kotlinx.coroutines, SnakeYAML Engine; JUnit (EPL-1.0) und org.json (nur Tests).
- **Radio:** Die Senderliste kommt aus dem frei nutzbaren [Radio Browser](https://www.radio-browser.info/) (Community-Datenbank); die Streams gehören den jeweiligen Sendern.
- Nextcloud ist eine Marke der Nextcloud GmbH; dieses Projekt ist nicht mit ihr verbunden.
