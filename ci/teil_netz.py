tap('Videos auswählen'); choose('wackel.mp4'); shows('Format des Films', 60); tap('Übernehmen'); check('Aufnahme da', shows('Video dazu', 60)); takeover()
# Musik aus dem Internet: ein Dienst auf diesem Rechner antwortet wie Openverse
import http.server, threading, urllib.parse
asked = []; pace = [0.2]
class Service(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = urllib.parse.parse_qs(u.query); asked.append(self.path)
        if u.path == '/lied': self.send_response(302); self.send_header('Location', '/datei/lied.m4a'); self.send_header('Content-Length', '0'); self.end_headers(); return
        if u.path == '/traege': # langsam und ohne Spruenge
            body = open('ci/lied.m4a', 'rb').read(); self.send_response(200); self.send_header('Content-Type', 'audio/mp4'); self.send_header('Content-Length', str(len(body))); self.end_headers()
            try:
                for i in range(0, len(body), 4000): self.wfile.write(body[i:i + 4000]); time.sleep(pace[0])
            except OSError: pass
            return
        if u.path == '/datei/lied.m4a':
            body = open('ci/lied.m4a', 'rb').read(); m = re.match(r'bytes=(\d+)-(\d*)', self.headers.get('Range') or ''); at = int(m[1]) if m else 0; end = int(m[2]) + 1 if m and m[2] else len(body)
            self.send_response(206 if m else 200); self.send_header('Accept-Ranges', 'bytes')
            if m: self.send_header('Content-Range', f'bytes {at}-{end - 1}/{len(body)}')
            self.send_header('Content-Type', 'audio/mp4'); self.send_header('Content-Length', str(end - at)); self.end_headers(); self.wfile.write(body[at:end]); return
        if q.get('q') == ['impact'] or q.get('q') == ['rock'] and sum('q=rock' in p for p in asked) == 1: self.send_response(429); self.send_header('Retry-After', '6' if q['q'] == ['rock'] else '30000'); self.send_header('Content-Length', '0'); self.end_headers(); return
        page = int(q['page'][0]); word = q['q'][0]; pages = 1
        if q.get('category') == ['sound_effect']: songs = [('Vorbeizug', 'by'), ('Wusch', 'cc0')] if word == 'whoosh' else []
        elif word == 'drum and bass' and 'category' in q: pages = 4; songs = [('Nachtlauf', 'by'), ('Verboten', 'by-nc'), ('Freiflug', 'cc0')] + [(f'Stueck {page}-{i}', 'cc0') for i in range(17)] if page == 1 else [(f'Stueck {page}-{i}', 'cc0') for i in range(20)]
        elif word == 'calm drone' and 'category' in q: songs = [('Ruheflug', 'cc0')]
        elif word == 'rock': songs = [('Felsen', 'cc0')]
        elif word in ('drone', 'calm|drone|ruhige|drohne'): songs = [('Ruheflug', 'cc0'), ('Propeller', 'by')]
        else: songs = []
        out = {'result_count': 4, 'page_count': pages, 'page_size': 20, 'page': page, 'results': [{'id': 'lied-' + re.sub('[^a-z0-9]', '-', t.lower()), 'title': t, 'creator': 'Anna Beispiel', 'foreign_landing_url': 'https://example.org/lied', 'url': 'http://10.0.2.2:8765/' + ('traege' if t == 'Freiflug' else 'lied'), 'license': l,
               'license_version': '4.0', 'license_url': 'https://creativecommons.org/licenses/by/4.0/', 'source': 'jamendo', 'duration': 1500 if t in ('Vorbeizug', 'Wusch') else 100000 if t == 'Freiflug' else 60000, 'filetype': 'm4a', 'filesize': None} for i, (t, l) in enumerate(songs)]}
        body = json.dumps(out).encode(); self.send_response(200); self.send_header('Content-Type', 'application/json'); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)
threading.Thread(target=http.server.ThreadingHTTPServer(('0.0.0.0', 8765), Service).serve_forever, daemon=True).start()
shell('setprop', 'debug.gyrocut.musik', 'http://10.0.2.2:8765')
tap('Schnitt'); time.sleep(2); tap_tool('Musik'); tap('Freie Musik im Internet suchen'); time.sleep(2); photo('22-suche'); layout()
# Eigene, deutsche Begriffe: einmal ueber den Knopf, einmal ueber die Tastatur
tap('Stil, Stimmung oder Titel'); shell('input', 'text', 'ruhige%sdrohne'); time.sleep(1); clear(); tap('Suchen'); check('Eigene Begriffe', logged('Musiksuche 2', 60) and shows('Ruheflug') and shows('Propeller') and shows('Lieder zu „calm drone“ und Ähnlichem')); photo('22-eigene')
print('  ', [urllib.parse.parse_qs(p.split('?')[1])['q'] for p in asked])
shell('input', 'keycombination', '113', '29'); field = [b for t, b in screen() if t.casefold().startswith('ruhige drohne')]; print('   Feld', field)
if field: shell('input', 'tap', str(field[0][2] - 20), str((field[0][1] + field[0][3]) // 2))
for _ in range(20): shell('input', 'keyevent', '67')
shell('input', 'text', 'drone'); clear(); shell('input', 'keyevent', '66'); check('Suche ueber die Tastatur', logged('Musiksuche 2', 60) and shows('Propeller')); photo('22-tastatur')
# Filter: nur, was niemanden zu nennen verlangt; die laufende Suche beginnt dabei neu
clear(); tap('Nur Lieder ohne Nennungspflicht'); check('Filter ohne Nennung', logged('Musiksuche 1', 60) and shows('Ruheflug') and 'Propeller' not in text() and 'license=cc0,pdm' in asked[-1]); photo('22-frei'); layout()
clear(); tap('Nur Lieder ohne Nennungspflicht'); check('Filter wieder aus', logged('Musiksuche 2', 60) and shows('Propeller'))
clear(); tap('Rock'); check('Wartet und sucht selbst weiter', logged('Musiksuche wartet 6000', 30) and logged('Musiksuche 1', 60) and shows('Felsen'))
clear(); tap('Drum and Bass'); check('Musiksuche', logged('Musiksuche 19', 60) and shows('Nachtlauf') and 'Verboten' not in text() and sum('drum+and+bass' in p for p in asked) == 1); photo('22-treffer'); layout()
check('Suche richtig gestellt', any('q=drum+and+bass' in p and 'license=by,cc0,pdm' in p and 'category=music' in p for p in asked)); print('  ', asked[:3])
many = [b for t, b in screen() if 'Beispiel' in t]; print('   Lieder zugleich zu sehen', len(many)); clear()
for _ in range(20):
    shell('input', 'swipe', '500', str(many[-1][1]), '500', str(many[0][1]), '250')
    if any('Musiksuche 79' in l for l in log()): break
check('Laedt beim Blaettern nach', logged('Musiksuche 79', 30)); photo('22-mehr')
for _ in range(20): shell('input', 'swipe', '500', str(many[0][3]), '500', str(many[-1][3]), '150')
time.sleep(1)
# Ein traeger Server, der nicht springen kann: nach kurzer Zeit von vorn, lange bevor alles da ist (hier etwa 18 s)
clear(); tap_start('Freiflug'); check('Vorhoeren vor dem Ende des Ladens', logged('Vorhoeren von vorn', 30) and logged('Vorhoeren laeuft', 30))
took = [int(re.search(r'nach (\d+) ms', l)[1]) for l in log() if 'Vorhoeren laeuft' in l]; print('   Gehoert nach ms', took); check('Vorhoeren beginnt frueh', bool(took) and took[0] < 12000)
clear(); tap_start('Nachtlauf'); check('Vorhoeren', logged('Vorhoeren laeuft', 60)); print('  ', [l[-60:] for l in log() if 'Vorhoeren laeuft' in l]); photo('22-hoeren'); layout()
b = [b for t, b in screen() if t.split(' / ')[-1] == 'Stelle im Lied']; print('   Leiste', b); clear()
if b: shell('input', 'tap', str((b[0][0] + b[0][2]) // 2), str((b[0][1] + b[0][3]) // 2)); time.sleep(3)
at = [int(l.split('Vorhoeren ab ')[1]) for l in log() if 'Vorhoeren ab ' in l]; print('   Stelle', at); check('Im Lied spulen', bool(at) and 15000 <= at[0] <= 32000)
clear(); tap('Verwenden'); check('Lied geladen, Takt gefunden', logged('Takt 1', 120)); time.sleep(4)
tap('Gestalten'); time.sleep(2); check('Nachweis nur im Export', 'Musiknachweis' not in text())
tap('Export'); time.sleep(2); check('Nachweis steht neben Format', 'Musiknachweis' in text() and 'Format' in text() and 'Anna Beispiel' not in text()); photo('29-nachweis'); layout()
tap_tool('Musiknachweis'); check('Nachweis im Reiter Export', shows('Musik: „Nachtlauf“ von Anna Beispiel, https://example.org/lied, Lizenz: CC BY 4.0')); photo('29-nachweis-text'); tap('Kopieren'); time.sleep(3)
r = export('netz', nachweis='Musik: „Nachtlauf“ von Anna Beispiel, https://example.org/lied, Lizenz: CC BY 4.0')
if r: check('Lied aus dem Netz ist zu hoeren', r[3] > -40)
# Android darf den Zwischenspeicher leeren: Die App bereitet das Lied dann selbst neu vor
shell('am', 'force-stop', APP); shell('pm', 'trim-caches', '4096G'); time.sleep(3); clear(); shell('am', 'start', '-W', '-n', APP + '/.MainActivity')
check('Lied nach geleertem Zwischenspeicher', logged('Lied wieder vorbereitet', 90) and logged('Vorschau bereit', 60)); print('  ', [l.split('videoschnitt: ')[1] for l in log() if 'Aufgebaut' in l])
# Soundsammlung: aus dem Internet und aus einer Datei fuellen, dann ohne Dienst benutzen
tap('Gestalten'); time.sleep(3); tap_tool('Ton dazu'); photo('33-ton'); tap('Aus dem Internet'); time.sleep(1); tap('Aufprall'); check('Aufgebrauchtes Kontingent wird erklaert', shows('erst wieder ab ', 30) and bool(re.search(r'(heute|morgen), \d+\. \w+, etwa \d\d:\d\d Uhr', text())) and 'Erneut versuchen' in text()); photo('33-kontingent'); layout(); clear(); tap('Zischen'); check('Geraeuschsuche', logged('Musiksuche 2', 60) and shows('Vorbeizug') and shows('Geräusche zu „whoosh“') and any('category=sound_effect' in p for p in asked)); photo('33-geraeusche'); layout()
clear(); tap_start('Vorbeizug'); check('Geraeusch vorhoeren', logged('Vorhoeren laeuft', 60)); clear(); tap('In die Sammlung'); check('In die Sammlung geladen', logged('Sammlung: Vorbeizug', 60) and shows('Vorbeizug'))
# Mehrere zugleich: weitersuchen, waehrend geladen wird; oben steht, wie viele es noch sind
tap('Abbrechen'); time.sleep(1); tap_tool('Musik'); time.sleep(1); tap('Anderes Lied'); tap('Freie Musik im Internet suchen'); time.sleep(1); tap('Drum and Bass'); shows('Nachtlauf', 60); clear(); pace[0] = 1.0
for song in ('Freiflug', 'Nachtlauf', 'Stueck 1-0', 'Stueck 1-1'): tap_start(song); tap('In die Sammlung')
print('  ', [t for t, b in screen() if '↓' in t]); check('Mehrere laden zugleich', logged('Sammlung: Nachtlauf', 10) and not any('Sammlung: Freiflug' in l for l in log())); photo('33-parallel'); tap('Abbrechen'); time.sleep(1)
if 'Fertig' in text(): tap('Fertig')
mark = [t for t, b in screen() if 'Soundsammlung' in t]; print('   Oben', mark); photo('33-oben'); tap('Soundsammlung'); time.sleep(1); print('   Schlange', [t for t, b in screen() if 'lädt, ' in t or 'wartet' in t or 'Warteschlange' in t]); photo('33-schlange'); layout()
check('Warteschlange wird leer', logged('Warteschlange leer, 0 gescheitert', 200) and all(logged('Sammlung: ' + s, 5) for s in ('Freiflug', 'Nachtlauf', 'Stueck 1-0', 'Stueck 1-1')) and shows('5 Sounds, zum Anhören antippen')); check('Oben wieder leer', bool(mark) and '↓' in mark[0])
for song in ('Freiflug', 'Nachtlauf', 'Stueck 1-0', 'Stueck 1-1'): tap('Mehr zu ' + song); tap('Löschen'); time.sleep(1); tap('Löschen'); time.sleep(1)
tap('Schliessen'); time.sleep(2)
shell('setprop', 'debug.gyrocut.musik', '""'); before = len(asked)
tap('Soundsammlung'); check('Sammlung zeigt den Fund', shows('1 Sound, zum Anhören antippen') and shows('Vorbeizug')); clear()
tap('Aus Dateien'); choose('lied.m4a'); check('Datei in der Sammlung', logged('Sammlung: 1 Dateien', 60) and shows('2 Sounds, zum Anhören antippen') and 'lied' in text()); photo('33-sammlung'); layout(); tap('Schliessen')
# In einem anderen Projekt steht sie auch bereit
tap_start([t for t, b in screen() if t.endswith('▾')][0]); tap('Neues Projekt'); tap('Übernehmen'); time.sleep(2); tap('Soundsammlung'); check('Sammlung ohne Film', shows('2 Sounds, zum Anhören antippen')); photo('33-leer'); layout(); tap('Schliessen'); time.sleep(1); tap('Videos auswählen'); choose('wackel.mp4'); shows('Format des Films', 60); tap('Übernehmen'); shows('Video dazu', 60); takeover(hard=False)
tap('Gestalten'); time.sleep(3); tap_tool('Ton dazu'); tap('Aus der Soundsammlung'); time.sleep(1); clear(); tap_start('Vorbeizug'); check('Aus der Sammlung zu hoeren', logged('Vorhoeren laeuft', 30)); photo('33-waehlen'); tap('Verwenden'); time.sleep(5); photo('33-verwendet'); layout()
tap('Export'); time.sleep(2); tap_tool('Musiknachweis'); check('Nachweis auch fuer Geraeusche', shows('Geräusch: „Vorbeizug“ von Anna Beispiel')); tap('Schliessen'); check('Ohne Internet benutzt', len(asked) == before)
r = export('sammlung', nachweis='Geräusch: „Vorbeizug“ von Anna Beispiel, https://example.org/lied, Lizenz: CC BY 4.0')
if r: check('Geraeusch ist zu hoeren', r[3] > -60)
# Die echten Naturaufnahmen kommen vom National Park Service; dort darf einmal etwas fehlen, aber nicht viel
tap('Schnitt'); time.sleep(2); tap('Soundsammlung'); tap('Echte Naturgeräusche holen'); time.sleep(2); photo('34-natur'); layout(); clear(); tap('Laden'); time.sleep(3); photo('34-schlange'); layout(); logged('Warteschlange leer', 420)
got = [(24 - int(m[1]), 24) for m in (re.search(r'Warteschlange leer, (\d+) gescheitert', l) for l in log()) if m]; print('   Natur', got, [l.split('videoschnitt: ')[1][:200] for l in log() if ' W videoschnitt: Sammlung' in l])
check('Naturaufnahmen geladen', bool(got) and got[0][0] >= got[0][1] - 3); time.sleep(3); photo('34-geladen'); layout(); tap('Geräusche'); time.sleep(1); print('  ', [t for t, b in screen()][:30])
clear(); tap_start('Bach im Wald'); check('Naturaufnahme zu hoeren', logged('Vorhoeren laeuft', 30)); tap('Schliessen')
# Stumme Aufnahme: kein Ton zum Abloesen. Danach Rueckgaengig und Wiederholen, und ein Text hinter dem neuen Filmende rueckt herein
films = lambda: (re.search(r' / (\d+:\d\d,\d)', text()) or ['', ''])[1]
tap_start([t for t, b in screen() if t.endswith('▾')][0]); tap('Neues Projekt'); tap('Übernehmen'); time.sleep(2); tap('Videos auswählen'); choose('flug-zwei.mp4'); shows('Format des Films', 60); tap('Übernehmen'); shows('Video dazu', 60); takeover(hard=False)
check('Von Hand ohne Rueckfrage', shows('/ 0:12,0') and 'In den Schnitt' not in text()); check('Nichts zu wiederholen', 'Wiederholen' not in text())
tap('Gestalten'); time.sleep(2); clip_tap(); clear(); tap_tool('Ton ablösen'); check('Stummes wird erkannt', logged('Kein Ton zum Abloesen', 20) and 'Teilen' not in text()); deselect()
pull(900); pull(900); pull(900); tap_tool('Text dazu'); shell('input', 'text', 'Ende'); time.sleep(1); tap('Übernehmen'); time.sleep(3); tap('Fertig'); deselect(); late = where()
tap('Schnitt'); time.sleep(2); [pull(-900) for _ in range(5)]; pull(300); cut_at = where(); clip_tap(-20); tap_tool('Teilen'); time.sleep(3); tap_tool('Löschen'); time.sleep(3); short = films(); print('   Text bei', late, 'geteilt bei', cut_at, 'Film jetzt', short)
tap('Rückgängig'); time.sleep(3); back = films(); check('Rueckgaengig', back.startswith('0:12') and shows('Wiederholen')); tap('Wiederholen'); time.sleep(3); check('Wiederholen', films() == short and short != back and 'Wiederholen' not in text()); photo('37-wiederholt'); layout()
tap('Gestalten'); time.sleep(2); [pull(900) for _ in range(3)]; x1, y1, x2, y2 = timeline(); shell('input', 'tap', str((x1 + x2) // 2 - 15), str(y1 + int((y2 - y1) * 0.8))); time.sleep(2); check('Spaeter Text bleibt erreichbar', late > cut_at + 1 and shows('Bearbeiten', 8)); photo('37-text'); deselect()
tap('Schnitt'); time.sleep(2); [pull(-900) for _ in range(2)]; pull(140); clip_tap(-20); tap_tool('Teilen'); time.sleep(3); clip_tap(-25); time.sleep(1); clear(); tap_tool('Löschen'); check('Text wandert mit seiner Szene', logged('Mitgewandert 1', 20)); print('   Film danach', films()); photo('37-gewandert')
# Aufgeklapptes Geraet, hochkant und quer: Das Vollbild nimmt den ganzen Bildschirm ein, auch fuer hohe Filme auf quer gehaltenem Geraet
tap('Export'); time.sleep(2); tap_tool('Format'); tap('Hoch 9:16'); tap('Übernehmen'); time.sleep(4)
shell('wm', 'size', '1812x2176'); time.sleep(6); photo('38-aufgeklappt'); layout(); shell('settings', 'put', 'system', 'accelerometer_rotation', '0'); shell('wm', 'set-ignore-orientation-request', 'true'); tap('Vollbild'); time.sleep(4); boxes = []
if 'Got it' in text(): tap('Got it')
for turn in ('0', '1'): shell('settings', 'put', 'system', 'user_rotation', turn); time.sleep(5); boxes.append(([b for t, b in screen() if t == 'Bild'] or [[0] * 4])[0]); photo('38-gross-' + turn)
print('   Aufgeklappt', boxes); check('Vollbild aufgeklappt', boxes[0] == [0, 0, 1812, 2176] and boxes[1] == [0, 0, 2176, 1812])
shell('settings', 'put', 'system', 'user_rotation', '0'); time.sleep(3)
if 'Vollbild beenden' not in text(): shell('input', 'tap', '900', '500'); time.sleep(1)
tap('Vollbild beenden'); shell('wm', 'set-ignore-orientation-request', 'false'); shell('wm', 'size', 'reset'); time.sleep(6)
# Erschuetterungen: dieselbe Aufnahme, aber von 3,0 bis 3,3 s ruettelt es in den Lagedaten heftig
import math, struct
data = bytearray(open('ci/wackel.mp4', 'rb').read()); spots = []
for m in re.finditer(rb'\x0d(....)\x15(....)\x1d(....)\x25(....)', bytes(data), re.S):
    q = [struct.unpack('<f', g)[0] for g in m.groups()]
    if abs(sum(v * v for v in q) - 1) < 0.01: spots.append((m.start(), q))
print('   Lagedaten', len(spots)); rate = len(spots) / 6
for i, (at, (w, x, y, z)) in enumerate(spots):
    if 3.0 <= i / rate < 3.3:
        half = math.radians(3 * math.sin((i / rate - 3) * 2 * math.pi * 25)) / 2; c, s = math.cos(half), math.sin(half)
        for k, v in enumerate((w * c - x * s, x * c + w * s, y * c + z * s, z * c - y * s)): struct.pack_into('<f', data, at + 1 + 5 * k, v)
open('ci/stoss.mp4', 'wb').write(data)
adb('push', 'ci/stoss.mp4', '/sdcard/Download/stoss.mp4', timeout=120); shell('am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', 'file:///sdcard/Download/stoss.mp4'); shell('content', 'call', '--uri', 'content://media', '--method', 'scan_volume', '--arg', 'external_primary'); time.sleep(3)
tap_start([t for t, b in screen() if t.endswith('▾')][0]); tap('Neues Projekt'); tap('Übernehmen'); time.sleep(2); clear(); tap('Videos auswählen'); choose('stoss.mp4'); shows('Format des Films', 60); tap('Übernehmen'); check('Erschuetterung erkannt', shows('Video dazu', 60) and logged('Erschuetterungen in stoss.mp4: 1 ', 60) and shows('zeigen starke Erschütterungen'))
got = re.search(r': 1 (\d+)-(\d+)/(\d+)', [l for l in log() if 'Erschuetterungen in' in l][-1]); print('   Bereich', got and got.groups()); check('An der richtigen Stelle', bool(got) and abs(int(got[1]) - 3000) <= 100 and abs(int(got[2]) - 3300) <= 100)
tap_tool('Nächste Erschütterung'); time.sleep(2); print('   Gesprungen nach', where()); check('Sprung zur Erschuetterung', abs(where() - 3) < 0.2); photo('39-erschuettert'); layout()
def orange():
    raw = subprocess.run(['adb', 'exec-out', 'screencap'], capture_output=True, timeout=60).stdout; w = int.from_bytes(raw[:4], 'little'); x1, y1, x2, y2 = timeline()
    return sum(1 for y in range(y1, y2, 2) for x in range(0, w, 2) if raw[16 + 4 * (y * w + x)] > 240 and 60 < raw[17 + 4 * (y * w + x)] < 170 and raw[18 + 4 * (y * w + x)] < 75)
seen = orange(); print('   Zacken', seen); check('Zacken sichtbar', seen > 20)
x1, y1, x2, y2 = timeline(); clear(); shell('input', 'tap', str((x1 + x2) // 2 + 25), str(y1 + 170)); time.sleep(2); check('Antippen sperrt die Stelle', logged('Erschuetterung gesperrt', 15) and shows('Markierung löschen') and shows('Muss rein')); photo('39-gesperrt'); layout()
tap('Rückgängig'); time.sleep(3); clear(); tap_tool('Erschütterungen sperren'); check('Alle gesperrt', logged('Erschuetterungen gesperrt 1', 15)); photo('39-alle'); takeover(hard=False); print('   Film ohne Erschuetterung', films()); check('Erschuetterung ist nicht im Film', films() == '0:05,1'); photo('39-schnitt')
# Ein vorhandenes Projekt ueberschreiben, auch wenn es gerade offen ist
for again in (False, True):
    tap_start([t for t, b in screen() if t.endswith('▾')][0]); tap('Neues Projekt'); [(shell('input', 'text', c), time.sleep(0.4)) for c in 'Weg']; time.sleep(1); tap('Übernehmen'); time.sleep(2)
    if again: check('Name vergeben', shows('„Weg“ gibt es schon')); tap('Überschreiben'); time.sleep(2)
check('Neues Projekt offen', shows('Weg ▾') and shows('Videos auswählen')); tap('Weg ▾'); time.sleep(1); layout(); print('  ', [t for t, b in screen() if 'Mehr zu' in t]); check('Nur noch eines', sum('Mehr zu Weg' in t for t, b in screen()) == 1); tap('Mehr zu Weg'); tap('Löschen'); time.sleep(1); tap('Projekt löschen'); time.sleep(3)
shell('settings', 'put', 'system', 'accelerometer_rotation', '0'); shell('settings', 'put', 'system', 'user_rotation', '1'); time.sleep(5); photo('13-quer'); layout()
