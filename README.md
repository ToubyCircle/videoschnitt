# Videoschnitt

Schlichte Android-App (ab Android 10) zum Schneiden von Videos, auch automatisch zum Takt der Musik. Alles läuft auf dem Handy, nichts wird hochgeladen.

**Installieren:** unter [Releases](../../releases) die neueste `videoschnitt.apk` herunterladen und öffnen.

## Was die App kann

- **Clips:** kürzen (Griffe an der Zeitleiste), teilen, kopieren, verschieben, löschen; jeder Schritt lässt sich rückgängig machen
- **Zum Takt schneiden:** findet Tempo und Taktanfänge eines Liedes, sucht in den Videos die Stellen mit viel Bewegung und legt alle Schnitte auf die Schläge. In lauten Teilen wird schneller geschnitten, in leisen ruhiger
- **Nur ausrichten:** rückt eigene Schnitte auf den nächsten Schlag
- **Übergänge:** Blitz, über Schwarz, Zoom, Drehung
- **Tempo** von 0,25× bis 8×, **Text**, **Filter**, Lautstärke von Originalton und Musik
- **Formate:** 16:9, 9:16, 1:1 und 4:3; Export von 720p bis 4K nach `Movies/Videoschnitt`

## Grenzen

- Die Taktsuche geht von einem Viervierteltakt mit gleichmässigem Tempo aus. Bei Musik ohne deutliche Schläge kann sie danebenliegen.
- Bewertet wird, wie stark sich das Bild ändert, nicht was darauf zu sehen ist.
- HDR-Videos werden in normale Farben umgerechnet.

## Aufbau

- `Beats.java`, `Scenes.java`, `AutoCut.java`: Takt, Szenen und automatischer Schnitt (reines Java mit Tests)
- `Project.java`: der Film und sein Speicherformat
- `Media.java`: Dateien lesen
- `Film.java`: baut daraus die Media3-Komposition für Vorschau und Export
- `ExportService.java`: Export im Hintergrund
- `MainActivity.java`, `TimelineView.java`: Oberfläche

Jeder Push auf `main` baut die APK, testet sie im Emulator und veröffentlicht sie unter Releases. Der Signaturschlüssel liegt nur im GitHub-Secret `SIGNATUR`, nicht im Repo.
