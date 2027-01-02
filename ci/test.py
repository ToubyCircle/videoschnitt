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
    time.sleep(1)
    if name.endswith('.mp4') and 'Galerie' in text(): tap('Dateien')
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

def slide(name, share):
    b = [b for t, b in screen() if t == name][0]; y = str((b[1] + b[3]) // 2)
    shell('input', 'swipe', str((b[0] + b[2]) // 2), y, str(int(b[0] + share * (b[2] - b[0]))), y, '900'); time.sleep(2)
def reach(name):
    """Schiebt einen langen Dialog nach oben, bis der Eintrag zu sehen ist."""
    for _ in range(8):
        if any(name in t.split(' / ') for t, b in screen()): return
        shell('input', 'swipe', '540', '1500', '540', '1150', '600'); time.sleep(1)
    print('nicht gefunden:', name, '|', text())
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
                # Rollt die Leiste noch, traefe der Finger den Nachbarn
                for _ in range(5):
                    time.sleep(0.4); now = [b for t, b in screen() if name in t.split(' / ') and b[1] > 1850]
                    if now and now[0][0] == x1: break
                    if now: x1, y1, x2, y2 = now[0]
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
def takeover(hard=True):
    tap('Weiter zum Schnitt'); check('Auswahl der Schnittart', shows('Automatisch') and shows('Von Hand')); photo('schnittart'); layout(); tap('Von Hand'); photo('uebernehmen')
    if 'In den Schnitt übernehmen' in text(): tap('Übernehmen') # fragt nur, wenn etwas markiert ist
    time.sleep(3)
    if hard:
        end_with('Harter Schluss'); tap('Schnitt'); time.sleep(2)
        for _ in range(12): # die Vorschau steht jetzt am Schluss
            if where() < 0.1: break
            pull(-900)
        print('   wieder am Anfang:', where())
def end_with(name, share=None):
    tap('Gestalten'); time.sleep(2); tap_tool('Filmende'); time.sleep(3)
    for _ in range(12):
        hit = [b for t, b in screen() if t == name and b[3] < 2050]
        if hit: shell('input', 'tap', str(hit[0][0] + 60), str((hit[0][1] + hit[0][3]) // 2)); time.sleep(1); break
        shell('input', 'swipe', '700', '1700', '700', '1100', '500'); time.sleep(1)
    check('Filmende ' + name, bool(hit)); photo('30-ende-' + name.split()[0].lower())
    if share is not None:
        for _ in range(4): shell('input', 'swipe', '700', '900', '700', '1900', '300')
        time.sleep(1); b = [b for t, b in screen() if t == 'Dauer des Filmendes'][0]; shell('input', 'tap', str(int(b[0] + 45 + share * (b[2] - b[0] - 90))), str((b[1] + b[3]) // 2)); time.sleep(1); print('  ', [t for t, b in screen() if t.startswith('Dauer: ')])
    if share is None: tap('Übernehmen'); time.sleep(8); return # spaetere Pruefungen lesen das Protokoll von vorher
    clear(); tap('Übernehmen'); check('Vorschau mit Filmende', logged('Vorschau bereit', 90))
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

def winding(name):
    """Spult ueber die Leiste neben der Zeit nach hinten und wieder nach vorn."""
    b = [b for t, b in screen() if t.split(' / ')[-1] == 'Vor- und zurückspulen']; seen = []
    for part in (0.75, 0.3):
        if b: shell('input', 'tap', str(int(b[0][0] + (b[0][2] - b[0][0]) * part)), str((b[0][1] + b[0][3]) // 2)); time.sleep(3)
        seen.append(where())
    print('   Spulen', b, seen); check('Spulen ' + name, bool(b) and seen[0] > seen[1] > 0); photo('34-spulen')

def enlarge(name, stays):
    """Vollbild und zurueck; stays: Text, der danach wieder da sein muss."""
    tap('Vollbild'); time.sleep(3)
    if 'Got it' in text(): tap('Got it'); time.sleep(1)
    seen = screen(); box = [b for t, b in seen if t == 'Bild']; small = min(int(v) for v in shell('wm', 'size').split()[-1].split('x')); photo('36-' + name)
    big = bool(box) and min(box[0][2] - box[0][0], box[0][3] - box[0][1]) > 0.9 * small
    tap('Vollbild beenden'); time.sleep(3); back = shows(stays); print('   Gross', name, box, back); check('Vollbild ' + name, big and back)

def fullscreen(name, wide):
    """Vollbild im Reiter Export: gross, abspielbar, und zurueck."""
    tap('Vollbild'); time.sleep(3)
    if 'Got it' in text(): tap('Got it') # Hinweis von Android beim ersten Mal
    seen = screen(); names = [t for t, b in seen]; box = [b for t, b in seen if t == 'Bild']; photo(name)
    print('   Vollbild', box, names, shell('wm', 'size').split()[-1:])
    a, b = sorted(int(v) for v in shell('wm', 'size').split()[-1].split('x')); w, h = (box[0][2] - box[0][0], box[0][3] - box[0][1]) if box else (0, 0)
    check('Vollbild ' + name, (w > h) == wide and max(w, h) > 0.9 * b and min(w, h) > 0.9 * a and 'Film erstellen' not in names and 'Vollbild beenden' in names)
    if not wide: # hochkant fuellt der Film den ganzen Bildschirm, auf Wunsch nicht
        s = [b for t, b in seen if t.split(' / ')[-1] == 'Stelle im Film'][0]; shell('input', 'tap', str(s[0] + (s[2] - s[0]) * 2 // 5), str((s[1] + s[3]) // 2)); time.sleep(4); got = []
        for button in ('Ganzes Bild zeigen', 'Bildschirm füllen'):
            raw = subprocess.run(['adb', 'exec-out', 'screencap'], capture_output=True, timeout=60).stdout; rw, rh = int.from_bytes(raw[:4], 'little'), int.from_bytes(raw[4:8], 'little')
            lit = [y / rh for y in range(0, int(rh * .9), 8) if sum(max(raw[16 + 4 * (y * rw + x):19 + 4 * (y * rw + x)]) for x in range(20, rw - 20, 40)) / len(range(20, rw - 20, 40)) > 12]; got.append(round(min(lit or [1]), 3)); photo(name + '-' + button.split()[0].lower())
            if button not in text(): shell('input', 'tap', str(rw // 2), str(rh // 3)); time.sleep(1)
            tap(button); time.sleep(2)
        print('   Erste helle Zeile gefuellt und ganz', got, 'von', rw, rh); check('Hochkant fuellt den Bildschirm', got[0] < 0.02 and got[1] > 0.05)
        if 'Vollbild beenden' not in text(): shell('input', 'tap', str(rw // 2), str(rh // 3)); time.sleep(1)
    at = where(); print('   Abspielen um', shell('date', '+%T').strip()); tap('Abspielen'); time.sleep(5); photo(name + '-spielt')
    shell('input', 'tap', str(w // 2), str(h // 3)); time.sleep(1) # holt die Leiste zurueck
    p = [b for t, b in seen if t == 'Abspielen'][0]; shell('input', 'tap', str((p[0] + p[2]) // 2), str((p[1] + p[3]) // 2)); time.sleep(2)
    print('   erster Versuch', at, where(), 'jetzt', shell('date', '+%T').strip())
    for l in adb('logcat', '-d').splitlines()[-4000:]:
        if re.search(r' videoschnitt: |CompositionPlayer|ExoPlayerImplInternal|MediaCodec.*(rror|xception)|AudioTrack.*(rror|stop|pause)|StuckPlayer', l): print('     ', l[6:200])
    if where() == at: tap('Abspielen'); time.sleep(12); shell('input', 'tap', str(w // 2), str(h // 3)); time.sleep(4) # langsamer Rechner: Vorschau war noch nicht bereit
    print('   Stelle', at, where()); check('Vollbild spielt ab', where() != at and shows('Vollbild beenden', 5)); photo(name + '-leiste')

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
    notes = [l.split('videoschnitt: ')[1] for l in log() if any(w in l for w in ('Neuer Versuch', 'steht bei', 'Nachlauf', 'Faden', 'Export 0 %'))]
    notes = [n for n in notes if not re.match(r'Faden (binder|HwBinder|hwui|Jit|Finalizer|Reference|Heap|Signal|Profile|main|Watchdog|Render|queued|Audio|Surface|Async)', n)]
    if not ok or any('Versuch' in n for n in notes): print('   Export stockte:'); [print('     ', n[:300]) for n in notes[:90]]
    check(name + ': Export fertig', ok)
    time.sleep(2); photo(name + '-fertig')
    check(name + ': Nur einmal fertig', not ok or sum('Export fertig' in l for l in log()) == 1)
    check(name + ': Meldung', shows('Dein Film ist fertig'))
    if nachweis: check('Musiknachweis', shows(nachweis) and shows('Musiknachweis kopieren')); layout(); tap('Musiknachweis kopieren')
    tap('Schliessen')
    if not ok: return None
    file = sorted(shell('ls', '/sdcard/Movies/Gyrocut').split())[-1]
    adb('pull', '/sdcard/Movies/Gyrocut/' + file, name + '.mp4', timeout=120)
    info = json.loads(subprocess.run(['ffprobe', '-v', 'error', '-show_streams', '-show_format', '-of', 'json', name + '.mp4'], capture_output=True, text=True).stdout)
    video = [s for s in info['streams'] if s['codec_type'] == 'video'][0]
    broken = [l for l in subprocess.run(['ffmpeg', '-v', 'error', '-i', name + '.mp4', '-f', 'null', '-'], capture_output=True, text=True).stderr.split('\n') if re.search('Invalid|corrupt|exceeds|Error', l)]
    check(name + ': Datei unbeschaedigt', not broken); print(*broken[:3], sep='\n') if broken else None
    vol = subprocess.run(['ffmpeg', '-i', name + '.mp4', '-af', 'volumedetect', '-vn', '-f', 'null', '-'], capture_output=True, text=True).stderr
    vol = float((re.search(r'mean_volume: (-?[\d.]+)', vol) or [0, '-99'])[1])
    # Breite und Hoehe, wie der Film zu sehen ist
    turn = int(next((d['rotation'] for d in video.get('side_data_list') or [] if 'rotation' in d), 0)); w, h = int(video['width']), int(video['height'])
    out = (float(video['duration']), *((h, w) if turn % 180 else (w, h)), vol)
    print('  ', name, out, video['codec_name'], video.get('tags', {}), video.get('side_data_list'), 'Bilder', video.get('nb_frames'), info['format']['duration'])
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', name + '.mp4', '-vf', 'fps=2,scale=240:-2,tile=8x4', '-frames:v', '1', 'bild-' + name + '-streifen.png'])
    return out

print(adb('install', '-g', 'gyrocut.apk', timeout=180))
shell('settings', 'put', 'global', 'hide_error_dialogs', '1')
with open('ci/kreis.cube', 'w') as f: # LUT, die die Farbkanaele im Kreis tauscht: Gruen wird Rot
    f.write('TITLE "Kreis"\nLUT_3D_SIZE 5\n' + ''.join(f'{g / 4} {b / 4} {r / 4}\n' for b in range(5) for g in range(5) for r in range(5)))
for f in ('kreis.cube', 'flug-eins.mp4', 'flug-zwei.mp4', 'lied.m4a', 'song.mp3', 'wackel.mp4'):
    adb('push', 'ci/' + f, '/sdcard/Download/' + f, timeout=120)
    shell('am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', 'file:///sdcard/Download/' + f)
shell('content', 'call', '--uri', 'content://media', '--method', 'scan_volume', '--arg', 'external_primary')
clear()
shell('am', 'start', '-W', '-n', APP + '/.MainActivity')
for _ in range(5): # ein haengender Startbildschirm des Emulators verdeckt sonst die App
    if "isn't responding" not in text(): break
    tap('Close app'); time.sleep(5); shell('am', 'start', '-W', '-n', APP + '/.MainActivity')
check('Start', shows('Videos auswählen', 60)); photo('1-leer')

# Jeder Teil laeuft fuer sich; auf GitHub gleichzeitig auf eigenen Emulatoren
for part in os.environ.get('TEIL', 'schnitt ruhe netz ton').split():
    exec(compile(open(f'ci/teil_{part}.py').read(), f'teil_{part}.py', 'exec'), globals())
clear()
for l in crashed[:40]: print('LOG', l[:220])
check('Kein Absturz', not any('Process: ' + APP in l for l in crashed))
sys.exit(1 if failed else 0)
