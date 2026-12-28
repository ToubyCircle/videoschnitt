"""Schneidet im Emulator einen Film zum Takt, exportiert ihn und prueft das Ergebnis."""
import html, json, os, re, subprocess, sys, time

APP = 'de.videoschnitt'

def adb(*a, timeout=60):
    try: return subprocess.run(['adb', *a], capture_output=True, text=True, errors='replace', timeout=timeout).stdout
    except subprocess.TimeoutExpired: return ''

def shell(*a): return adb('shell', *a)

def screen():
    for _ in range(4):
        if 'dumped' in adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml', timeout=25):
            out = []
            for node in re.findall(r'<node [^>]*>', shell('cat', '/sdcard/ui.xml')):
                texts = [re.search(k + r'="([^"]*)"', node)[1] for k in (' text', 'content-desc')]
                label = html.unescape(' / '.join(t for t in texts if t))
                if label: out.append((label, [int(v) for v in re.findall(r'\d+', re.search(r'bounds="([^"]*)"', node)[1])]))
            return out
        time.sleep(1)
    return []

def text(): return ' | '.join(t.replace('\n', ' ; ') for t, _ in screen())

def photo(name):
    with open(f'bild-{name}.png', 'wb') as f: subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, timeout=60)

def tap(name):
    """Wartet auf genau diese Beschriftung und tippt sie an."""
    for _ in range(6):
        for label, (x1, y1, x2, y2) in screen():
            if name.casefold() in label.casefold().split(' / '):
                shell('input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
                time.sleep(2)
                return
        time.sleep(1)
    print('nicht gefunden:', name, '|', text())

failed = []
def check(name, ok):
    print('OK    ' if ok else 'FEHLER', name, flush=True)
    if not ok:
        failed.append(name)
        seen = text(); print('  ', seen)
        if 'Aufnahmen / Aufnahmen' not in seen: why()

def why():
    """Warum ist die App nicht mehr zu sehen?"""
    print('   Prozess:', shell('pidof', APP).strip() or 'weg', flush=True)
    print(shell('dumpsys', 'activity', 'exit-info', APP)[:1500])
    for l in adb('logcat', '-b', 'crash', '-d').splitlines()[-60:]: print('   ABSTURZ', l[:220])
    for l in [l for l in adb('logcat', '-b', 'all', '-d').splitlines() if re.search(r'am_proc_died|am_kill|am_crash|am_anr|wm_finish|wm_task|lowmemorykiller|START u0|Displayed|Force finishing', l)][-40:]: print('   SYSTEM', l[:220])

def shows(part, seconds=15):
    end = time.time() + seconds
    while time.time() < end:
        if part in text(): return True
        time.sleep(1)
    return False


def log(): return [l for l in adb('logcat', '-d').splitlines() if ' videoschnitt: ' in l]
def logged(part, seconds):
    end = time.time() + seconds
    while time.time() < end:
        if any(part in l for l in log()): return True
        time.sleep(2)
    for l in [l for l in adb('logcat', '-d').splitlines() if re.search(r' videoschnitt: |AndroidRuntime|CompositionPlayer|ExoPlayer|MediaCodec|FrameProcess', l)][-45:]: print('   ', l[:230])
    return False
crashed = []
def clear():
    crashed.extend(l for l in adb('logcat', '-d').splitlines() if 'AndroidRuntime' in l and ' E ' in l)
    adb('logcat', '-c')

def choose(name):
    """Datei in der Android-Dateiauswahl antippen, notfalls ueber den Ordner Downloads."""
    time.sleep(4)
    if name not in text():
        photo('auswahl')
        tap('Show roots'); tap('Downloads'); time.sleep(3)
    if not any(name in t.split(' / ') for t, b in screen()): shell('input', 'swipe', '540', '1900', '540', '900', '400'); time.sleep(2)
    tap(name)
    time.sleep(3)

def tap_start(part):
    """Tippt den ersten Eintrag an, dessen Text so beginnt."""
    for _ in range(5):
        for label, (x1, y1, x2, y2) in screen():
            if label.startswith(part):
                shell('input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(2)
                return
        time.sleep(1)
    print('nicht gefunden:', part, '|', text())

def frame_line():
    """Zaehlt Bildpunkte in der Farbe des Rahmens, der in der Uebersicht den Bildausschnitt zeigt."""
    raw = subprocess.run(['adb', 'exec-out', 'screencap'], capture_output=True, timeout=60).stdout
    w, h = int.from_bytes(raw[:4], 'little'), int.from_bytes(raw[4:8], 'little')
    n = 0
    for y in range(int(h * .15), int(h * .55), 3):
        row = raw[16 + y * w * 4: 16 + (y + 1) * w * 4]
        n += sum(1 for x in range(0, w * 4, 4) if abs(row[x] - 255) < 14 and abs(row[x + 1] - 194) < 18 and abs(row[x + 2] - 74) < 26)
    print('   Rahmenpunkte', n)
    return n

def tap_tool(name):
    """Schiebt die Werkzeugleiste, bis der Knopf zu sehen ist."""
    y = None
    row = [b for t, b in screen() if b[1] > 1850 and b[2] - b[0] < 700]
    if row: # zuerst ganz nach links
        for _ in range(3): shell('input', 'swipe', '250', str((row[0][1] + row[0][3]) // 2), '1000', str((row[0][1] + row[0][3]) // 2), '200')
        time.sleep(1)
    for i in range(14):
        for label, (x1, y1, x2, y2) in screen():
            if y1 > 1850 and x2 - x1 < 700: y = (y1 + y2) // 2
            if name in label.split(' / ') and x2 - x1 > 90 and x1 < 940:
                shell('input', 'tap', str((x1 + min(x2, 1079)) // 2), str((y1 + y2) // 2)); time.sleep(2)
                return
        shell('input', 'swipe', '800', str(y or 2250), '450', str(y or 2250), '400'); time.sleep(1)
    print('nicht gefunden:', name, '|', text())

def shade():
    """Mittlere Farbe des Vorschaubilds."""
    b = [b for t, b in screen() if t == 'Bild'][0]
    raw = subprocess.run(['adb', 'exec-out', 'screencap'], capture_output=True, timeout=60).stdout
    w = int.from_bytes(raw[:4], 'little'); n = 0; sums = [0, 0, 0]
    cy, hh, ww = (b[1] + b[3]) // 2, min(b[3] - b[1], (b[2] - b[0]) * 9 // 16) // 3, (b[2] - b[0]) // 3
    for y in range(cy - hh, cy + hh, 6):
        for x in range((b[0] + b[2]) // 2 - ww, (b[0] + b[2]) // 2 + ww, 6):
            o = 16 + 4 * (y * w + x); n += 1
            for k in range(3): sums[k] += raw[o + k]
    out = [round(v / n) for v in sums]; print('   Bildfarbe', out, flush=True); return out

def tap_tile(name):
    """Schiebt die Kacheln im Einstellungsfeld bis zur gesuchten."""
    for i in range(16):
        found = [(b, t) for t, b in screen() if name in t.split(' / ')]
        found = [b for b, t in found if b[2] - b[0] > 150 and b[1] > 1500]
        if found:
            b = found[0]; shell('input', 'tap', str((b[0] + b[2]) // 2), str(b[1] + 60)); time.sleep(3)
            return
        tiles = [b for t, b in screen() if t.split(' / ')[0] in ('Harter Schnitt', 'Original')] or [(0, 2000, 0, 2100)]
        y = str(tiles[0][1] + 60) if i == 0 else y
        shell('input', 'swipe', '900', y, '300', y, '500'); time.sleep(1)
    print('nicht gefunden:', name, '|', text())

def timeline(): return [b for t, b in screen() if t == 'Zeitleiste'][0]
def pull(px):
    """Zeitleiste verschieben, positiv heisst vorwaerts."""
    x1, y1, x2, y2 = timeline()
    y, a = str(y1 + 130), 540 + px // 2
    shell('input', 'swipe', str(a), y, str(a - px), y, '700'); time.sleep(2)
def clip_tap(dx=60):
    x1, y1, x2, y2 = timeline()
    shell('input', 'tap', str((x1 + x2) // 2 + dx), str(y1 + 120)); time.sleep(2)
def takeover():
    tap('Weiter zum Schnitt'); check('Auswahl der Schnittart', shows('Automatisch') and shows('Von Hand')); photo('schnittart'); layout(); tap('Von Hand'); photo('uebernehmen'); tap('Übernehmen'); time.sleep(3)
def deselect(): shell('input', 'keyevent', '4'); time.sleep(1.5)
def where():
    m = re.search(r'(\d+):(\d\d),(\d) / ', text())
    return int(m[1]) * 60 + int(m[2]) + int(m[3]) / 10 if m else 0

def layout():
    for label, box in screen(): print('  LAGE', box, label[:60].replace('\n', ' ; '))

def play(seconds, name):
    """Abspielen und anhalten; waehrend der Wiedergabe laesst sich der Bildschirm nicht auslesen, deshalb feste Stelle."""
    x1, y1, x2, y2 = [b for t, b in screen() if t == 'Abspielen'][0]
    for wait in (seconds, 1.5):
        shell('input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
        time.sleep(wait)
        if wait == seconds: photo(name)

def frames(path):
    """Mittlere Farbe von zwei Bildern je Sekunde, 1x1 verkleinert."""
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', path, '-vf', 'fps=2,scale=1:1', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-'], capture_output=True).stdout
    return [tuple(raw[i:i + 3]) for i in range(0, len(raw), 3)]

def dense(path):
    """Meiste Bilder innerhalb einer Sekunde."""
    t = sorted(float(v.strip(',')) for v in subprocess.run(['ffprobe', '-v', 'error', '-select_streams', 'v:0', '-show_entries', 'packet=pts_time', '-of', 'csv=p=0', path], capture_output=True, text=True).stdout.split())
    return max(sum(a <= b < a + 1 for b in t) for a in t)

def export(name, fps='60 fps', nachweis=None):
    """Exportiert mit 720p und gibt Laenge, Breite, Hoehe und Lautstaerke zurueck."""
    clear()
    tap('Export'); tap('Film erstellen'); 
    if 'Allow' in text() or 'allow' in text(): tap('Allow')
    tap('720p, kleine Datei'); tap(fps); photo(name + '-dialog'); print('  ', [t for t, b in screen() if 'pro Sekunde' in t], flush=True); tap('Starten')
    ok = logged('Export fertig', 420)
    check(name + ': Export fertig', ok)
    time.sleep(2); photo(name + '-fertig')
    check(name + ': Meldung', shows('Dein Film ist fertig'))
    if nachweis: check('Musiknachweis', shows(nachweis) and shows('Musiknachweis kopieren')); layout(); tap('Musiknachweis kopieren')
    tap('Schliessen')
    if not ok: return None
    file = sorted(shell('ls', '/sdcard/Movies/Gyrocut').split())[-1]
    adb('pull', '/sdcard/Movies/Gyrocut/' + file, name + '.mp4', timeout=120)
    info = json.loads(subprocess.run(['ffprobe', '-v', 'error', '-show_streams', '-show_format', '-of', 'json', name + '.mp4'], capture_output=True, text=True).stdout)
    video = [s for s in info['streams'] if s['codec_type'] == 'video'][0]
    vol = subprocess.run(['ffmpeg', '-i', name + '.mp4', '-af', 'volumedetect', '-vn', '-f', 'null', '-'], capture_output=True, text=True).stderr
    vol = float((re.search(r'mean_volume: (-?[\d.]+)', vol) or [0, '-99'])[1])
    out = float(video['duration']), int(video['width']), int(video['height']), vol
    print('  ', name, out, video['codec_name'], video.get('tags', {}), video.get('side_data_list'), 'Bilder', video.get('nb_frames'), info['format']['duration'])
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', name + '.mp4', '-vf', 'fps=2,scale=240:-2,tile=8x4', '-frames:v', '1', 'bild-' + name + '-streifen.png'])
    return out

print(adb('install', '-g', 'gyrocut.apk', timeout=180))
shell('settings', 'put', 'global', 'hide_error_dialogs', '1')
with open('ci/kreis.cube', 'w') as f: # LUT, die die Farbkanaele im Kreis tauscht: Gruen wird Rot
    f.write('TITLE "Kreis"\nLUT_3D_SIZE 5\n' + ''.join(f'{g / 4} {b / 4} {r / 4}\n' for b in range(5) for g in range(5) for r in range(5)))
for f in ('kreis.cube', 'flug-eins.mp4', 'flug-zwei.mp4', 'lied.m4a', 'wackel.mp4'):
    adb('push', 'ci/' + f, '/sdcard/Download/' + f, timeout=120)
    shell('am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', 'file:///sdcard/Download/' + f)
shell('content', 'call', '--uri', 'content://media', '--method', 'scan_volume', '--arg', 'external_primary')
clear()
shell('am', 'start', '-W', '-n', APP + '/.MainActivity')
for _ in range(5): # ein haengender Startbildschirm des Emulators verdeckt sonst die App
    if "isn't responding" not in text(): break
    tap('Close app'); time.sleep(5); shell('am', 'start', '-W', '-n', APP + '/.MainActivity')
check('Start', shows('Videos auswählen', 60)); photo('1-leer')
check('Vier Schritte', all(x in text() for x in ('1  Aufnahmen', '2  Schnitt', '3  Gestalten', '4  Export'))); layout()
tap('Videos auswählen'); choose('flug-eins.mp4')
check('Format wird gleich gefragt', shows('Format des Films', 30) and shows('Hoch 4:5')); photo('2-format'); layout(); tap('Übernehmen')
check('Erster Clip', shows('/ 0:20,0', 30)); check('Vorschau bereit', logged('Vorschau bereit', 40)); photo('2-ein-clip')
clear(); tap_tool('Video dazu'); choose('flug-zwei.mp4')
check('Zweiter Clip', shows('/ 0:32,0', 30)); check('Vorschau mit Clip ohne Ton', logged('Vorschau bereit 2', 40)); photo('3-zwei-aufnahmen'); layout()
takeover(); check('Teile im Schnitt', shows('Teile holen') and shows('/ 0:32,0')); photo('3-schnitt'); layout()
for _ in range(9): pull(-900)
for _ in range(3): pull(900)

start = where(); play(3, '4-spielt')
if where() <= start + 0.7: print('   Emulator langsam, noch einmal laenger'); play(9, '4-spielt')
now = re.search(r'(\d+):(\d\d),(\d) / ', text())
check('Wiedergabe laeuft', bool(now) and where() > start + 0.7)

for _ in range(9): pull(900)
pull(-600)
# Den zweiten Clip antippen und bearbeiten
line = [b for t, b in screen() if t == 'Zeitleiste'][0]
mx, my = (line[0] + line[2]) // 2, line[1] + (line[3] - line[1]) * 45 // 112
shell('input', 'tap', str(mx + 60), str(my)); time.sleep(2)
check('Clip ausgewaehlt', shows('Löschen')); photo('5-auswahl'); layout()
tap('Tempo'); tap('2×  schneller'); tap('Übernehmen')
check('Tempo', shows('/ 0:26,0'))
tap('Gestalten'); tap_tool('Übergang'); time.sleep(3); layout(); photo('7-kacheln'); check('Kacheln bereit', logged('Kacheln bereit 27', 60)); tap_tile('Überblenden'); check('Uebergang gewaehlt', shows('Nochmals abspielen')); tap('Fertig')
tap_tool('Filter'); time.sleep(2); photo('7-filter'); tap_tile('Kräftig'); check('Staerke des Filters', shows('Stärke des Filters: 100 %')); tap('Fertig'); photo('7-uebergang')
# Farben von Hand: der Regler wirkt sofort, ohne dass die Vorschau neu laedt
tap_tool('Farben'); time.sleep(3); layout(); photo('8-farben-licht'); check('Farben offen', shows('Belichtung: 0') and shows('Einzelfarben'))
tap('Farbe'); time.sleep(1); colourful = shade(); clear()
bar = [b for t, b in screen() if t == 'Sättigung' and b[2] - b[0] > 500][0]
shell('input', 'swipe', str((bar[0] + bar[2]) // 2), str((bar[1] + bar[3]) // 2), str(bar[0] + 5), str((bar[1] + bar[3]) // 2), '900'); time.sleep(3)
grey = shade(); photo('8-farben-grau')
# Noch einmal ziehen und schon waehrenddessen messen: so lange der Finger liegt, wird nicht neu geladen
clear(); drag = subprocess.Popen(['adb', 'shell', 'input', 'swipe', str(bar[0] + 5), str((bar[1] + bar[3]) // 2), str((bar[0] + bar[2]) // 2), str((bar[1] + bar[3]) // 2), '9000']); time.sleep(7.5); half = shade(); drag.wait(); check('Wirkt beim Ziehen', max(half) - min(half) > 12)
time.sleep(3); shell('input', 'swipe', str((bar[0] + bar[2]) // 2), str((bar[1] + bar[3]) // 2), str(bar[0] + 5), str((bar[1] + bar[3]) // 2), '900'); time.sleep(4); print('  ', [l.split('videoschnitt: ')[-1][:160] for l in log()][-6:]); check('Regler wirkt', shows('Sättigung: -100') and max(grey) - min(grey) < 8 < max(colourful) - min(colourful))
def lower():
    for _ in range(3): shell('input', 'swipe', '900', '2150', '900', '1850', '400')
    time.sleep(1)
lower(); tap('Vorher zeigen'); time.sleep(4); photo('8-farben-vorher'); old = shade(); check('Vorher zeigen', max(old) - min(old) > 8); tap('Vorher zeigen')
tap('Zurücksetzen'); time.sleep(3); shell('input', 'swipe', '900', '1850', '900', '2250', '300'); time.sleep(1); check('Zurueckgesetzt', shows('Sättigung: 0')); lower()
tap('Automatisch'); time.sleep(3); shell('input', 'swipe', '900', '1850', '900', '2150', '300'); time.sleep(1); check('Automatik', shows('Dynamik: +10') or shows('Dynamik: +12')); photo('8-farben-auto'); lower(); tap('Zurücksetzen'); time.sleep(2)
for _ in range(4): shell('input', 'swipe', '900', '1850', '900', '2280', '200')
time.sleep(1)
tap('Tönung'); time.sleep(1); photo('8-farben-toenung'); layout(); tap('LUT'); time.sleep(1); photo('8-farben-lut')
clear(); tap('LUT laden (.cube)'); choose('kreis.cube'); check('LUT geladen', logged('LUT geladen kreis', 60) and shows('Stärke der LUT: 100 %')); time.sleep(4); turned = shade(); photo('8-farben-lut-an'); layout()
check('LUT wirkt', abs(turned[0] - turned[1]) > 20 and turned[0] > turned[1]); tap('Fertig')
deselect(); pull(-700); tap_tool('Text'); shell('input', 'text', 'FLUG'); time.sleep(1); tap('Übernehmen')
check('Textfeld offen', shows('Zum Theme')); layout(); photo('6-text')
tap_start('Bewegung'); tap('In den Buchstaben zoomen'); time.sleep(6); check('Buchstabe waehlbar', shows('Buchstabe: 1. F')); photo('6-text-zoom')
tap('Fertig'); layout(); photo('6-spuren')
textpos = where()
deselect()
for _ in range(6): pull(-900)
check('Am Anfang', where() < 0.2)
clip_tap(); tap_tool('Ton ablösen'); check('Ton abgeloest', shows('Bearbeiten') and shows('Teilen')); photo('6-ton')
tap('Bearbeiten'); check('Tonfeld offen', shows('Ton von flug-eins.mp4') and shows('Einblenden')); tap('Fertig')
if os.environ.get('DAUER'):
    # Derselbe Export immer wieder, um seltene Haenger zu finden
    adb('logcat', '-G', '16M')
    for n in range(8):
        t = time.time(); adb('logcat', '-c'); tap('Export'); tap('Film erstellen'); tap('720p, kleine Datei'); tap('Starten')
        end = time.time() + 300
        while time.time() < end and not any('Export fertig' in l or ' E videoschnitt: Export' in l for l in log()): time.sleep(2)
        lines = log(); good = any('Export fertig' in l for l in lines)
        print('DAUER', n, good, round(time.time() - t), 'Neuversuche', sum('Neuer Versuch' in l for l in lines), flush=True)
        if not good or any('Neuer Versuch' in l for l in lines):
            print(text())
            for l in lines: print('   HAENGT', l[:3500])
            for l in [l for l in adb('logcat', '-d').splitlines() if re.search(r'MediaCodec|CCodec|C2|goldfish|Codec|GL_|EGL|FrameProcess|Transformer|MuxerWrapper|OutOfMem|lowmem', l)][-150:]: print('   UMFELD', l[:260])
        time.sleep(2); tap('Schliessen' if good else 'OK')
    sys.exit(1)
r = export('hand')
if r: print('   Bilder je Sekunde', dense('hand.mp4')); check('60 fps', 55 <= dense('hand.mp4') <= 62)
if r:
    check('Laenge mit Tempo', abs(r[0] - 26) < 0.4)
    check('Groesse', r[1:3] == (1280, 720))
    f = frames('hand.mp4')
    print('  ', f[::4])
    check('Clip nach dem Tempowechsel hat Bild', max(f[-4]) > 25)
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-ss', '25', '-i', 'hand.mp4', '-frames:v', '1', '-vf', 'scale=1:1', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-'], capture_output=True).stdout
    print('   Farbe mit LUT', list(raw)); check('LUT im Film', raw[0] > raw[1] + 30)
    check('Abgeloester Ton ist zu hoeren', r[3] > -40)
    def still(sec):
        import numpy as np
        raw = subprocess.run(['ffmpeg', '-v', 'error', '-ss', str(sec), '-i', 'hand.mp4', '-frames:v', '1', '-vf', 'scale=64:36', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-'], capture_output=True).stdout
        return np.frombuffer(raw, np.uint8).astype(float)
    old, new = still(19.9), still(20.72)
    parts = []
    for sec in (20.05, 20.15, 20.3, 20.45, 20.55):
        d = new - old
        parts.append(round(float(((still(sec) - old) * d).sum() / (d * d).sum()), 2))
    print('   Anteil des neuen Bildes beim Ueberblenden', parts)
    check('Beide Bilder im Uebergang', parts[0] < 0.25 and 0.3 < parts[2] < 0.75 and parts[4] > 0.8 and parts == sorted(parts))
    light = [sum(c) / 3 for c in f]
    print('   Text endet bei', textpos, 'Helligkeit', [round(v) for v in light[30:]])
    check('Video nur im Text zu sehen', min(light[24:]) < 45 < max(light[34:]))

# Musik und Taktschnitt
tap('Schnitt'); time.sleep(2); layout()
clear(); tap('Musik'); photo('8-musikwahl'); layout(); tap('Rock und Akustik'); time.sleep(1); check('Nach Stimmung gefiltert', 'Asphalt' in text() and 'Sturzflug' not in text()); tap('Alle'); tap_start('Sturzflug'); time.sleep(2); tap('Verwenden')
check('Beispielmusik', logged('Takt 174', 90)); check('Vorschau mit Beispielmusik', logged('Vorschau bereit', 60))
clear(); tap('Musik'); photo('8-musikfeld'); layout(); tap('Anderes Lied'); tap('Eigene Datei'); choose('lied.m4a')
check('Takt 120', logged('Takt 120', 90)); photo('8-musik')
# Markieren in den Aufnahmen: der Schnitt von Hand folgt
films = lambda: re.search(r' / (\d+:\d\d,\d)', text())[1]
before_mark = films()
tap('Aufnahmen'); check('Aufnahmen', shows('/ 0:32,0') and shows('Video dazu')); layout()
for _ in range(9): pull(-900)
tap_tool('Markieren'); pull(400); photo('9-markieren'); tap('Sperren'); locked = where()
tap('Schnitt'); time.sleep(4); after_mark = films(); photo('9-angepasst')
seconds_of = lambda t: int(t.split(':')[0]) * 60 + float(t.split(':')[1].replace(',', '.'))
print('   Film vorher', before_mark, 'nachher', after_mark, 'gesperrt bis', locked)
check('Schnitt folgt der Sperre', locked > 1 and abs(seconds_of(before_mark) - seconds_of(after_mark) - locked) < 0.25)
tap('Aufnahmen'); tap_tool('Markieren'); pull(700); pull(300); tap('Hier beginnen'); pull(250); tap('Muss rein'); photo('9-markiert'); tap('Beenden')
tap('Schnitt'); time.sleep(3)
clear(); tap_tool('Zum Takt schneiden'); time.sleep(1); check('Markierungen im Dialog', shows('Markiert: 1 müssen rein, 1 gesperrt'))
row = [b for t, b in screen() if t.startswith('Länge höchstens')][0]
shell('input', 'tap', '420', str(row[3] + 55)); time.sleep(1)
wanted_length = [t for t, b in screen() if t.startswith('Länge höchstens')][0]
tap_start('Titel am Anfang'); shell('input', 'text', 'FLUG'); shell('input', 'keyevent', '4'); time.sleep(1); photo('9-takt-dialog'); layout(); tap('Schneiden')
check('Taktschnitt', logged('Taktschnitt', 120)); time.sleep(4); photo('10-taktschnitt')
check('Vorschau Taktschnitt', logged('Vorschau bereit', 60))
play(4, '11-takt-spielt')
total = re.search(r'/ (\d+):(\d\d),(\d)', text())
seconds = int(total[1]) * 60 + int(total[2]) + int(total[3]) / 10 if total else 0
print('   Filmlaenge', seconds)
tap('Export'); tap_tool('Format'); tap('Hoch 9:16'); tap('Übernehmen'); time.sleep(3); photo('12-hoch')
r = export('takt', '30 fps')
if r: print('   Bilder je Sekunde', dense('takt.mp4')); check('30 fps', 26 <= dense("takt.mp4") <= 37)
if r:
    check('Laenge Taktschnitt', seconds > 7 and abs(r[0] - seconds) < 0.4)
    check('Hochformat', r[1:3] in ((720, 1280), (1280, 720)))
    check('Musik ist zu hoeren', r[3] > -40)
    light = [sum(c) / 3 for c in frames('takt.mp4')]
    print('   Helligkeit', [round(v) for v in light[:12]])
    check('Titel am Anfang', light[1] < 60 < max(light[4:12]))
tap('Gestalten'); clear(); tap_tool('Theme'); layout(); photo('12-themes'); tap_start('Störung'); check('Theme gewechselt', logged('Vorschau bereit', 60)); play(5, '12-stoerung')
film_now = films()
tap('Aufnahmen'); time.sleep(3)
for _ in range(9): pull(-900)
clip_tap(20); check('Markierung antippbar', shows('Markierung löschen')); photo('13-markierung'); layout(); tap('Markierung löschen'); time.sleep(2)
tap('Schnitt'); check('Hinweis auf Aenderung', shows('Aufnahmen geändert: Taktschnitt neu berechnen')); photo('13-veraltet')
clear(); tap('Aufnahmen geändert: Taktschnitt neu berechnen'); check('Neu berechnet', logged('Taktschnitt', 120)); time.sleep(4)
check('Hinweis weg', 'neu berechnen' not in text()); film_now = films(); check('Film nach Neuberechnung', seconds_of(film_now) > 7)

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
check('Zwischen Punkten springen', shows('Voriger Punkt')); tap_tool('Voriger Punkt'); time.sleep(2); check('Zurueck beim ersten', shows('Nächster Punkt')); tap_tool('Beenden')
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
    a, b = [found(first, s) for s in (0.4, t2 * 0.5, t2 - 0.1)], [found(second, s) for s in (t2 + 0.8, t2 + 1)]
    print('   Punkt 1 neben der Bildmitte', a, 'Punkt 2', b)
    check('Punkte stehen in der Bildmitte', all(m[0] > 0.6 and abs(m[1]) < 30 and abs(m[2]) < 30 for m in a + b))
tap('Gestalten'); time.sleep(2); clip_tap(); tap_tool('Punkt festhalten')
tap_tool('Punkt löschen'); time.sleep(3); tap_tool('Nächster Punkt'); time.sleep(2); tap_tool('Punkt löschen'); time.sleep(3); check('Punkte geloescht', 'Punkt löschen' not in text())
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
check('Erstes Projekt wieder offen', shows('/ ' + film_now, 30)); check('Seine Vorschau', logged('Vorschau bereit', 60)); tap('Schnitt'); tap_tool('Zum Takt schneiden'); print('  ', wanted_length); check('Einstellungen behalten', shows(wanted_length)); tap('Abbrechen')
tap_start(before_name); tap_start('Test'); check('Zweites Projekt wieder offen', shows('/ 0:04,5', 30))
shell('am', 'force-stop', APP); clear()
shell('am', 'start', '-W', '-n', APP + '/.MainActivity')
check('Film nach Neustart noch da', shows('/ 0:04,5', 30)); check('Vorschau nach Neustart', logged('Vorschau bereit', 60))
# Musik aus dem Internet: ein Dienst auf diesem Rechner antwortet wie Openverse
import http.server, threading, urllib.parse
asked = []
class Service(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = urllib.parse.parse_qs(u.query); asked.append(self.path)
        if u.path == '/lied': self.send_response(302); self.send_header('Location', '/datei/lied.m4a'); self.send_header('Content-Length', '0'); self.end_headers(); return
        if u.path == '/datei/lied.m4a':
            body = open('ci/lied.m4a', 'rb').read(); m = re.match(r'bytes=(\d+)-(\d*)', self.headers.get('Range') or ''); at = int(m[1]) if m else 0; end = int(m[2]) + 1 if m and m[2] else len(body)
            self.send_response(206 if m else 200); self.send_header('Accept-Ranges', 'bytes')
            if m: self.send_header('Content-Range', f'bytes {at}-{end - 1}/{len(body)}')
            self.send_header('Content-Type', 'audio/mp4'); self.send_header('Content-Length', str(end - at)); self.end_headers(); self.wfile.write(body[at:end]); return
        if q.get('q') == ['rock']: self.send_response(429); self.send_header('Content-Length', '0'); self.end_headers(); return
        page = int(q['page'][0]); songs = [('Nachtlauf', 'by'), ('Verboten', 'by-nc'), ('Freiflug', 'cc0')] if page == 1 else [('Zugabe', 'cc0')]
        out = {'result_count': 4, 'page_count': 2, 'page_size': 20, 'page': page, 'results': [{'id': f'lied-{page}-{i}', 'title': t, 'creator': 'Anna Beispiel', 'foreign_landing_url': 'https://example.org/lied', 'url': 'http://10.0.2.2:8765/lied', 'license': l,
               'license_version': '4.0', 'license_url': 'https://creativecommons.org/licenses/by/4.0/', 'source': 'jamendo', 'duration': 60000, 'filetype': 'm4a', 'filesize': None} for i, (t, l) in enumerate(songs)]}
        body = json.dumps(out).encode(); self.send_response(200); self.send_header('Content-Type', 'application/json'); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)
threading.Thread(target=http.server.ThreadingHTTPServer(('0.0.0.0', 8765), Service).serve_forever, daemon=True).start()
shell('setprop', 'debug.gyrocut.musik', 'http://10.0.2.2:8765')
tap('Schnitt'); time.sleep(2); tap_tool('Musik'); tap('Freie Musik im Internet suchen'); time.sleep(2); photo('22-suche'); layout()
tap('Rock'); check('Fehler wird erklaert', shows('Zu viele Suchanfragen', 30))
clear(); tap('Drum and Bass'); check('Musiksuche', logged('Musiksuche 2', 60) and shows('Nachtlauf') and 'Verboten' not in text()); photo('22-treffer'); layout()
check('Suche richtig gestellt', any('q=drum+and+bass' in p and 'license=by,cc0,pdm' in p and 'category=music' in p for p in asked)); print('  ', asked[:3])
tap_start('Mehr anzeigen'); check('Mehr Lieder', logged('Musiksuche 3', 60) and shows('Zugabe'))
clear(); tap_start('Nachtlauf'); check('Vorhoeren', logged('Vorhoeren laeuft', 60)); photo('22-hoeren')
clear(); tap('Verwenden'); check('Lied geladen, Takt gefunden', logged('Takt 1', 120)); time.sleep(4)
r = export('netz', nachweis='Musik: „Nachtlauf“ von Anna Beispiel, https://example.org/lied, Lizenz: CC BY 4.0')
if r: check('Lied aus dem Netz ist zu hoeren', r[3] > -40)
shell('setprop', 'debug.gyrocut.musik', '""')
shell('settings', 'put', 'system', 'accelerometer_rotation', '0'); shell('settings', 'put', 'system', 'user_rotation', '1'); time.sleep(5); photo('13-quer'); layout()
clear()
for l in crashed[:40]: print('LOG', l[:220])
for l in crashed[:0]: pass
check('Kein Absturz', not any('Process: ' + APP in l for l in crashed))
sys.exit(1 if failed else 0)
