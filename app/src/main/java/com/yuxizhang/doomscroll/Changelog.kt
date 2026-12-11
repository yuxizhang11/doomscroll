package com.yuxizhang.doomscroll

/** What changed in each version, newest first. Keep in sync with CHANGELOG.md. */
object Changelog {

    val entries: List<Pair<String, List<String>>> = listOf(
        "1.29.1" to listOf(
            "Nach einer Porno-Sperre bleibt der Browser offen und lädt die Google-Startseite; die Google-App startet neu.",
            "Behoben: Nach einer Sperre wurdest du beim Wiederöffnen immer wieder aus der App geworfen.",
            "Behoben: In neuen Firefox-Versionen werden gesperrte Seiten wieder erkannt.",
        ),
        "1.29.0" to listOf(
            "Läuft der Blocker nicht, obwohl er eingeschaltet ist, zeigt die App „AUS“ und erklärt, wie du ihn wieder startest.",
            "Neue Benachrichtigung „Blocker ist aus“, unter „Hinweise“ abschaltbar.",
            "Neue Karte „Im Hintergrund laufen lassen“: Akku-Optimierung für den Blocker ausschalten.",
            "Unter „Darstellung“: Animationen abschalten oder Bewegung reduzieren.",
            "Alle Schalter haben jetzt Beschreibungen für TalkBack.",
            "Behoben: Lief ein Video über Mitternacht, sperrte der alte Limit-Timer trotz neuem Tag.",
            "Behoben: Bei abgeschalteter Update-Benachrichtigung sucht die App nicht mehr im Hintergrund.",
            "Behoben: Ein abgebrochener Download hinterlässt keine halbe Installation mehr.",
            "Behoben: Die Anzeige „AN/AUS“ oben wird nicht mehr abgeschnitten.",
            "Hinweise und Titel ohne Emoji.",
            "Für Android 16 angepasst.",
        ),
        "1.28" to listOf(
            "Porno-Blocker: dauerhaft an bis zur Deinstallation, kein Ausschalten und keine Tages-Aufhebung mehr; eigene Wörter lassen sich nur noch hinzufügen.",
            "Update: Vor der Installation wird die neueste Version noch einmal abgefragt.",
        ),
        "1.27" to listOf(
            "YouTube und Instagram: Öffnet die App direkt ein Short oder Reel, landest du nach der Sperre auf der Startseite der App statt auf dem Homescreen.",
        ),
        "1.26" to listOf(
            "Eingebundene Apps: Trennlinie zwischen den Apps, das ✕ ist kleiner und steht direkt neben dem Namen.",
        ),
        "1.25" to listOf(
            "Eigene Wörter: Beispieltext im Hinweis entfernt.",
        ),
        "1.24" to listOf(
            "Porno-Blocker: eigene Wörter (z. B. deepfake) im Browser sperren; Entfernen nur mit Code.",
            "Porno-Blocker wirkt in weiteren Browsern (u. a. „Internet“ von Xiaomi, Huawei, Oppo, Vivo, Yandex, UC, Google-App).",
        ),
        "1.23" to listOf(
            "Die Restzeit erscheint jetzt auch, wenn du schnell aus einem Reel oder Short raus- und in das nächste reingehst.",
        ),
        "1.22" to listOf(
            "Datensicherung: Einstellungen und Verlauf exportieren und auf einem anderen Handy importieren.",
        ),
        "1.21" to listOf(
            "Neuer Bereich Hinweise: Restzeit, Update-Benachrichtigung, Update-Popup und „Was ist neu“ einzeln abschaltbar.",
        ),
        "1.20" to listOf(
            "Schriftgröße in der App einstellbar (Darstellung).",
            "Größere Tippflächen und besserer Kontrast, Knöpfe für TalkBack beschriftet.",
        ),
        "1.19" to listOf(
            "Die Restzeit erscheint schneller und auch dann jedes Mal, wenn du Shorts oder Reels kurz hintereinander öffnest und schließt.",
        ),
        "1.18" to listOf(
            "Die Restzeit erscheint jetzt jedes Mal, wenn du Reels oder Shorts öffnest.",
        ),
        "1.17" to listOf(
            "Popup in der App, sobald ein Update verfügbar ist.",
        ),
        "1.16" to listOf(
            "Nach jedem Update zeigt die App kurz, was neu ist.",
            "Alle Änderungen stehen jetzt im Changelog.",
        ),
        "1.15" to listOf(
            "Absturz beim Öffnen behoben, der in 1.14 bei eingeschaltetem Blocker auftrat.",
        ),
        "1.14" to listOf(
            "Kürzeres Design: Einstellungen sind eingeklappt und öffnen sich beim Antippen.",
            "Benachrichtigung, sobald eine neue Version da ist, auch wenn die App geschlossen ist.",
            "Beim Öffnen eines Reels oder Shorts erscheint kurz die Restzeit.",
            "„Einführung wiederholen“ unter Limits.",
        ),
        "1.13" to listOf(
            "Videos in Instagram-Stories werden nicht mehr gesperrt.",
        ),
        "1.12" to listOf(
            "Updates direkt in der App suchen und mit einem Tipp installieren.",
        ),
        "1.11" to listOf(
            "Einführung beim ersten Start: Apps auswählen und Zeit festlegen.",
            "Nicht gewählte Apps werden ausgeblendet und lassen sich später ergänzen.",
            "Instagram: auch Reels, die aus dem Feed im Vollbild geöffnet werden, zählen.",
        ),
        "1.10" to listOf(
            "Instagram: nur noch Reels im Vollbild zählen, Reels im Feed nicht.",
        ),
        "1.9" to listOf(
            "Fehler- und Leistungsprüfung: Erkennung zuverlässiger, weniger Fehlalarme beim Porno-Blocker, richtige Meldung während der Ruhezeit.",
        ),
        "1.8" to listOf(
            "Vorwarnzeit einstellbar; bei kurzen Limits kommt keine Warnung.",
        ),
        "1.7" to listOf(
            "Mehr Browser und Reels-Quellen: Snapchat Spotlight, Facebook Reels, YouTube Shorts im Browser.",
            "Warnung kurz vor Ablauf des Limits.",
            "Ruhezeiten, in denen alles gesperrt ist.",
            "Statistik der letzten 7 Tage.",
        ),
        "1.6" to listOf(
            "Knopf, der die App-Einstellungen öffnet.",
        ),
        "1.5" to listOf(
            "Porno-Blocker sperrt schon beim Tippen und reagiert schneller.",
        ),
        "1.4" to listOf(
            "Porno-Blocker erkennt Firefox mit der neuen Adressleiste.",
        ),
        "1.3" to listOf(
            "Minuten-Limits lassen sich direkt eintippen.",
        ),
        "1.2" to listOf(
            "Schutz vor Abschalten und Deinstallieren, aufhebbar mit 20 Zeichen.",
            "Fester Signaturschlüssel, damit Updates über die alte Version installiert werden.",
        ),
        "1.1" to listOf(
            "Porno-Blocker für Browser.",
            "Neues Design.",
        ),
        "1.0" to listOf(
            "Erste Version: Tageslimit für Instagram Reels, YouTube Shorts und TikTok, gemeinsam oder pro App.",
            "Aufheben für heute nur mit einem langen Satz.",
        ),
    )

    /** Entries newer than [since], or only the current one when [since] is unknown. */
    fun since(since: String?, current: String): List<Pair<String, List<String>>> =
        if (since == null) entries.filter { it.first == current }
        else entries.filter { Updater.isNewer(it.first, since) && !Updater.isNewer(it.first, current) }
}
