'use strict';
// Meldet, ob die Browser-Erweiterung ihren Dienst tut. Der Browser selbst lässt sich ohne Admin-Rechte
// nicht zwingen; die App merkt nur, wenn ein Browser läuft, aber kein Heartbeat kommt oder private Fenster fehlen.

const STALE_MS = 15_000;
// Zwei Prozess-Aktualisierungen: die Liste ist bis zu 30 s alt, ein eben geschlossener Browser gälte sonst kurz als „fehlt“.
const MISSING_AFTER_MS = 60_000;

const FAMILIES = {
  chromium: { label: 'Chrome, Edge oder Brave', processes: ['chrome.exe', 'msedge.exe', 'brave.exe', 'vivaldi.exe', 'opera.exe'] },
  firefox: { label: 'Firefox', processes: ['firefox.exe'] },
};

// Automatisierte Browser (Tests, Skripte) haben die Erweiterung nie. Nur ganze Schalter, damit Adressen nicht zählen.
const AUTOMATION = /(^|\s)"?(--?headless(=\S*)?|-juggler-pipe|--remote-debugging-pipe|--enable-automation)"?(\s|$)/;
const PLAYWRIGHT_EXE = /^("[^"]*|[^\s"]*)\\ms-playwright\\/i;

/**
 * Namen der Browser, die der User selbst offen hat, aus der JSON-Ausgabe von Win32_Process. Unterprozesse zählen nie, sie
 * tragen die Schalter des Hauptprozesses nicht sicher. Ohne lesbare Kommandozeile (z. B. erhöht gestartet) zählt der Prozess.
 */
function runningBrowsers(json) {
  const rows = json.trim() ? [JSON.parse(json)].flat() : [];
  const own = rows.filter(({ CommandLine: cmd, ExecutablePath: exe }) => !/(^|\s)(--type=|-contentproc(\s|$))/.test(cmd ?? '')
    && !AUTOMATION.test(cmd ?? '') && !PLAYWRIGHT_EXE.test(exe ?? '') && !PLAYWRIGHT_EXE.test(cmd ?? ''));
  return new Set(own.map((r) => r.Name.toLowerCase()));
}

/**
 * Gibt „missing“ erst weiter, wenn der Zustand MISSING_AFTER_MS anhält, vorher „unknown“. since (Map) merkt sich den Beginn;
 * ohne Map gilt der Zustand sofort.
 */
function settled(since, key, state, now) {
  if (!since) return state;
  if (state !== 'missing') {
    since.delete(key);
    return state;
  }
  if (!since.has(key)) since.set(key, now);
  return now - since.get(key) >= MISSING_AFTER_MS ? state : 'unknown';
}

// shortcut: pro Browser-Familie statt pro Programm. Brave ohne Erweiterung fällt nicht auf, solange Chrome sie hat, und ein
// im Hintergrund laufendes msedge.exe gibt Firefox-Nutzern ein falsches „fehlt“. Bei Bedarf pro Prozess prüfen.
/** running: Menge der laufenden Prozessnamen (klein geschrieben) oder null, wenn unbekannt. */
function evaluate({ clients, running, now, since }) {
  const families = {};
  const problems = [];
  for (const [family, info] of Object.entries(FAMILIES)) {
    const fresh = [...clients.values()].filter((c) => c.browser === family && now - c.seen <= STALE_MS);
    const isRunning = running ? info.processes.some((p) => running.has(p)) : null;
    let state;
    if (fresh.length > 0) state = 'ok';
    else if (isRunning === true) state = 'missing';
    else if (isRunning === false) state = 'idle';
    else state = 'unknown';
    state = settled(since, family, state, now);
    // false = ausdrücklich nicht erlaubt; null = die Erweiterung konnte es nicht feststellen
    const incognito = fresh.some((c) => c.incognitoAllowed === false) ? 'denied' : fresh.some((c) => c.incognitoAllowed === true) ? 'ok' : 'unknown';
    families[family] = { label: info.label, state, incognito, browser: fresh[0]?.label ?? null };
    if (state === 'missing') problems.push({ key: `${family}:missing`, family, kind: 'missing', label: info.label });
    if (state === 'ok' && incognito === 'denied') problems.push({ key: `${family}:incognito`, family, kind: 'incognito', label: info.label });
  }
  return { families, problems };
}

module.exports = { evaluate, runningBrowsers, settled, FAMILIES, STALE_MS };
