'use strict';
// Dauerhafte Firefox-Installation: Richtlinien-Logik, Signier-Skript (nur die Teile ohne Netz und ohne Schlüssel) und der Eintrag
// im Installer. Mit echtem Firefox ist das NICHT geprüft: die Richtlinie braucht eine signierte .xpi und Administratorrechte.

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const crypto = require('node:crypto');
const { execFileSync } = require('node:child_process');
const policy = require('../src/core/firefox-policy');
const nm = require('../src/core/native-messaging');
const sign = require('../tools/firefox-signieren');

const root = path.join(__dirname, '..');
const XPI = 'C:\\Program Files\\Doomscroll Desktop\\resources\\firefox\\doomscroll-blocker.xpi';

test('xpiPath: installiert unter resources, in der Entwicklung im Projektordner', () => {
  assert.equal(policy.xpiPath({ isPackaged: true, resourcesPath: 'C:\\App\\resources', appDir: 'C:\\x' }), path.join('C:\\App\\resources', 'firefox', 'doomscroll-blocker.xpi'));
  assert.equal(policy.xpiPath({ isPackaged: false, resourcesPath: 'C:\\r', appDir: 'C:\\dev' }), path.join('C:\\dev', 'firefox', 'doomscroll-blocker.xpi'));
});

test('policyListsXpi liest die Ausgabe von reg query: genau dieser Pfad, Groß- und Kleinschreibung egal', () => {
  const out = `\r\nHKEY_LOCAL_MACHINE\\SOFTWARE\\Policies\\Mozilla\\Firefox\\Extensions\\Install\r\n    1    REG_SZ    https://example.org/a.xpi\r\n    2    REG_SZ    ${XPI}\r\n`;
  assert.equal(policy.policyListsXpi(out, XPI), true);
  assert.equal(policy.policyListsXpi(out.toUpperCase(), XPI), true);
  assert.equal(policy.policyListsXpi(out, 'C:\\Other\\doomscroll-blocker.xpi'), false);
  assert.equal(policy.policyListsXpi('', XPI), false);
  assert.equal(policy.policyListsXpi(undefined, XPI), false);
});

test('policyListsXpi mit echter reg.exe: Wert unter einem Testschlüssel in HKCU, Zustand vorher und nachher gleich', { skip: process.platform !== 'win32' }, () => {
  const key = `HKCU\\Software\\DoomscrollDesktopTest-${crypto.randomBytes(4).toString('hex')}\\Install`;
  const reg = (...args) => execFileSync('reg', args, { windowsHide: true, encoding: 'utf8' });
  const exists = () => { try { reg('query', key); return true; } catch { return false; } };
  assert.equal(exists(), false, 'der Testschlüssel darf nicht vorher da sein');
  try {
    reg('add', key, '/v', '3', '/t', 'REG_SZ', '/d', XPI, '/f');
    assert.equal(policy.policyListsXpi(reg('query', key), XPI), true);
    assert.equal(policy.policyListsXpi(reg('query', key), `${XPI}.alt`), false);
  } finally {
    try { reg('delete', key.replace(/\\Install$/, ''), '/f'); } catch { /* war nicht angelegt */ }
  }
  assert.equal(exists(), false, 'aufgeräumt');
});

test('Installer: schreibt und entfernt den Eintrag unter dem Schlüssel der App, nur bei Deinstallation und nicht bei Update', () => {
  const nsh = fs.readFileSync(path.join(root, 'installer', 'installer.nsh'), 'utf8');
  assert.ok(nsh.includes(policy.POLICY_KEY), 'Schlüssel wie POLICY_KEY');
  assert.ok(nsh.includes(`resources\\firefox\\${policy.XPI_NAME}`), 'Dateiname wie XPI_NAME');
  assert.match(nsh, /\$installMode == "all"[\s\S]*doomscrollPolicyAdd HKLM[\s\S]*\$\{Else\}[\s\S]*doomscrollPolicyAdd HKCU/, 'alle Benutzer: HKLM, sonst HKCU');
  assert.match(nsh, /\$\{ifNot\} \$\{isUpdated\}[\s\S]*doomscrollPolicyRemove HKLM[\s\S]*doomscrollPolicyRemove HKCU[\s\S]*\$\{endIf\}/, 'bei einem Update bleibt der Eintrag stehen');
  assert.match(nsh, /FileExists[^\n]*doomscroll-blocker\.xpi/, 'ohne beiliegende .xpi wird nichts eingetragen');
  assert.doesNotMatch(nsh, /DeleteRegKey [A-Z]+ "SOFTWARE\\Policies/, 'nie den ganzen Richtlinien-Schlüssel löschen (andere Einträge bleiben)');
});

test('Installer: erlaubt private Fenster per ExtensionSettings, ohne fremde Richtlinien zu verdrängen', () => {
  const nsh = fs.readFileSync(path.join(root, 'installer', 'installer.nsh'), 'utf8');
  const { id } = JSON.parse(fs.readFileSync(path.join(root, 'extension', 'manifest.json'), 'utf8')).browser_specific_settings.gecko;
  assert.ok(nsh.includes(`\\ExtensionSettings\\${id}"`), 'Unterschlüssel mit der Gecko-ID der Erweiterung');
  assert.match(nsh, /\$\{If\} \$R2 == 0[\s\S]*ReadRegDWORD[\s\S]*\$\{If\} \$\{Errors\}\s+WriteRegDWORD [^\n]*"private_browsing" 1/, 'nur ohne verdrängte Richtlinie und ohne vorhandenen Wert');
  assert.match(nsh, /EnumRegValue \$R1 \$\{ROOT\}[\s\S]*EnumRegValue \$R1 HKCU[\s\S]*EnumRegKey \$R1 HKCU[\s\S]*policies\.json/, 'JSON-Wert, HKCU und policies.json werden geprüft');
  assert.match(nsh, /\$installMode == "all"[\s\S]*doomscrollPrivateAdd HKLM[\s\S]*\$\{Else\}[\s\S]*doomscrollPrivateAdd HKCU/, 'alle Benutzer: HKLM, sonst HKCU');
  assert.match(nsh, /\$\{ifNot\} \$\{isUpdated\}[\s\S]*doomscrollPrivateRemove HKLM[\s\S]*doomscrollPrivateRemove HKCU[\s\S]*\$\{endIf\}/, 'bei einem Update bleibt der Eintrag stehen');
  assert.doesNotMatch(nsh, /DeleteRegKey (\/ifempty )?[A-Z$\{\}]+ "\$\{DOOMSCROLL_FIREFOX\}"|DeleteRegKey [A-Z$\{\}]+ "\$\{DOOMSCROLL_/, 'Schlüssel nur löschen, wenn leer, nie den Firefox-Schlüssel');
});

test('package.json: .xpi wird als Ressource mitgeliefert, Signier-Skript ist angebunden', () => {
  const pkg = JSON.parse(fs.readFileSync(path.join(root, 'package.json'), 'utf8'));
  assert.ok(pkg.build.extraResources.some((r) => r.from === 'firefox' && r.to === 'firefox' && r.filter.includes('*.xpi')));
  assert.equal(pkg.scripts['firefox:signieren'], 'node tools/firefox-signieren.js');
});

test('Paket für Mozilla: manifest.json oben, Unterordner dabei, keine "./"-Pfade, Gecko-ID wie die Kopplung', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'doomscroll-xpi-'));
  try {
    const zip = sign.paket(path.join(dir, 'paket.zip'));
    const names = sign.zipNamen(zip);
    assert.deepEqual([...names].filter((n) => !n.endsWith('/')).sort(), sign.dateien().sort());
    assert.ok(names.includes('manifest.json') && names.includes('background.js') && names.includes('icons/icon-16.png'));
    assert.ok(names.every((n) => !n.startsWith('./') && !n.startsWith('/') && !n.includes('\\')));
    const manifest = sign.manifestVon(zip);
    assert.equal(manifest.version, JSON.parse(fs.readFileSync(path.join(root, 'extension', 'manifest.json'), 'utf8')).version);
    assert.equal(manifest.browser_specific_settings.gecko.id, nm.GECKO_ID);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('Anmeldung geht nur an Mozilla', () => {
  assert.ok(sign.amoAdresse('https://addons.mozilla.org/api/v5/addons/'));
  assert.ok(sign.amoAdresse('https://versions.addons.mozilla.net/x.xpi'));
  for (const u of ['http://addons.mozilla.org/api/', 'https://evil.example/x.xpi', 'https://addons.mozilla.org.evil.example/', 'https://user@addons.mozilla.org/', 'kein-link']) {
    assert.throws(() => sign.amoAdresse(u), u);
  }
});

test('Schlüssel: nur als vollständiges Paar aus der Umgebung, WEB_EXT vor AMO_JWT, Leerzeichen entfernt', () => {
  assert.deepEqual(sign.schluessel({ WEB_EXT_API_KEY: ' a\n', WEB_EXT_API_SECRET: 'b ', AMO_JWT_ISSUER: 'c', AMO_JWT_SECRET: 'd' }), { iss: 'a', secret: 'b' });
  assert.deepEqual(sign.schluessel({ AMO_JWT_ISSUER: 'c', AMO_JWT_SECRET: 'd' }), { iss: 'c', secret: 'd' });
  assert.equal(sign.schluessel({ WEB_EXT_API_KEY: 'a', AMO_JWT_SECRET: 'd' }), null);
  assert.equal(sign.schluessel({}), null);
});

test('JWT für die AMO-API: HS256, Aussteller und Ablauf, Signatur stimmt', () => {
  const secret = 'nur-ein-testwert';
  const token = sign.jwt('user:test', secret, 1_000_000);
  const [h, p, s] = token.split('.');
  assert.deepEqual(JSON.parse(Buffer.from(h, 'base64url')), { alg: 'HS256', typ: 'JWT' });
  const payload = JSON.parse(Buffer.from(p, 'base64url'));
  assert.equal(payload.iss, 'user:test');
  assert.equal(payload.exp - payload.iat, 60);
  assert.equal(s, crypto.createHmac('sha256', secret).update(`${h}.${p}`).digest('base64url'));
});

test('signierte .xpi (falls schon im Repo) gehört zur aktuellen Version der Erweiterung und trägt eine Mozilla-Signatur', { skip: !fs.existsSync(sign.ZIEL) }, () => {
  assert.ok(sign.zipNamen(sign.ZIEL).some((n) => n.startsWith('META-INF/')), 'Signatur fehlt');
  assert.equal(sign.manifestVon(sign.ZIEL).version, JSON.parse(fs.readFileSync(path.join(root, 'extension', 'manifest.json'), 'utf8')).version, 'Version in extension/manifest.json erhöht, aber nicht neu signiert');
});

test('Geheimnis: Umgebung vor DPAPI-Datei, ohne beides leer', () => {
  const { geheim } = require('../tools/firefox-signieren');
  const heim = require('node:fs').mkdtempSync(require('node:path').join(require('node:os').tmpdir(), 'geheim-'));
  const env = { ...process.env, USERPROFILE: heim };
  delete env.PROBE_GEHEIM;
  try {
    assert.equal(geheim('PROBE_GEHEIM', { ...env, PROBE_GEHEIM: 'aus-env' }), 'aus-env');
    assert.equal(geheim('PROBE_GEHEIM', env), '');
    if (process.platform !== 'win32') return;
    const datei = require('node:path').join(heim, '.geheim', 'PROBE_GEHEIM.dpapi');
    require('node:fs').mkdirSync(require('node:path').dirname(datei));
    const kind = Object.fromEntries(Object.entries(env).filter(([k]) => k.toUpperCase() !== 'PSMODULEPATH'));
    require('node:child_process').execFileSync('powershell.exe', ['-NoProfile', '-NonInteractive', '-Command',
      "[IO.File]::WriteAllText($env:ZIEL, (ConvertFrom-SecureString (ConvertTo-SecureString 'probe-wert' -AsPlainText -Force)))"], { env: { ...kind, ZIEL: datei } });
    assert.equal(geheim('PROBE_GEHEIM', env), 'probe-wert');
  } finally {
    require('node:fs').rmSync(heim, { recursive: true, force: true });
  }
});
