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
clip_tap(); tap_tool('Punkt festhalten'); time.sleep(1); photo('20-punkt'); layout(); check('Punktmodus', shows('tippe im Bild auf den Punkt') and shows('Beenden'))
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
