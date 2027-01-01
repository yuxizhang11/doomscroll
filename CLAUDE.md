# Doomscroll Blocker

Android-App (Kotlin, reine Framework-Views, kein AndroidX, kein Compose). Zählt Reels, Shorts und TikTok über einen Accessibility Service und sperrt bei Tageslimit. Details für Nutzer stehen in `README.md`. Dazu eine Windows-Variante in `desktop/` (Electron, eigene Limits, kein Abgleich mit dem Handy).

## Repo-Karte

- `app/src/main/java/com/yuxizhang/doomscroll/`
  - `BlockerService.kt`: Accessibility Service, zählt die Zeit, sperrt, zeigt die Hinweise (Einstieg der App-Logik).
  - `TargetApp.kt`: die beobachteten Apps und wie ihre Kurzvideo-Bildschirme erkannt werden (View-IDs, Tabs, Web-Adressen).
  - `AdultFilter.kt`: Porno-Blocker (Browserliste, Adresserkennung, Wortlisten). `Guard.kt`: Schutz vor Abschalten und Deinstallieren.
  - `Store.kt`: alle Einstellungen und Tageszähler in einer SharedPreferences-Datei, `SCHEMA` und Migrationen. `Backup.kt`: Export und Import als JSON.
  - `MainActivity.kt`: Einstellungen, Einführung, Heute-Anzeige. `UnlockActivity.kt`: Satz oder 20 Zeichen abtippen zum Lockern.
  - `Ui.kt`: kleines Design-System aus Framework-Views (Farben, Karten, Knöpfe). `AdminReceiver.kt`: Geräteadmin ohne Rechte.
  - `Motion.kt`: Animationsschalter (`motion_on`, `motion_reduce` in `Store.kt`, Systemwert Animationsskala); Ripple, Schalter, Dialoge, Seitenwechsel und das Hinweis-Overlay fragen hier den Modus ab. Neue Animationen nur über `Motion`.
  - `Updater.kt`, `UpdateJob.kt`: Update-Suche über die GitHub-Releases, Installation, Benachrichtigung. Der Job warnt auch, wenn der Dienst eingeschaltet, aber nicht gebunden ist; ob er läuft, immer über `BlockerService.state` fragen, nie nur über die Systemeinstellung. `Changelog.kt`: Änderungen in der App.
- `app/src/test/`: JVM-Unit-Tests der Logik (Versionsvergleich, Ruhezeit-Fenster, Porno-Filter, Erkennung per Adresse, Backup-Lesen, Animationsmodus, Changelog).
- `app/src/main/res/xml/accessibility_config.xml`: Paketliste des Service, muss zu `TargetApp`, `AdultFilter.BROWSERS` und `Guard.PACKAGES` passen.
- `CHANGELOG.md` und `Changelog.kt` müssen gleich bleiben, `TESTLISTE.md` hat pro Release einen Abschnitt.
- `.github/workflows/build.yml` (Build, Lint, Release bei Push auf `main`), `smoke.yml` und `.github/smoke.sh` (Start auf dem Emulator).
- `desktop/`: Windows-Variante (Electron, Tray) mit eigener Versionierung (`desktop/package.json`, `desktop/CHANGELOG.md`), getrennt von der Android-App. Details in `desktop/README.md`.
  - `main.js`: Tray, Panel (klein am Tray, „Mehr“ klappt zu den Reitern auf; Lage und Größe rechnet `src/core/flyout.js`), Server, Hintergrundprüfungen. `src/core/`: reine Logik (`tracker.js` zählt und sperrt wie `BlockerService.kt`, `store.js` wie `Store.kt`, `adult-filter.js` wie `AdultFilter.kt`, `unlock.js` wie `UnlockActivity.kt`, `backup.js`). Die Porno-Liste muss zu `AdultFilter.kt` passen.
  - `src/server.js`: lokaler Server (nur 127.0.0.1, Token). `src/ui/`: Oberfläche (Reiter „Erweiterung“ = geführte Einrichtung). `src/smoke.js`: Selbsttest `electron . --smoke`.
  - Automatische Kopplung per Native Messaging: `src/core/native-messaging.js` (Manifeste, Registry-Schlüssel, feste Erweiterungs-ID), `src/native-setup.js` (schreibt Dateien und HKCU-Einträge beim Start), `native-host/host.js` (der Host, nur Code und Port), `src/core/browsers.js` (Browser-Erkennung, Adressen, Status je Browser). `installer/installer.nsh` entfernt die Einträge beim Deinstallieren; die Schlüssel müssen zu `BROWSER_KEYS` passen (Test).
  - Firefox dauerhaft: `tools/firefox-signieren.js` (`npm run firefox:signieren`, Schlüssel nur aus `WEB_EXT_API_KEY`/`WEB_EXT_API_SECRET` oder `AMO_JWT_ISSUER`/`AMO_JWT_SECRET`, das AMO-Secret sonst DPAPI-verschlüsselt über `C:\Claude\tools\geheim.ps1`) legt `firefox/doomscroll-blocker.xpi` ab; die App bietet dann „In Firefox installieren“ (`main.js`, `installFirefoxXpi`), `installer/installer.nsh` trägt sie in die Firefox-Richtlinie `Extensions\Install` ein (Schlüssel und Dateiname müssen zu `src/core/firefox-policy.js` passen, Test) und erlaubt ihr per `ExtensionSettings` die privaten Fenster (Gecko-ID wie im Manifest, Test; fremde Richtlinien werden nicht verdrängt), `extension/manifest.json` braucht je Änderung eine höhere `version`.
  - `extension/`: Browser-Erweiterung (Chrome, Edge, Brave, Firefox), meldet Tab-Adressen an den Server und leitet gesperrte Tabs um. Port und Meldungsformat müssen zu `src/server.js` passen; `key` im Manifest und `src/core/native-messaging.js` (`EXTENSION_ID`) gehören zusammen (Test).
  - `assets/logo.svg`: Logo der Handy-App (aus `ic_launcher_foreground.xml`), Quelle aller Icons (`icon.ico`, `tray*.png`, `extension/icons/`); neu erzeugen mit `cd desktop && npx electron tools/make-icons.js`. Die Sperrseite bettet das SVG als Data-Adresse ein (`src/blocked-page.js`).
  - `test/`: `cd desktop && npm test` (`node --test`).

## Bauen und Testen

- Unit-Tests: `./gradlew testDebugUnitTest` (reine JVM, Logik ohne Gerät).
- Alles wie in der CI: `./gradlew --no-daemon testDebugUnitTest assembleDebug assembleRelease lint`. Unter Windows braucht das ein JDK 17 oder neuer in `JAVA_HOME` (JDK 21 geht, das mitgelieferte JDK von Android Studio hing in einer Session), eine `local.properties` mit `sdk.dir` und den Aufruf als `.\gradlew.bat` (ohne `.\` findet `cmd` die Datei hier nicht).
- Ist das GitHub-Actions-Kontingent aufgebraucht, läuft derselbe Build lokal. `release-lokal.sh` kennt diese App nicht.

## Release

- Desktop: Releases tragen den Tag `desktop-vX.Y.Z` und müssen mit `--latest=false` angelegt werden, weil `Updater.kt` der Handy-App `/releases/latest` abfragt. Lokaler Installer-Build mit `cd desktop && npm run dist` (electron-builder, NSIS, unsigniert); noch keine CI und kein Release für `desktop/`.

- Version steht in `app/build.gradle.kts` (`versionName`, `versionCode`), Release-Notes sind der Abschnitt in `CHANGELOG.md`, dazu `Changelog.kt` und `TESTLISTE.md`.
- Ein Push auf `main` veröffentlicht nur eine neue `versionName`; `build.yml` ersetzt nie die APK eines bestehenden Releases (sonst bekämen installierte Apps den Stand nie angeboten).
- Releases laufen nach den Regeln in `C:\Claude\CLAUDE.md` (erst Rückfrage, dann bauen). Die APK wird mit dem festen Schlüssel signiert, sonst lässt sie sich nicht über die installierte App installieren.
