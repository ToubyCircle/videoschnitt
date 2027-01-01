# Verwackelte Aufnahme mit Lagedaten wie von der O4
def shake(path):
    """Mittlere Verschiebung von Bild zu Bild in Bildpunkten bei 640 Breite und mittlere Drehung in Grad."""
    import cv2, numpy as np
    v, last, moves, turns = cv2.VideoCapture(path), None, [], []
    while True:
        ok, img = v.read()
        if not ok: break
        g = cv2.cvtColor(cv2.resize(img, (640, 360)), cv2.COLOR_BGR2GRAY)
        if last is not None:
            p = cv2.goodFeaturesToTrack(last, 200, 0.01, 12)
            q, st, _ = cv2.calcOpticalFlowPyrLK(last, g, p, None)
            m, _ = cv2.estimateAffinePartial2D(p[st == 1], q[st == 1])
            c = m @ np.array([320, 180, 1]) - np.array([320, 180])
            moves.append(float(np.hypot(*c))); turns.append(abs(float(np.degrees(np.arctan2(m[1, 0], m[0, 0])))))
        last = g
    return sum(moves) / len(moves), sum(turns) / len(turns)

# Ein erstes Projekt, zu dem spaeter zurueckgewechselt wird
tap('Videos auswählen'); choose('flug-eins.mp4'); shows('Format des Films', 60); tap('Übernehmen'); check('Erstes Projekt', shows('/ 0:20,0', 30)); film_now = '0:20,0'
before_name = [t for t, b in screen() if t.endswith('▾')][0]
tap_start(before_name); layout(); tap('Neues Projekt')
for c in 'Test': shell('input', 'text', c); time.sleep(0.4)
time.sleep(1); tap('Übernehmen')
check('Neues Projekt', shows('Test ▾') and shows('Videos auswählen')); clear()
tap('Videos auswählen'); choose('wackel.mp4'); shows('Format des Films', 60); tap('Übernehmen')
check('Aufnahme da', shows('Video dazu', 60)); clip_tap(); photo('14-herkunft'); check('Kameraangabe', shows('DJI O4: von der Kamera nicht stabilisiert')); deselect(); takeover(); tap('Gestalten'); check('Lagedaten gefunden', logged('Stabilisierung wackel.mp4: DJI O4', 60)); check('Vorschau stabilisiert', logged('Vorschau bereit', 60)); photo('14-stabil')
line = [b for t, b in screen() if t == 'Zeitleiste'][0]
shell('input', 'tap', str((line[0] + line[2]) // 2 + 60), str(line[1] + (line[3] - line[1]) * 45 // 112)); time.sleep(2)
tap_tool('Stabilisieren'); time.sleep(2); photo('15-stabil'); layout(); check('Einstellungen', shows('DJI O4, Bewegungsdaten gefunden'))
winding('bei offenen Einstellungen'); enlarge('Einstellungen', 'DJI O4, Bewegungsdaten gefunden')
plain = frame_line()
clear(); tap('Abgeschnittenen Rand zeigen'); check('Uebersicht geladen', logged('Vorschau bereit', 60)); time.sleep(2); photo('15-uebersicht')
check('Bildausschnitt eingezeichnet', frame_line() > plain + 200)
tap('Abgeschnittenen Rand zeigen'); time.sleep(2)
box = [b for t, b in screen() if t.startswith('Abgeschnittenen')]
shell('input', 'swipe', '500', '2150', '500', '1950', '600'); time.sleep(1); layout(); photo('15-regler')
shell('input', 'swipe', '500', '1950', '500', '2250', '300'); time.sleep(1)
tap('Objektiv: laut Kamera'); time.sleep(2); photo('16-objektive')
check('Objektivliste', shows('Flywoo O4 Wide')); tap('Abbrechen'); tap('Fertig'); time.sleep(3)
r = export('ruhig')
if r:
    before, after = shake('ci/wackel.mp4'), shake('ruhig.mp4')
    print('   Verschiebung und Drehung je Bild vorher', before, 'nachher', after)
    check('Bild steht ruhig', after[0] < 0.15 * before[0] and after[1] < 0.15 * before[1])

# Bei den Aufnahmen ist immer das ganze Kamerabild zu sehen, auch beim Setzen der Punkte
def point(fx, fy):
    b = [b for t, b in screen() if t == 'Bild'][0]; w = b[2] - b[0]; h = min(b[3] - b[1], w * 9 / 16); clear()
    shell('input', 'tap', str(int(b[0] + w * fx)), str(int((b[1] + b[3]) / 2 + h * (fy - 0.5))))
    good = logged('Punkt verfolgt', 120); time.sleep(3)
    lines = [l.split('videoschnitt: ')[1] for l in log() if 'Punkt' in l]; print('  ', lines, flush=True)
    set_at = [re.findall(r'[\d.]+', l) for l in lines if 'gesetzt' in l]
    return good, [float(v) for v in set_at[0]] if set_at else None
tap('Aufnahmen'); time.sleep(4); photo('21-rand'); check('Rand bei den Aufnahmen', frame_line() > 200)
tap_tool('Format'); tap('Hoch 9:16'); clear(); tap('Übernehmen'); check('Hochformat', logged('Vorschau bereit', 60)); time.sleep(2); photo('21-rand-hoch'); check('Rand im Hochformat', frame_line() > 200)
clip_tap(); tap_tool('Punkt festhalten'); time.sleep(1); check('Rand beim Festhalten', frame_line() > 200)
outside, at = point(0.2, 0.5); photo('21-rand-punkt'); check('Punkt ausserhalb des Ausschnitts', outside and at[1] < 0.3 and 0.35 < at[2] < 0.65); check('Rand mit Punkt', frame_line() > 200)
clear(); tap_tool('Punkt löschen'); time.sleep(3); tap_tool('Beenden'); deselect()
tap_tool('Format'); tap('Quer 16:9'); tap('Übernehmen'); time.sleep(4)

# Zwei Punkte an verschiedenen Stellen festhalten
tap('Gestalten'); time.sleep(2)
for _ in range(6): pull(-900)
clip_tap(); tap_tool('Punkt festhalten'); time.sleep(1); photo('20-punkt'); layout(); check('Punktmodus', shows('tippe im Bild auf den Punkt') and shows('Beenden')); enlarge('Punkte', 'Beenden')
one, first = point(0.62, 0.4); photo('20-punkt-eins'); layout(); check('Erster Punkt verfolgt', one)
clear(); tap_tool('Zur Bildmitte'); check('In die Mitte', shows('Am Ort halten', 30)); time.sleep(3); photo('20-punkt-mitte')
pull(500); two, second = point(0.36, 0.58); photo('20-punkt-zwei'); layout(); check('Zweiter Punkt verfolgt', two and second[0] > first[0] + 300)
check('Zwischen Punkten springen', shows('Voriger Punkt')); tap_tool('Voriger Punkt'); time.sleep(2); check('Zurueck beim ersten', shows('Nächster Punkt')); tap_tool('Nächster Punkt'); time.sleep(2)
tap_tool('Sanft oder abrupt'); bar = [b for t, b in screen() if t == 'Schwenk'][0]; y = str((bar[1] + bar[3]) // 2); shell('input', 'swipe', str((bar[0] + bar[2]) // 2), y, str(bar[0] + 5), y, '900'); time.sleep(1); check('Schwenk einstellbar', shows('Springt sofort zum Punkt')); layout(); photo('25-schwenk'); clear(); tap('Übernehmen'); check('Schwenk berechnet', logged('Vorschau bereit', 90)); time.sleep(2); tap_tool('Beenden')
r = export('punkt')
if r:
    import cv2, numpy as np
    def picture(path, sec):
        v = cv2.VideoCapture(path); v.set(cv2.CAP_PROP_POS_MSEC, sec * 1000); return cv2.cvtColor(v.read()[1], cv2.COLOR_BGR2GRAY)
    def found(p, sec):
        src = picture('ci/wackel.mp4', p[0] / 1000); h, w = src.shape; x, y = int(p[1] * w), int(p[2] * h); cut = src[max(0, y - 60):y + 60, max(0, x - 60):x + 60]; out = picture('punkt.mp4', sec); best = (-1,)
        for k in np.arange(0.9, 2.6, 0.1):
            q = cv2.resize(cut, None, fx=k, fy=k); _, v, _, at = cv2.minMaxLoc(cv2.matchTemplate(out, q, cv2.TM_CCOEFF_NORMED))
            if v > best[0]: best = (round(v, 2), round(at[0] + (x - max(0, x - 60)) * k - out.shape[1] / 2), round(at[1] + (y - max(0, y - 60)) * k - out.shape[0] / 2))
        return best
    t2 = second[0] / 1000
    a, b = [found(first, s) for s in (0.4, t2 * 0.5, t2 - 0.1)], [found(second, s) for s in (t2 + 0.15, t2 + 0.8, t2 + 1)]
    print('   Punkt 1 neben der Bildmitte', a, 'Punkt 2', b)
    check('Punkte stehen in der Bildmitte', all(m[0] > 0.6 and abs(m[1]) < 30 and abs(m[2]) < 30 for m in a + b))
tap('Gestalten'); time.sleep(2); clip_tap(); tap_tool('Punkt festhalten')
# Festhalten auf Zeit: Dauer einstellen und an spaeterer Stelle loslassen
tap_tool('Dauer'); check('Dauer ohne Ende', shows('Bis zum nächsten Punkt oder Clipende')); bar = [b for t, b in screen() if t == 'Haltedauer'][0]; y = str((bar[1] + bar[3]) // 2)
shell('input', 'swipe', str((bar[0] + bar[2]) // 2), y, str(bar[0] + (bar[2] - bar[0]) // 3), y, '900'); time.sleep(1); held = [t for t, b in screen() if t.startswith('Festhalten: ')]; print('  ', held); layout(); photo('28-dauer'); clear(); tap('Übernehmen')
check('Dauer uebernommen', bool(held) and logged('Vorschau bereit', 90)); tap_tool('Dauer'); check('Dauer bleibt', bool(held) and shows(held[0])); tap('Abbrechen')
tap_tool('Nächster Punkt'); time.sleep(2); check('Ende des Punkts erreichbar', shows('Ende löschen') and shows('Sanft oder abrupt')); photo('28-ende'); tap_tool('Ende löschen'); time.sleep(4)
clear(); tap_tool('Hier loslassen'); check('Hier losgelassen', logged('Vorschau bereit', 90) and shows('Ende löschen')); photo('28-los'); tap_tool('Ende löschen'); time.sleep(4); tap_tool('Voriger Punkt') if 'Voriger Punkt' in text() else None; time.sleep(2)
tap_tool('Punkt löschen'); time.sleep(3); tap_tool('Voriger Punkt'); time.sleep(2); tap_tool('Punkt löschen'); time.sleep(3); check('Punkte geloescht', 'Punkt löschen' not in text())
tap_tool('Beenden'); deselect()
for _ in range(6): pull(-900)
clear(); tap('Schnitt'); time.sleep(2); clip_tap(); tap_tool('Tempo'); tap('4×  schneller'); tap('Nur ein Stück ab der weissen Linie'); photo('17-tempo'); tap('Übernehmen')
check('Stueck beschleunigt', shows('/ 0:04,5')); time.sleep(3); photo('18-stueck')
r = export('teil')
if r:
    after = shake('teil.mp4')
    print('   Verschiebung und Drehung mit beschleunigtem Teil', after)
    check('Laenge mit beschleunigtem Teil', abs(r[0] - 4.5) < 0.3)
    check('Auch beschleunigt ruhig', after[0] < 0.2 * before[0])

tap_start('Test'); photo('19-projekte'); layout(); tap_start(before_name.replace(' ▾', ''))
time.sleep(3); tap('Aufnahmen'); check('Erstes Projekt wieder offen', shows('/ ' + film_now, 30)); check('Seine Vorschau', logged('Vorschau bereit', 60))
tap_start(before_name); tap_start('Test'); check('Zweites Projekt wieder offen', shows('/ 0:04,5', 30))
shell('am', 'force-stop', APP); clear()
shell('am', 'start', '-W', '-n', APP + '/.MainActivity')
check('Film nach Neustart noch da', shows('/ 0:04,5', 30)); check('Vorschau nach Neustart', logged('Vorschau bereit', 60))

# Versionen: anlegen, aendern, zurueck
tap_start('Test'); tap('Neue Version'); time.sleep(1); tap('Übernehmen'); check('Neue Version', shows('Test · Version 2 ▾'))
tap('Aufnahmen'); time.sleep(4); enlarge('Aufnahmen', 'Zeitleiste'); tap('Gestalten'); time.sleep(2); enlarge('Gestalten', 'Zeitleiste'); tap('Schnitt'); time.sleep(2); enlarge('Schnitt', 'Zeitleiste'); clip_tap(); tap_tool('Kopieren'); check('Version 2 geaendert', shows('/ 0:05,0', 30)); time.sleep(3)
tap_start('Test'); photo('33-projekt'); layout(); tap('Versionen'); photo('33-versionen'); layout(); tap_start('Version 1'); check('Version 1 unveraendert', shows('/ 0:04,5', 30) and shows('Test ▾'))
tap_start('Test'); tap('Versionen'); tap_start('Version 2'); check('Version 2 wieder da', shows('/ 0:05,0', 30) and shows('Version 2 ▾'))
# Als Datei speichern, App und Original loeschen, wieder oeffnen
clear(); tap_start('Test'); tap('Als Datei speichern'); check('Groesse der Datei', shows('alle 2 Versionen und eine Aufnahme', 30)); photo('33-datei'); tap('Speicherort wählen'); time.sleep(4); photo('33-ort')
if 'Test.gyrocut' not in text(): print('   Auswahl', text()[:600])
tap('Save'); check('Projektdatei geschrieben', logged('Projektdatei geschrieben', 60)); print('  ', [l for l in log() if 'Projektdatei' in l])
print(shell('find', '/sdcard', '-name', '*.gyrocut', '-size', '+100k'), shell('ls', '-l', '/sdcard/Download'))
shell('pm', 'clear', APP); shell('rm', '/sdcard/Download/wackel.mp4'); shell('pm', 'grant', APP, 'android.permission.POST_NOTIFICATIONS'); clear()
shell('am', 'start', '-W', '-n', APP + '/.MainActivity'); time.sleep(4)
if not shell('pidof', APP).strip(): shell('am', 'start', '-W', '-n', APP + '/.MainActivity') # Android raeumt nach dem Loeschen manchmal auch den frischen Start mit ab
check('App ist leer', shows('Videos auswählen', 30))
start = [t for t, b in screen() if t.endswith('▾')][0]; tap(start); tap('Datei öffnen'); choose('Test.gyrocut')
check('Projektdatei geoeffnet', logged('Projektdatei geoeffnet, 1 Dateien kopiert, 2 Versionen', 60)); check('Projekt aus der Datei', shows('Test · Version 2 ▾', 30)); photo('33-geoeffnet')
tap('Schnitt'); check('Schnitt aus der Datei', shows('/ 0:05,0', 30)); check('Vorschau aus der Datei', logged('Vorschau bereit', 120)); check('Alle Dateien da', 'gelöscht oder verschoben' not in text())
tap_start('Test'); tap('Versionen'); tap_start('Version 1'); check('Version 1 aus der Datei', shows('/ 0:04,5', 30)); time.sleep(4)

# Galerie: mehrere Videos auf einmal, mit Vorschaubildern
pull(500); time.sleep(1); place = where(); print('   Stelle', place)
for n, (src, day) in {'spaet': ('flug-zwei', '02'), 'frueh': ('wackel', '01')}.items(): # die Galerie zeigt das spaetere zuerst
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', f'ci/{src}.mp4', '-c', 'copy', '-metadata', f'creation_time=2030-01-{day}T10:00:00Z', f'ci/{n}.mp4'], check=True); adb('push', f'ci/{n}.mp4', f'/sdcard/Download/{n}.mp4', timeout=120)
tap_start('Test'); tap('Neues Projekt'); [(shell('input', 'text', c), time.sleep(0.4)) for c in 'test']; time.sleep(1); tap('Übernehmen'); check('Name schon vergeben', shows('„Test“ gibt es schon')); photo('35-vergeben'); layout(); tap('Name ändern'); check('Vorschlag mit Nummer', shows('(2)')); tap('Übernehmen'); check('Projekt mit Nummer', shows('(2) ▾')); shell('content', 'call', '--uri', 'content://media', '--method', 'scan_volume', '--arg', 'external_primary'); time.sleep(4)
tap('Videos auswählen'); photo('35-wege'); layout(); tap('Galerie'); time.sleep(8); photo('35-galerie'); layout()
found = [b for t, b in screen() if re.search(r'(?i)video|media', t) and 150 < b[2] - b[0] < 700 and b[3] - b[1] > 150][:2]; print('   Kacheln', found)
for b in found: shell('input', 'tap', str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); time.sleep(2)
photo('35-gewaehlt'); print('  ', text()[:900]); done = [t for t, b in screen() if re.match(r'(?i)(add|done)\b', t)]
if done: tap_start(done[0])
check('Zwei Videos aus der Galerie', shows('Format des Films', 60)); tap('Übernehmen'); check('Beide Videos da', logged('Aufnahmen gelesen: 2', 20) and shows('Video dazu')); photo('35-beide')
inserted = [l.split('eingefuegt ')[1].split() for l in log() if 'Nach Zeit eingefuegt' in l]; print('   Laengen der Reihe nach', inserted); check('Nach Aufnahmezeit eingefuegt', bool(inserted) and len(inserted[-1]) == 2 and int(inserted[-1][0]) < 11000 < int(inserted[-1][1]))
def row(): return [l.split('Reihenfolge ')[1].split() for l in log() if ': Reihenfolge ' in l][-1:]
clear(); tap_tool('Reihenfolge'); time.sleep(3); photo('35-ordnen'); layout(); tap([t for t, b in screen() if t.endswith(' nach unten')][0].split(' / ')[-1]); tap('Übernehmen'); time.sleep(3); turned = row()
clear(); tap_tool('Reihenfolge'); time.sleep(3); tap('Nach Aufnahmezeit'); time.sleep(3); tap('Übernehmen'); time.sleep(3); again = row(); print('   Vertauscht', turned, 'geordnet', again); check('Nach Aufnahmezeit geordnet', bool(turned) and bool(again) and again[0] == turned[0][::-1])
# Das offene Projekt loeschen: Das andere oeffnet sich an seiner eigenen Stelle, und seine Aufnahmen sind noch da
time.sleep(3); clear(); doomed = [t for t, b in screen() if t.endswith('▾')][0]; tap(doomed); time.sleep(1); tap('Mehr zu ' + doomed.replace(' ▾', '')); tap('Löschen'); time.sleep(1); photo('35-loeschen'); tap('Projekt löschen')
check('Zurueck im Projekt', shows('Test ▾')); check('Aufnahmen nach dem Loeschen noch da', logged('Vorschau bereit', 60) and 'gelöscht oder verschoben' not in text())
print('   Stelle nachher', where()); check('Eigene Stelle behalten', place > 0.3 and abs(where() - place) < 0.15); time.sleep(3)

# Schreibmaschine: die Buchstaben erscheinen nacheinander, und jeder ist im selben Moment zu hoeren (die Aufnahme selbst ist stumm)
tap('Gestalten'); time.sleep(2)
for _ in range(4): pull(-900)
tap_tool('Text dazu'); shell('input', 'text', 'Hallo%sdu'); time.sleep(1); tap('Übernehmen'); clear(); tap_start('Bewegung'); tap('Schreibmaschine')
check('Schreibmaschine einstellbar', shows('Tipptempo: 9 Anschläge pro Sekunde') and shows('Tippgeräusch: 80 %')); check('Tippen in der Vorschau', logged('Tippen ab 0 ms', 60)); photo('32-tippen'); layout(); time.sleep(6)
for _ in range(4):
    if 'Maschine: Büromaschine' in text(): break
    shell('input', 'swipe', '900', '2170', '900', '1970', '500'); time.sleep(1)
check('Maschine waehlbar', 'Maschine: Büromaschine' in text()); photo('32-maschine'); tap('Fertig')
r = export('tippen')
if r:
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', 'tippen.mp4', '-vf', 'fps=30,scale=640:360', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-'], capture_output=True).stdout
    white = (np.frombuffer(raw, np.uint8).reshape(-1, 360, 640, 3).min(3) > 235).sum((1, 2)).astype(float)
    tone = np.abs(np.frombuffer(subprocess.run(['ffmpeg', '-v', 'error', '-i', 'tippen.mp4', '-vn', '-ac', '1', '-ar', '48000', '-af', 'highpass=f=1500', '-f', 's16le', '-'], capture_output=True).stdout, '<i2').astype(float))
    level = tone[:len(tone) // 240 * 240].reshape(-1, 240).max(1) # je 5 ms
    full = white.max() - white.min(); steps = [i / 30 for i in range(1, len(white)) if white[i] - white[i - 1] > full / 7 / 4 and i < white.argmax() + 2]
    hits = [i / 200 for i in range(1, len(level)) if level[i] > 0.3 * level.max() and level[max(0, i - 6):i].max() < 0.6 * level[i]]
    apart = [min((s - h for h in hits), key=abs) for s in steps] if hits else []
    print('   Buchstaben bei', [round(s, 2) for s in steps], 'Anschlaege bei', [round(h, 2) for h in hits], 'Abstand', [round(a, 3) for a in apart], 'weiss', white[::6])
    gaps = np.diff(steps); check('Buchstaben einzeln', 5 <= len(steps) <= 8 and steps[0] > 0.1); check('Unregelmaessig', len(gaps) > 3 and gaps.max() > 1.5 * gaps.min())
    check('Anschlag zu jedem Buchstaben', len(apart) > 4 and max(abs(a) for a in apart) < 0.08); check('Tippen laut genug', r[3] > -45)
