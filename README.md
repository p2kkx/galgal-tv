# Galgal TV

Android-TV-Viewer für die Cloud-Fotos (Nextcloud/WebDAV) – Ableger von `../galgal`, aber eigenständig:
kein Sync, kein Auto-Tagging, kein Editieren, keine lokalen Medien.

## Aufteilung der Einstellungen

| Was | Wo |
|---|---|
| Server, Benutzer, App-Passwort, angezeigte Ordner | Konfigurationsdatei `galgal-tv.json` |
| Design (Dunkel/Hell/System), Kacheln pro Zeile, Sortierung, Diashow (Dauer, Zufall, Unterordner, Uhr) | am TV unter *Einstellungen* |

## Konfigurationsdatei

```json
{
  "server": {
    "url": "https://cloud.example.com",
    "user": "alex",
    "password": "App-Passwort aus Nextcloud"
  },
  "folders": [
    { "name": "Kamera", "path": "SofortUpload/Camera" },
    "Fotos/Urlaub"
  ]
}
```

- `url`: Nextcloud-Basis-URL (→ `remote.php/dav/files/<user>`) oder eine volle WebDAV-URL mit `/remote.php/…`.
  Reiner WebDAV-Server ohne Nextcloud: `"plainWebdav": true` (dann keine Server-Vorschaubilder).
- `folders`: Pfade relativ zum Benutzer-Root; als Text oder `{name, path}`. Fehlt die Liste → ganzer Root.

Auf den TV bringen (App einmal gestartet haben, damit das Verzeichnis existiert):

```
adb push galgal-tv.json /sdcard/Android/data/com.galgal.tv/files/galgal-tv.json
```

Danach in der App *Einstellungen → Konfiguration neu laden*.

## Fernbedienung

| Wo | Taste | Aktion |
|---|---|---|
| Raster | Steuerkreuz / OK | navigieren / öffnen |
| Raster | ⏯ | Diashow ab fokussiertem Bild bzw. über fokussierten Ordner |
| Raster | CH+/CH−, ⏪/⏩, Bild↑/↓ | zum vorherigen/nächsten Monat springen |
| Raster | Zurück | zur Seitenleiste, dort nochmal = beenden |
| Viewer | ◀ ▶ | vorheriges/nächstes Bild |
| Viewer | ▲ ▼ | drehen (nur temporär, wird nicht gespeichert) |
| Viewer | OK | Info einblenden (Video: abspielen) |
| Viewer | ⏯ | Diashow an/aus |

## Bauen

Siehe `~/.claude/skills/android-dev` – `gradle :app:assembleDebug`, APK unter `app/build/outputs/apk/debug/`.
