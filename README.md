# Doomscroll Blocker

Android-App, die Instagram Reels, YouTube Shorts und TikTok auf ein Tageslimit begrenzt.

## So funktioniert's

- Die App läuft als Bedienungshilfe (Accessibility Service). Android weckt sie nur bei Bildschirmänderungen in Instagram, YouTube und TikTok, sonst schläft sie. Kein Dauer-Dienst. Internet braucht die App nur, um auf GitHub nach einer neuen Version zu suchen (beim Öffnen und alle 6 Stunden im Hintergrund) und die neue Version zu laden. Benachrichtigungen gibt es nur, wenn eine neue Version da ist oder wenn der Blocker eingeschaltet ist, aber nicht mehr läuft; beide lassen sich unter „Hinweise“ ausschalten. Ohne Update-Benachrichtigung entfällt die Suche im Hintergrund.
- Gezählt wird nur die Zeit, in der Reels oder Shorts wirklich offen sind. Der Rest von Instagram und YouTube (Feed, Chats, Suche, normale Videos) zählt nicht und bleibt nutzbar.
- Ist das Limit erreicht, erscheint **„Genug für heute!“** und die App geht aus Reels/Shorts zurück. Bei TikTok geht es zum Startbildschirm, weil TikTok fast nur aus dem Feed besteht.
- Limit wahlweise gemeinsam für alle Apps oder pro App. Um Mitternacht wird alles zurückgesetzt.
- Sperre aufheben: in der Blocker-App einen vorgegebenen Satz mit mindestens 15 Wörtern abtippen (Einfügen ist gesperrt). Gilt nur für heute, pro App oder für alle. Auch ein Lockern der Limits braucht den Satz.
- **Porno-Blocker:** In Chrome, Firefox, Samsung Internet, Brave, Edge, Opera, DuckDuckGo, Vivaldi und Kiwi liest die App nur die Adresszeile. Steht dort eine pornografische Seite oder Suche, geht es zurück und „Diese Seite ist gesperrt“ erscheint. Reicht Zurück nicht (die vorige Seite ist auch gesperrt oder der Browser ginge zu), öffnet derselbe Browser die Google-Startseite, die Google-App ihren Startbildschirm; so bleibt die App nutzbar. Nur wenn das nicht klappt, geht es zum Homescreen. In Apps, deren ganzer Bildschirm gelesen wird (Google-App, Browser ohne bekannte Adresszeile), gilt das auch bei zwei Sperren innerhalb von 10 Sekunden, damit sich ein Neustart nicht wiederholt. Andere Seiten bleiben offen. Der Porno-Blocker ist immer an, bis die App deinstalliert wird; eigene Wörter lassen sich nur hinzufügen. Die Liste steht in [`AdultFilter.kt`](app/src/main/java/com/yuxizhang/doomscroll/AdultFilter.kt).
- **Schutz vor Abschalten:** Die Einstellungsseiten, über die man die App deinstallieren, beenden oder in den Bedienungshilfen ausschalten könnte, werden sofort wieder verlassen. Optional trägt sich die App als Geräteadministrator ein, dann verweigert Android das Deinstallieren ganz. In der App 20 Zeichen abtippen hebt den Schutz für 15 Minuten auf (und entfernt den Geräteadministrator).
- Deinstallieren: Schutz in der App aufheben, dann die App normal deinstallieren. Danach ist der Blocker weg.
- **Datensicherung:** Unter „Datensicherung“ lassen sich Limits, Ruhezeiten, Hinweise, Schriftgröße und der Verlauf als JSON-Datei exportieren und wieder importieren. Lockert ein Import ein Limit, braucht er den Satz; eigene Wörter des Porno-Blockers werden nur ergänzt, nie entfernt. Die Daten tragen eine Schema-Version (`Store.SCHEMA`), Migrationen laufen beim Start und bleiben abwärtskompatibel.
- **Updates:** Release-APKs werden mit einem festen eigenen Schlüssel signiert, sobald die GitHub-Secrets `SIGNING_KEYSTORE_BASE64` und `SIGNING_PASSWORD` gesetzt sind. Dann installieren sich neue Versionen über die alte und die Einstellungen bleiben.

## Windows-Variante

Im Ordner [`desktop/`](desktop/README.md) liegt eine Windows-App (Electron, sitzt im Tray) mit Browser-Erweiterung für Chrome, Edge, Brave und Firefox. Sie zählt und sperrt dieselben Seiten (Instagram Reels, YouTube Shorts, TikTok, Porno-Blocker) mit eigenen Limits, ohne Abgleich mit dem Handy.

## Testen

Vor jedem Release die Punkte in [`TESTLISTE.md`](TESTLISTE.md) auf dem Handy abhaken. Jede neue Version bekommt dort einen eigenen Abschnitt.

## Installieren

**Mit Android Studio:** Projekt öffnen, Handy per USB (USB-Debugging an) verbinden, ▶ Run.

**Fertige APK:** Unter [Releases](../../releases/latest) die Datei `doomscroll-blocker-vX.Y.Z.apk` aufs Handy laden und öffnen. Ein neues Release entsteht automatisch, wenn `versionName` in `app/build.gradle.kts` auf `main` erhöht wird; die APK eines veröffentlichten Releases wird nie ersetzt.

Danach:
1. App öffnen und auf **Bedienungshilfen öffnen** tippen.
2. „Doomscroll Blocker“ einschalten.
3. Falls Android die Option ausgraut („Eingeschränkte Einstellung“): *Einstellungen → Apps → Doomscroll Blocker → ⋮ → Eingeschränkte Einstellungen zulassen*, dann Schritt 2 wiederholen.
4. Manche Hersteller (OnePlus, Oppo, Xiaomi, Huawei, Samsung) beenden Hintergrund-Apps aggressiv. In der App auf **Akku-Optimierung ausschalten** tippen und in den App-Einstellungen Hintergrundaktivität und automatischen Start erlauben. Zeigt die App trotzdem „Blocker ist aus“, den Blocker in den Bedienungshilfen aus- und wieder einschalten.

## Wenn die Erkennung nach einem App-Update nicht mehr klappt

Instagram und YouTube benennen ihre internen Ansichten ab und zu um. Die erkannten IDs stehen in
[`TargetApp.kt`](app/src/main/java/com/yuxizhang/doomscroll/TargetApp.kt). Mit dem *Layout Inspector*
oder `adb shell uiautomator dump` lässt sich die aktuelle ID des Reels/Shorts-Players finden und dort ergänzen.
