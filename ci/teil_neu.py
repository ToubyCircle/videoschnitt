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
# Erschuetterungen: dieselbe Aufnahme, aber von 1,0 bis 1,3 und von 3,0 bis 3,3 s ruettelt es in den Lagedaten heftig
import math, struct
data = bytearray(open('ci/wackel.mp4', 'rb').read()); spots = []
for m in re.finditer(rb'\x0d(....)\x15(....)\x1d(....)\x25(....)', bytes(data), re.S):
    q = [struct.unpack('<f', g)[0] for g in m.groups()]
    if abs(sum(v * v for v in q) - 1) < 0.01: spots.append((m.start(), q))
print('   Lagedaten', len(spots)); rate = len(spots) / 6
for i, (at, (w, x, y, z)) in enumerate(spots):
    if 3.0 <= i / rate < 3.3 or 1.0 <= i / rate < 1.3:
        half = math.radians(3 * math.sin((i / rate % 1) * 2 * math.pi * 25)) / 2; c, s = math.cos(half), math.sin(half)
        for k, v in enumerate((w * c - x * s, x * c + w * s, y * c + z * s, z * c - y * s)): struct.pack_into('<f', data, at + 1 + 5 * k, v)
open('ci/stoss.mp4', 'wb').write(data)
adb('push', 'ci/stoss.mp4', '/sdcard/Download/stoss.mp4', timeout=120); shell('am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', 'file:///sdcard/Download/stoss.mp4'); shell('content', 'call', '--uri', 'content://media', '--method', 'scan_volume', '--arg', 'external_primary'); time.sleep(3)
tap_start([t for t, b in screen() if t.endswith('▾')][0]); tap('Neues Projekt'); tap('Übernehmen'); time.sleep(2); clear(); tap('Videos auswählen'); choose('stoss.mp4'); shows('Format des Films', 60); tap('Übernehmen'); check('Erschuetterung erkannt', shows('Video dazu', 60) and logged('Erschuetterungen in stoss.mp4: 2 ', 60) and shows('zeigen starke Erschütterungen'))
got = re.search(r': 2 \d+-\d+/\d+ (\d+)-(\d+)/(\d+)', [l for l in log() if 'Erschuetterungen in' in l][-1]); print('   Bereich', got and got.groups()); check('An der richtigen Stelle', bool(got) and abs(int(got[1]) - 3000) <= 100 and abs(int(got[2]) - 3300) <= 100)
tap_tool('Erschütterungen'); time.sleep(2); print('   Gesprungen nach', where()); check('Sprung zur Erschuetterung', abs(where() - 1) < 0.2 and shows('Erschütterung 1 von 2')); photo('39-erschuettert'); layout()
tap_tool('Nächste'); time.sleep(2); there = where(); tap_tool('Vorige'); time.sleep(2); back = where(); tap_tool('Vorige'); time.sleep(2); print('   Naechste', there, 'vorige', back, 'letzte', where()); check('Vor und zurueck', abs(there - 3) < 0.2 and abs(back - 1) < 0.2 and abs(where() - 3) < 0.2 and shows('Erschütterung 2 von 2'))
def orange():
    raw = subprocess.run(['adb', 'exec-out', 'screencap'], capture_output=True, timeout=60).stdout; w = int.from_bytes(raw[:4], 'little'); x1, y1, x2, y2 = timeline()
    return sum(1 for y in range(y1, y2, 2) for x in range(0, w, 2) if raw[16 + 4 * (y * w + x)] > 240 and 60 < raw[17 + 4 * (y * w + x)] < 170 and raw[18 + 4 * (y * w + x)] < 75)
seen = orange(); print('   Zacken', seen); check('Zacken sichtbar', seen > 20)
clear(); tap_tool('Diese sperren'); check('Taste sperrt die gewaehlte', logged('Erschuetterung gesperrt', 15) and shows('Sie ist gesperrt')); photo('39-gesperrt'); layout(); tap_tool('Sperre ändern'); check('Sperre laesst sich aendern', shows('Markierung löschen') and shows('Muss rein')); deselect()
tap_tool('Erschütterungen'); time.sleep(2); tap_tool('Vorige'); time.sleep(2); check('Andere ist noch frei', abs(where() - 1) < 0.2 and shows('nicht gesperrt')); tap_tool('Beenden'); time.sleep(1)
x1, y1, x2, y2 = timeline(); clear(); shell('input', 'tap', str((x1 + x2) // 2 + 25), str(y1 + 170)); check('Antippen waehlt nur aus', logged('Erschuetterung gewaehlt 1 von 2', 15) and shows('nicht gesperrt')); photo('39-gewaehlt')
clear(); tap_tool('Alle sperren'); check('Alle gesperrt', logged('Erschuetterungen gesperrt 1', 15)); photo('39-alle'); tap_tool('Beenden'); takeover(hard=False); print('   Film ohne Erschuetterungen', films()); check('Erschuetterungen nicht im Film', films() in ('0:04,1', '0:04,2', '0:04,3')); photo('39-schnitt')
# Schnittstellen im Lied selbst markieren: nur dort wird geschnitten, auf Wunsch auch dazwischen
tap_start([t for t, b in screen() if t.endswith('▾')][0]); tap('Neues Projekt'); tap('Übernehmen'); time.sleep(2); tap('Videos auswählen'); choose('flug-eins.mp4'); shows('Format des Films', 60); tap('Übernehmen'); shows('Video dazu', 60); time.sleep(2); tap('Weiter zum Schnitt'); tap('Automatisch'); time.sleep(1)
clear(); tap('Eigene Datei'); choose('lied.m4a'); check('Takt fuer Schnittstellen', logged('Takt 1', 120) and shows('Länge höchstens', 20)); photo('40-dialog'); layout()
tap('Schnittstellen im Lied'); time.sleep(2); photo('40-leer'); clear(); tap('Anhören'); time.sleep(3); tap('Hier schneiden'); tap('Pause'); check('Beim Anhoeren mittippen', shows('1 Schnittstelle, gewählt')); tap('Alle löschen')
slide('Stelle im ganzen Lied', 0.01)
for _ in range(3):
    w = [b for t, b in screen() if t == 'Lied als Kurve'][0]; shell('input', 'tap', str((w[0] + w[2]) // 2 + 350), str((w[1] + w[3]) // 2)); time.sleep(1); tap('Hier schneiden')
photo('40-drei'); layout(); clear(); tap('Übernehmen'); spots = [int(v) for v in re.findall(r'\d+', [l for l in log() if 'Schnittstellen[' in l][-1].split('Schnittstellen')[1])] if logged('Schnittstellen[', 15) else []; print('   Stellen', spots); check('Drei Stellen gesetzt', len(spots) == 3 and shows('3 Stellen markiert') and shows('Dazwischen darf die App selbst schneiden')); photo('40-gewaehlt'); layout()
def joints():
    d = [int(v) for v in [l for l in log() if 'Laengen ' in l][-1].split('Laengen ')[1].split()]; at = int(re.search(r'Liedbeginn (\d+)', [l for l in log() if 'Liedbeginn ' in l][-1])[1]); out = []
    for v in d: at += v; out.append(at)
    return out
tap('Schneiden'); logged('Stellen ', 120); ends = joints(); told = [l.split('videoschnitt: ')[1] for l in log() if 'Schnittstellen ' in l]; print('   Schnitte bei', ends, told); check('Schnitte genau an den Stellen', all(min(abs(e - s) for e in ends) <= 3 for s in spots) and any('Schnittstellen 3 von 3, weitere 0' in t for t in told)); time.sleep(4); photo('40-film')
tap_tool('Zum Takt schneiden'); tap('Dazwischen darf die App selbst schneiden'); clear(); tap('Schneiden'); logged('Stellen ', 120); more = joints(); told = [l.split('videoschnitt: ')[1] for l in log() if 'Schnittstellen ' in l]; print('   Mit eigenen', more, told); check('Dazwischen auch Schnitte', len(more) > len(ends) and all(min(abs(e - s) for e in more) <= 3 for s in spots)); time.sleep(4)
# Stabilisierung: einmal gerechnet, gilt sie fuer Aufnahmen und Schnitt und auch nach einem Neustart
tap_start([t for t, b in screen() if t.endswith('▾')][0]); tap('Neues Projekt'); tap('Übernehmen'); time.sleep(2); clear(); tap('Videos auswählen'); choose('wackel.mp4'); shows('Format des Films', 60); tap('Übernehmen'); shows('Video dazu', 60); logged('Vorschau bereit', 60); time.sleep(4); clear()
takeover(hard=False); time.sleep(4); tap('Aufnahmen'); time.sleep(4); tap('Schnitt'); time.sleep(4); again = [l for l in log() if 'Stabilisierung wackel' in l]; print('   Beim Wechseln', again); check('Wechseln rechnet nichts neu', not again and logged('Vorschau bereit', 20))
shell('am', 'force-stop', APP); time.sleep(1); clear(); shell('am', 'start', '-W', '-n', APP + '/.MainActivity'); logged('Vorschau bereit', 60); again = [l.split('videoschnitt: ')[1] for l in log() if 'Stabilisierung wackel' in l]; print('   Nach dem Neustart', again); check('Neustart nimmt das Aufbewahrte', len(again) == 1 and 'aus der Ablage' in again[0])
# Uebergang am Ende einer Aufnahme: Danach kommt kein Bild mehr, das alte darf trotzdem nicht stehen bleiben
tap_start([t for t, b in screen() if t.endswith('▾')][0]); tap('Neues Projekt'); tap('Übernehmen'); time.sleep(2); tap('Videos auswählen'); choose('flug-zwei.mp4'); shows('Format des Films', 60); tap('Übernehmen'); shows('Video dazu', 60); time.sleep(2); tap('Video dazu'); choose('flug-eins.mp4'); check('Zweite Aufnahme dabei', shows('/ 0:32,0', 60)); takeover(hard=False); tap('Gestalten'); time.sleep(3)
for _ in range(60):
    if where() > 12.4: break
    pull(250)
print('   Im zweiten Clip bei', where()); clip_tap(); time.sleep(1); clear(); tap_tool('Übergang'); time.sleep(3)
for _ in range(12):
    if [1 for t, b in screen() if t.startswith('Zerfliessen') and b[3] < 2150]: break
    shell('input', 'swipe', '100', '2100', '100', '1800', '500'); time.sleep(1)
tap_tile('Zerfliessen'); check('Zerfliessen gewaehlt', shows('Nochmals abspielen')); time.sleep(6); print('   Vorschau', [l.split('videoschnitt: ')[1] for l in log() if 'Nachlauf' in l]); photo('41-zerfliessen'); tap('Fertig'); deselect()
r = export('fluss'); tails = [l.split('videoschnitt: ')[1] for l in log() if 'Nachlauf' in l]; print('   Export', r, tails)
import numpy as np
def frame(path, sec): return np.frombuffer(subprocess.run(['ffmpeg', '-v', 'error', '-ss', f'{sec:.3f}', '-i', path, '-frames:v', '1', '-vf', 'scale=160:90', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-'], capture_output=True).stdout, np.uint8).astype(float)
if r:
    got, real = float(np.abs(frame('fluss.mp4', 12.03) - frame('fluss.mp4', 12.13)).mean()), float(np.abs(frame('ci/flug-zwei.mp4', 11.93) - frame('ci/flug-zwei.mp4', 11.87)).mean())
    print('   Bewegung des alten Bildes', round(got, 1), 'im Original', round(real, 1)); check('Altes Bild steht nicht', got > 0.5 * real and real > 1 and any('zurueck 3' in l for l in tails))
