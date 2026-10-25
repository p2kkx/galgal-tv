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

## Alben aus den galgal-Apps (Handy / PC)

Die Alben, die du in der galgal-App am Handy oder am PC anlegst, liegen als kleine Dateien (`<Name>.galgal.json`, eine pro Album) im
Nextcloud-Ordner `galgal-collections/`. Der Fernseher kann sie anzeigen, wenn du

1. in Nextcloud eine **öffentliche Nur-Lesen-Freigabe** für den Ordner `galgal-collections/` anlegst (gern mit Passwort) und
2. den Link in der Konfigurationsdatei als `collections:` einträgst (auch als Objekt mit `url:` und `password:`):

```yaml
collections: https://cloud.example.com/s/CoLl3
```

Jedes Album erscheint dann in der Seitenleiste unter den Freigaben und lässt sich wie ein Ordner öffnen (Raster nach Monaten, Viewer,
Diashow, Sortierung, Gelb blendet Bilder aus). Unter *Einstellungen* steht, wie viele Alben geladen wurden oder was schiefging;
*Aktualisieren* im Album liest die Album-Dateien neu.

Die Diashow über „alle Alben“ unten in der Seitenleiste meint weiterhin die konfigurierten Freigaben; die galgal-Alben haben je eine eigene Diashow (Knopf im Album), damit Bilder nicht doppelt vorkommen.

**Welche Bilder erscheinen:** Der Fernseher kennt nur deine Freigabelinks, nicht deine Nextcloud-Ordner. Ein Bild eines Albums wird
gezeigt, wenn sein Pfad den Ordnernamen einer der oben konfigurierten Freigaben enthält (z. B. Freigabe des Ordners `Familie`, Bild in
`Fotos/Familie/2026/a.jpg`) und die Datei dort wirklich liegt. Passt die Dateigröße nicht zum Album (ein anderes Foto mit gleichem Namen) oder lässt sich ein Bild nicht eindeutig einer Freigabe zuordnen, bleibt es weg, statt ein falsches zu zeigen. Alles andere bleibt unsichtbar, ohne Fehlermeldung: Bilder, die nur auf dem
Handy oder PC liegen, und Bilder außerhalb deiner Freigaben. Liegt der Ordner `galgal-collections/` selbst innerhalb eines Bilderordners,
kann der Pfad den Freigabenamen verlieren; dann bleibt das Album leer (Standard ist `galgal-collections/` direkt im Nextcloud-Hauptordner).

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
