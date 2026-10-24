# galgal tv

Android-TV-Viewer für die Cloud-Fotos (Nextcloud/WebDAV) – Ableger von `../galgal`, aber eigenständig:
kein Sync, kein Auto-Tagging, kein Editieren, keine lokalen Medien.

## Aufteilung der Einstellungen

| Was | Wo |
|---|---|
| Server-URL, angezeigte Ordner | Konfigurationsdatei `galgal-tv.json` |
| Anmeldung | am TV per QR-Code (Nextcloud Login Flow v2) |
| Design (Dunkel/Hell/System), Kacheln pro Zeile, Sortierung, Diashow (Dauer, Zufall, Unterordner, Uhr) | am TV unter *Einstellungen* |

## Konfigurationsdatei

```json
{
  "server": {
    "url": "https://cloud.example.com"
  },
  "folders": [
    { "name": "Kamera", "path": "SofortUpload/Camera" },
    "Fotos/Urlaub"
  ]
}
```

- `url`: Nextcloud-Basis-URL (→ `remote.php/dav/files/<login>`) oder eine volle WebDAV-URL mit `/remote.php/…`.
- Kein Passwort in der Datei: Beim ersten Start zeigt der TV einen QR-Code, Anmeldung am Handy,
  der TV bekommt ein eigenes App-Passwort (verschlüsselt im Android-Keystore, in Nextcloud unter
  *Sicherheit → Geräte* widerrufbar). Abmelden unter *Einstellungen → Konto* widerruft es auch serverseitig.
- Nur für reine WebDAV-Server ohne Nextcloud (kein Login Flow): `"plainWebdav": true` plus
  `"user"`/`"password"` in `server` – dann im Klartext, und ohne Server-Vorschaubilder.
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
