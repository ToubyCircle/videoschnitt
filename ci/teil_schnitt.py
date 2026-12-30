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
tap('Gestalten'); tap_tool('Übergang'); time.sleep(3); layout(); photo('7-kacheln'); check('Kacheln bereit', shows('Hineinzoomen')); tap_tile('Überblenden'); check('Uebergang gewaehlt', shows('Nochmals abspielen'))
# Uebergang mehrmals aendern, waehrend zuletzt schon der naechste Clip lief: Bis zum Schnitt darf keine fremde Bearbeitung zu sehen sein
odd = {}
def back_to_first(name): # der harte Schnitt ist die erste Kachel, tap_tile schiebt nur nach rechts
    if name != 'Harter Schnitt': return
    y = str([b for t, b in screen() if t == 'Nochmals abspielen'][0][1] - 100)
    for _ in range(8): shell('input', 'swipe', '250', y, '950', y, '150')
    time.sleep(1)
for way in ('1', '0'): # zuerst zum Vergleich wie frueher mit demselben Player
    shell('settings', 'put', 'global', 'gyrocut_alt', way); clear()
    for name in ('Harter Schnitt', 'Hineinzoomen', 'Harter Schnitt', 'Schwenk seitlich', 'Harter Schnitt', 'Überblenden'): back_to_first(name); tap_tile(name); time.sleep(3); photo('7-w' + way + '-' + name.split()[0])
    odd[way] = [l[-110:] for l in log() if 'Falsche Wirkung' in l]; print('   Anlauf', way, [l[-50:] for l in log() if 'Anlauf zum' in l])
print('   Derselbe Player', odd['1']); print('   Frischer Player', odd['0']); check('Nach dem Aendern keine fremde Bearbeitung', not odd['0']); photo('7-uebergang-geaendert')
tap('Fertig')
tap_tool('Filter'); time.sleep(2); photo('7-filter'); tap_tile('Kräftig'); check('Staerke des Filters', shows('Stärke des Filters: 100 %')); tap('Fertig'); photo('7-uebergang')
# Farben von Hand: der Regler wirkt sofort, ohne dass die Vorschau neu laedt
for _ in range(30): # sicher im gewaehlten Clip, nicht kurz davor
    if where() > 21: break
    pull(80)
print('   Farben bei', where()); time.sleep(3); tap_tool('Farben'); time.sleep(3); layout(); photo('8-farben-licht'); check('Farben offen', shows('Belichtung: 0') and shows('Einzelfarben'))
tap('Farbe'); time.sleep(1); colourful = shade(); clear()
bar = [b for t, b in screen() if t == 'Sättigung' and b[2] - b[0] > 500][0]
shell('input', 'swipe', str((bar[0] + bar[2]) // 2), str((bar[1] + bar[3]) // 2), str(bar[0] + 5), str((bar[1] + bar[3]) // 2), '900'); time.sleep(3)
grey = shade(); photo('8-farben-grau')
# Noch einmal ziehen und schon waehrenddessen messen: so lange der Finger liegt, wird nicht neu geladen
clear(); drag = subprocess.Popen(['adb', 'shell', 'input', 'swipe', str(bar[0] + 5), str((bar[1] + bar[3]) // 2), str((bar[0] + bar[2]) // 2), str((bar[1] + bar[3]) // 2), '9000']); time.sleep(7.5); half = shade(); drag.wait(); check('Wirkt beim Ziehen', max(half) - min(half) > 12)
time.sleep(3); shell('input', 'swipe', str((bar[0] + bar[2]) // 2), str((bar[1] + bar[3]) // 2), str(bar[0] + 5), str((bar[1] + bar[3]) // 2), '900'); time.sleep(4)
for wait in range(6): # die letzte Fassung laedt nach dem Loslassen, auf langsamen Rechnern dauert das
    grey = shade()
    if max(grey) - min(grey) < 8: break
    time.sleep(3)
print('  ', [l.split('videoschnitt: ')[-1][:160] for l in log()][-6:]); check('Regler wirkt', shows('Sättigung: -100') and max(grey) - min(grey) < 8 < max(colourful) - min(colourful))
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
deselect(); pull(-700)
for _ in range(20): # nicht ueber der Ueberblendung bei 20,0
    if where() > 21.3: break
    pull(100)
tap_tool('Text'); shell('input', 'text', 'FLUG'); time.sleep(1); tap('Übernehmen')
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
heard = [l.split('videoschnitt: ')[1] for l in log() if 'Ton ab' in l]; print('  ', heard)
# Das Lied setzt mitten im Stueck ein und muss am Filmanfang trotzdem laut sein
check('Ton in der Vorschau', any(int(re.search(r'uebersprungen (\d+)', h)[1]) > 3000 and int(re.search(r'Ton ab (\d+)', h)[1]) < 1500 and h.endswith('Pegel 100') for h in heard))
play(4, '11-takt-spielt')
total = re.search(r'/ (\d+):(\d\d),(\d)', text())
seconds = int(total[1]) * 60 + int(total[2]) + int(total[3]) / 10 if total else 0
print('   Filmlaenge', seconds)
tap('Export'); [pull(-900) for _ in range(4)]; fullscreen('30-voll-quer', True); tap('Vollbild beenden'); time.sleep(3); check('Vollbild beendet', shows('Film erstellen') and shows('Zeitleiste')); photo('30-danach')
clear(); ends = [] # kurz vor Schluss losspielen, auch gleich nach einem Neuaufbau der Vorschau: der Film muss jedes Mal das Ende erreichen
for k, part in enumerate((0.80, 0.82, 0.84, 0.79, 0.81, 0.83, 0.80, 0.82, 0.78, 0.81)):
    for _ in range(3): # ein Tippen geht auf dem langsamen Rechner auch einmal verloren
        b = [b for t, b in screen() if t.split(' / ')[-1] == 'Vor- und zurückspulen'][0]; shell('input', 'tap', str(int(b[0] + (b[2] - b[0]) * part)), str((b[1] + b[3]) // 2)); time.sleep(2)
        if where() < seconds - 0.3: break
    if k > 1: tap_tool('Format'); tap(['Quer 16:9', 'Hoch 9:16'][k % 2]); tap('Übernehmen'); time.sleep(4)
    at = where(); tap('Abspielen'); time.sleep(6); ends.append((at, where()))
print('   Kurz vor Schluss', ends, 'von', seconds, [l.split('videoschnitt: ')[1] for l in log() if 'haengt' in l]); check('Spielt immer bis zum Ende', all(e >= seconds - 0.15 for a, e in ends))
tap_tool('Format'); tap('Hoch 9:16'); tap('Übernehmen'); time.sleep(3); photo('12-hoch')
fullscreen('30-voll-hoch', False); shell('input', 'keyevent', '4'); time.sleep(3); check('Zurueck beendet das Vollbild', shows('Film erstellen'))
r = export('takt', '30 fps')
if r: print('   Bilder je Sekunde', dense('takt.mp4')); check('30 fps', 26 <= dense("takt.mp4") <= 37)
if r:
    check('Laenge Taktschnitt', seconds > 7 and abs(r[0] - seconds) < 0.4)
    check('Hochformat steht aufrecht', r[1:3] == (720, 1280))
    # Und nicht auf dem Kopf: gegen dieselbe Stelle der Aufnahme halten
    def grey(path, sec, vf): return [b for b in subprocess.run(['ffmpeg', '-v', 'error', '-ss', str(sec), '-i', path, '-frames:v', '1', '-vf', vf + ',scale=36:64,format=gray', '-f', 'rawvideo', '-'], capture_output=True).stdout]
    films_at = [g for g in (grey('takt.mp4', t, 'null') for t in (4.3, 5.3, 6.3, 7.3)) if len(g) == 2304 and sum(g) > 40 * 2304]; like = {} # davor liegt der Titel auf Schwarz
    for n, f in (('richtig', ''), ('kopfueber', ',hflip,vflip'), ('links', ',transpose=1'), ('rechts', ',transpose=2')):
        like[n] = min([sum(abs(a - b) for a, b in zip(film, seen)) / 2304 for v, long in (('flug-eins.mp4', 39), ('flug-zwei.mp4', 23)) for t in range(long) for seen in [grey('ci/' + v, t / 2, 'crop=ih*9/16:ih' + f)] for film in films_at] or [999])
    print('   Abstand zur Aufnahme', {n: round(v, 1) for n, v in like.items()}); check('Hochformat richtig herum', len(films_at) > 0 and min(like, key=like.get) == 'richtig')
    check('Musik ist zu hoeren', r[3] > -40)
    light = [sum(c) / 3 for c in frames('takt.mp4')]
    print('   Helligkeit', [round(v) for v in light[:12]])
    check('Titel am Anfang', light[1] < 60 < max(light[4:12]))
tap('Gestalten'); clear(); tap_tool('Theme'); layout(); photo('12-themes'); tap_start('Störung'); check('Theme gewechselt', logged('Vorschau bereit', 60)); play(5, '12-stoerung')
film_now = films()
tap('Aufnahmen'); time.sleep(3)
for _ in range(9): pull(-900)
clip_tap(20); check('Markierung antippbar', shows('Markierung löschen')); photo('13-markierung'); layout(); tap('Markierung löschen'); time.sleep(2)
tap('Schnitt'); check('Hinweis auf Aenderung', shows('Lied oder Aufnahmen geändert: neu berechnen')); photo('13-veraltet')
clear(); tap('Lied oder Aufnahmen geändert: neu berechnen'); check('Neu berechnet', logged('Taktschnitt', 120)); time.sleep(4)
check('Hinweis weg', 'neu berechnen' not in text()); film_now = films(); check('Film nach Neuberechnung', seconds_of(film_now) > 7)
tap_tool('Zum Takt schneiden'); print('  ', wanted_length); check('Einstellungen behalten', shows(wanted_length)); layout()
# Ganz ruhiger Schnitt: der Regler nennt die Dauer einer Einstellung
bar = [b for t, b in screen() if t == 'Schnitttempo'][0]; shell('input', 'swipe', str((bar[0] + bar[2]) // 2), str((bar[1] + bar[3]) // 2), str(bar[2] - 5), str((bar[1] + bar[3]) // 2), '900'); time.sleep(2)
pace = [t for t, b in screen() if t.startswith('Schnitte: ')]; print('  ', pace); check('Kaum Schnitte waehlbar', bool(pace) and pace[0].startswith('Schnitte: fast keine, etwa alle')); photo('23-ruhig')
clear(); tap('Schneiden'); check('Ruhiger Taktschnitt', logged('Taktschnitt', 120)); calm = [int(l.split('Taktschnitt ')[1]) for l in log() if 'Taktschnitt ' in l]; print('   Teile', calm); check('Wenige Teile', calm and calm[-1] <= 4)
# Schnellster Schnitt, aber mit Mindestlaenge
time.sleep(4); tap_tool('Zum Takt schneiden')
def slide(name, share):
    b = [b for t, b in screen() if t == name][0]; y = str((b[1] + b[3]) // 2)
    shell('input', 'swipe', str((b[0] + b[2]) // 2), y, str(int(b[0] + share * (b[2] - b[0]))), y, '900'); time.sleep(2)
slide('Schnitttempo', 0.01); slide('Mindestlänge', 0.25)
least = [t for t, b in screen() if t.startswith('Mindestlänge je Clip')]; often = [t for t, b in screen() if t.startswith('Schnitte: ')]; print('  ', least, often); layout(); photo('24-mindest')
number = float(re.search(r'([\d,]+) Sekunden', least[0])[1].replace(',', '.')); check('Mindestlaenge waehlbar', 1 <= number <= 9 and least[0].split(': ')[1] in often[0])
clear(); tap('Schneiden'); check('Schnitt mit Mindestlaenge', logged('Laengen', 120)); cuts = [int(x) for x in [l for l in log() if 'Laengen' in l][-1].split('Laengen ')[1].split()]; print('  ', cuts); check('Kein Clip unter der Mindestlaenge', bool(cuts) and min(cuts) >= number * 1000 - 5)
# Beginn im Lied und hoechstes Tempo selbst waehlen
time.sleep(4); tap_tool('Zum Takt schneiden'); slide('Mindestlänge', 0)
for _ in range(2): shell('input', 'swipe', '540', '1500', '540', '700', '400'); time.sleep(1)
shell('input', 'swipe', '540', '1500', '540', '700', '400'); time.sleep(1)
strong = [t for t, b in screen() if t.startswith('Das Lied beginnt bei')]; photo('31-staerkste'); print('   Staerkste Stelle', strong); check('Bild auch bei der staerksten Stelle', bool(strong) and shows('Beginn im Lied'))
# Verschieben von Hand schaltet die staerkste Stelle ab
slide('Beginn im Lied', 0.5); slide('Höchste Geschwindigkeit', 0); photo('31-liedbeginn'); layout()
said = [t for t, b in screen() if t.startswith('Das Lied beginnt bei')]; print('  ', said); check('Beginn im Lied waehlbar', bool(said)); check('Tempo begrenzbar', shows('Höchstens 2-fache Geschwindigkeit'))
clear(); tap('Anhören'); check('Beginn anhoeren', logged('Liedbeginn angehoert', 20) and shows('Stopp')); tap('Stopp')
tap('Schneiden'); check('Schnitt ab gewaehlter Stelle', logged('Taktschnitt', 120)); got = [l for l in log() if ', Tempo bis' in l][-1]; print('  ', got)
m = re.search(r'bei (\d+):(\d\d),(\d)', said[0]) if said else None; asked_at = int(m[1]) * 60 + int(m[2]) + int(m[3]) / 10 if m else -9
check('Lied setzt dort ein', asked_at > 1 and abs(int(re.search(r'Liedbeginn (\d+)', got)[1]) / 1000 - asked_at) < 0.12); check('Hoechstens doppelt so schnell', float(got.split('Tempo bis ')[1]) <= 2)
# Den Beginn spaeter im Feld Musik aendern: dasselbe Bild, und danach laesst sich der Schnitt neu berechnen
time.sleep(4); clear(); tap_tool('Musik'); time.sleep(1); b = [b for t, b in screen() if t == 'Lautstärke']; print('   Lautstaerke', b)
shell('input', 'swipe', '540', '2050', '540', '1500', '400'); time.sleep(1); photo('36-beginn-spaeter'); layout()
now = [t for t, b in screen() if t.startswith('Das Lied beginnt bei')]; print('  ', now); check('Bild im Feld Musik', bool(now) and shows('Beginn im Lied') and now[0].split(',')[0] == said[0].split(',')[0])
tap('Takt früher'); time.sleep(2); later = [t for t, b in screen() if t.startswith('Das Lied beginnt bei')]; print('  ', later); check('Beginn verschoben', bool(later) and later != now)
clear(); tap('Fertig'); time.sleep(2); tap('Lied oder Aufnahmen geändert: neu berechnen'); check('Neu ab der neuen Stelle', logged('Taktschnitt', 120)); got = [l for l in log() if ', Tempo bis' in l][-1]; print('  ', got)
m = re.search(r'bei (\d+):(\d\d),(\d)', later[0]); check('Neuer Beginn uebernommen', abs(int(re.search(r'Liedbeginn (\d+)', got)[1]) / 1000 - (int(m[1]) * 60 + int(m[2]) + int(m[3]) / 10)) < 0.12)
