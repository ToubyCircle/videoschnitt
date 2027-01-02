# Lieder, die mitten im Stueck einsetzen, muessen im Film genau auf den Schnitten liegen
import numpy as np
RATE = 16000
def sound(path, at, length):
    """Ton als Zahlenreihe; at darf vor dem Anfang liegen."""
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', path, '-map', '0:a', '-ac', '1', '-ar', str(RATE), '-f', 's16le', '-'], capture_output=True).stdout
    a = np.frombuffer(raw, '<i2').astype(float); i = round(at * RATE); return a[i:i + round(length * RATE)]
def kick(a):
    """Lage der Kicks zum halben Sekundenraster in ms (120 Schlaege je Minute)."""
    k = RATE // 200; low = np.convolve(a, np.ones(80) / 80, 'same'); e = np.sqrt(np.add.reduceat(low ** 2, np.arange(0, len(low) // k * k, k)) / k)
    rise = np.maximum(0, np.diff(e, prepend=e[0])); n = len(rise) // 100 * 100; at = int(rise[:n].reshape(-1, 100).sum(0).argmax()) * 5
    return at if at < 250 else at - 500

tap('Videos auswählen'); choose('flug-eins.mp4'); shows('Format des Films', 30); tap('Übernehmen'); check('Aufnahme', shows('/ 0:20,0', 30)); time.sleep(3); tap_tool('Video dazu'); choose('flug-zwei.mp4'); check('Zweite Aufnahme', shows('/ 0:32,0', 30)); time.sleep(3)
# Startszene in der ersten Aufnahme, danach die zweite nach vorn: der Film muss trotzdem mit der Startszene beginnen
for _ in range(9): pull(-900)
pull(900); pull(300); began = where(); tap_tool('Markieren'); pull(250); photo('32-startszene'); tap('Startszene'); tap('Beenden'); print('   Startszene ab', began)
clear(); tap_tool('Reihenfolge'); time.sleep(3); photo('32-reihenfolge'); layout()
g = [b for t, b in screen() if t.split(' / ')[-1] == 'flug-eins.mp4 ziehen']
if g: x, y = str((g[0][0] + g[0][2]) // 2), (g[0][1] + g[0][3]) // 2; shell('input', 'swipe', x, str(y), x, str(y + int(1.2 * (g[0][3] - g[0][1]))), '1200'); time.sleep(2)
photo('32-gezogen'); tap('Übernehmen'); check('Aufnahmen umgeordnet', logged('Reihenfolge flug-zwei.mp4 flug-eins.mp4', 20)); time.sleep(3); takeover(hard=False)
for nr, name in enumerate(('lied.m4a', 'song.mp3')):
    tap('Schnitt'); time.sleep(3); clear(); tap('Musik'); time.sleep(1)
    if nr: tap('Anderes Lied')
    tap('Eigene Datei'); choose(name); check('Takt ' + name, logged('Takt 120', 120)); time.sleep(4)
    if nr: check('Neues Lied: Hinweis auf Neuberechnen', shows('Lied oder Aufnahmen geändert: neu berechnen'))
    clear(); tap_tool('Zum Takt schneiden'); lead = 0
    row = [b for t, b in screen() if t.startswith('Länge höchstens')][0]; shell('input', 'tap', '420', str(row[3] + 55)); time.sleep(1)
    # Einstellungen von zwei Takten: jeder Wechsel bekommt dann einen Uebergang
    b = [b for t, b in screen() if t == 'Schnitttempo'][0]; y = str((b[1] + b[3]) // 2); shell('input', 'tap', str(b[0] + 50 + (b[2] - b[0] - 100) // 3), y); time.sleep(1); print('  ', [t for t, b in screen() if t.startswith(('Länge', 'Schnitte'))])
    if not nr: tap('Weitere Einstellungen') # bleibt danach offen
    way = ['Szenen zufällig gemischt', 'Szenen in der Reihenfolge der Aufnahmen'][nr]; reach(way); tap(way)
    if nr: reach('Zeit bis zur Musik'); slide('Zeit bis zur Musik', 0.12); photo('32-vorlauf'); layout(); said = [t for t, b in screen() if t.startswith('Die Musik setzt')]; print('  ', said); check('Vorlauf waehlbar', bool(said) and 'nach' in said[0]); lead = float(re.search(r'nach ([\d,]+)', said[0])[1].replace(',', '.'))
    tap('Schneiden'); check('Taktschnitt ' + name, logged('Taktschnitt', 120)); time.sleep(4)
    stellen = [(p.split('@')[0], *[int(v) / 1000 for v in p.split('@')[1].split('-')]) for p in [l for l in log() if 'Stellen ' in l][-1].split('Stellen ')[1].split()]
    start = [int(re.search(r'Liedbeginn (\d+)', l)[1]) for l in log() if 'Liedbeginn' in l][-1] / 1000
    print('   Stellen', stellen, [l.split('videoschnitt: ')[1] for l in log() if 'Musik ab' in l]); check('Film beginnt mit der Startszene ' + name, 'eins' in stellen[0][0] and abs(stellen[0][1] - began) < 0.15)
    check('Vorlauf und Reihenfolge ' + name, logged(f'Musik ab {round(lead * 1000)}, ' + ['gemischt', 'der Reihe nach'][nr], 5))
    # Beim ersten Film scheitert ein Durchgang mit Absicht: Der zweite Versuch muss denselben sauberen Film ergeben
    if not nr: shell('setprop', 'debug.gyrocut.stolpern', '1')
    r = export('ton' + str(nr))
    if not nr: check('Zweiter Versuch', any('Neuer Versuch 1 nach Test' in l for l in log())); shell('setprop', 'debug.gyrocut.stolpern', '""')
    if not r: continue
    film, song = sound(f'ton{nr}.mp4', lead + 0.5, 4), sound('ci/' + name, start, 5)
    fit = np.correlate(song, film, 'valid'); best = int(fit.argmax()); shift = 500 - best * 1000 / RATE
    here, there = kick(sound(f'ton{nr}.mp4', lead, 5)), kick(sound('ci/' + name, start, 5))
    info = subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'stream=codec_type,start_time,initial_padding', '-of', 'compact', f'ton{nr}.mp4'], capture_output=True, text=True).stdout.split()
    print(f'   {name} ab {start} s: im Film {shift:.0f} ms zu spaet, Kicks im Film bei {here} ms, im Lied {there} ms neben dem Schnitt', info)
    check('Im Takt ' + name, abs(here) <= 30)
    if lead: quiet, loud = [round(float(np.abs(sound('ton1.mp4', a, b)).mean()), 1) for a, b in ((0, lead - 0.1), (lead + 0.1, 1))]; print('   Ton vor dem Einsatz', quiet, 'danach', loud); check('Vorher still', quiet < 0.02 * loud)

# Beim Ueberblenden laeuft die alte Aufnahme weiter
def scroll_to(name):
    for _ in range(14):
        if [1 for t, b in screen() if t.startswith(name) and b[3] < 2050]: tap_start(name); return
        shell('input', 'swipe', '700', '1700', '700', '1000', '500'); time.sleep(1)
    print('nicht gefunden:', name)
places = stellen
tap('Gestalten'); time.sleep(2); clear(); tap_tool('Theme'); check('Kacheln fuer Themes', logged('Kacheln bereit 27', 90)); time.sleep(3); scroll_to('Sanft'); check('Theme Sanft', logged('Theme Sanft:', 60)); kinds = [int(v) for v in [l for l in log() if 'Theme Sanft' in l][-1].split(':')[-1].split()]
print('   Stellen', places, 'Uebergaenge', kinds); check('Vorschau Sanft', logged('Vorschau bereit', 90)); 
# In der Vorschau kurz vor den Uebergang und darueber hinweg spielen
cut = next(sum(p[2] - p[1] for p in places[:i]) for i in range(1, len(places)) if kinds[i] == 11)
enough = lambda seen: any('Nachlauf laeuft' in l for l in seen)
for attempt in range(3): # langsame Rechner zeigen manchmal nur ein Bild
    for _ in range(9): pull(-900)
    for _ in range(40):
        if where() > cut - 2.6: break
        pull(120)
    print('   Uebergang bei', cut, 'Abspielen ab', where()); clear(); play(9, '27-nachlauf'); seen = [l.split('videoschnitt: ')[1] for l in log() if 'Nachlauf' in l]; print('   Vorschau', where(), seen)
    if enough(seen): break
    print('   Protokoll', *[l[6:240] for l in adb('logcat', '-d').splitlines() if re.search(r' videoschnitt: |CompositionPlayer|ExoPlayerImplInternal|FrameProcess|GlUtil|StuckPlayer', l)][-45:], sep='\n     ')
    time.sleep(4)
if not enough(seen): # beim Abspielen fallen hier zu viele Bilder aus: Schritt fuer Schritt durch den Uebergang ziehen
    for _ in range(9): pull(-900)
    for _ in range(40):
        if where() > cut - 0.5: break
        pull(60)
    clear()
    for _ in range(14):
        pull(40); at = where(); seen = [l.split('videoschnitt: ')[1] for l in log() if 'Nachlauf' in l]
        if enough(seen) or at > cut + 0.8: break
    print('   Von Hand durch den Uebergang bis', at, seen)
check('Nachlauf in der Vorschau', enough(seen))
r = export('sanft'); tails = [l.split('videoschnitt: ')[1] for l in log() if 'Nachlauf' in l]; print('   Export', tails)
if r:
    def still(path, sec):
        raw = subprocess.run(['ffmpeg', '-v', 'error', '-ss', f'{max(0, sec):.3f}', '-i', path, '-frames:v', '1', '-vf', 'scale=160:90', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-'], capture_output=True).stdout
        return np.frombuffer(raw, np.uint8).astype(float)
    at, moving, frozen = 0, [], []
    for i in range(1, len(places)):
        old_name, old_from, old_to = places[i - 1]; at += old_to - old_from
        if kinds[i] != 11 or old_to > (19.3 if 'eins' in old_name else 11.3): continue
        for after in (0.2, 0.3, 0.4):
            now, new = still('sanft.mp4', at + after + 0.01), still('ci/' + places[i][0], places[i][1] + after)
            if np.abs(still('ci/' + old_name, old_to + after) - still('ci/' + old_name, old_to - 0.03)).mean() < 4: continue # dort bewegt sich in der Aufnahme nichts
            for old, out in ((still('ci/' + old_name, old_to + after), moving), (still('ci/' + old_name, old_to - 0.03), frozen)):
                m = np.stack([old, new, np.ones_like(old)], 1); out.append(float(np.abs(now - m @ np.linalg.lstsq(m, now, rcond=None)[0]).mean()))
    print('   Abweichung bei laufendem altem Bild', [round(v, 1) for v in moving], 'bei stehendem', [round(v, 1) for v in frozen])
    check('Altes Bild laeuft weiter', bool(moving) and sum(moving) < 0.6 * sum(frozen))
    for n in range(1): export(f'noch{n}')
    # Das Theme Sanft blendet drei Sekunden lang ins Schwarze, Bild und Ton zugleich
    light = [round(float(still('sanft.mp4', r[0] - back).mean()), 1) for back in (3.6, 1.5, 0.06)]; tone = sound('sanft.mp4', r[0] - 4, 5); loud = [round(float(np.abs(tone[int(a * RATE):int(b * RATE)]).mean()), 1) for a, b in ((0, 0.5), (2.2, 2.7), (3.75, 3.95))]
    print('   Ende: Bild', light, 'Ton', loud); check('Bild klingt aus', light[0] > 40 and light[1] < 0.8 * light[0] and light[2] < 6); check('Ton klingt aus', loud[0] > 100 and loud[1] < 0.8 * loud[0] and loud[2] < 0.12 * loud[0])
    end_with('Ins Weisse', 0.2); w = export('weiss')
    if w: light = [round(float(still('weiss.mp4', w[0] - back).mean()), 1) for back in (2.5, 0.06)]; print('   Ins Weisse', light); check('Eigenes Filmende', light[1] > 235 and light[0] < 200)
    tap('Gestalten'); time.sleep(2); tap_tool('Filmende'); time.sleep(2); check('Vorgabe des Themes angeboten', shows('Wie im Theme: Ins Schwarze, 3,0 Sekunden')); tap('Abbrechen')
    check('Nachlauf im Export', any(int(re.search(r'(\d+) Bilder', l)[1]) >= 12 for l in tails if 'Nachlauf ab' in l))

# Eigenes Theme erstellen, anwenden, bearbeiten und loeschen
used = lambda: [int(v) for v in [l for l in log() if ': Theme ' in l][-1].split(':')[-1].split()]
tap('Gestalten'); time.sleep(2); clear(); tap_tool('Theme'); time.sleep(4); photo('26-themes'); layout()
tap('Eigenes Theme erstellen'); check('Theme zusammenstellen', shows('An Höhepunkten') and shows('Bewegung des Titels: ')); photo('26-eigenes'); layout()
for i, (when, off, on) in enumerate(((w, ('Überblenden',), 'Würfel') for w in ('An Höhepunkten', 'Bei neuen Abschnitten', 'Dazwischen, alle zwei Takte'))):
    tap_start(when); time.sleep(1); left = set(off) | {on}
    if i == 0: photo('26-uebergaenge'); layout()
    for _ in range(12):
        for t, b in screen():
            if t in left and b[3] < 2050 and b[1] > 300: shell('input', 'tap', str(b[0] + 60), str((b[1] + b[3]) // 2)); left.discard(t); time.sleep(0.6)
        if not left: break
        shell('input', 'swipe', '700', '1700', '700', '1100', '500'); time.sleep(1)
    check('Uebergaenge gefunden ' + when, not left); tap('Übernehmen')
photo('26-fertig'); tap_start('Schrift'); tap('Handschrift'); clear(); tap('Speichern')
check('Eigenes Theme gilt', logged('Theme Mein Theme 1:', 60)); kinds = used(); print('   Uebergaenge', kinds); check('Nur der gewaehlte Uebergang', set(kinds) == {0, 17}); check('Vorschau mit eigenem Theme', logged('Vorschau bereit', 90))
shell('am', 'force-stop', APP); shell('am', 'start', '-W', '-n', APP + '/.MainActivity'); time.sleep(6); tap('Gestalten'); time.sleep(2)
tap_tool('Theme'); time.sleep(4); check('Nach Neustart noch da', 'Mein Theme 1' in text()); photo('26-liste')
tap('Mehr zu Mein Theme 1'); tap('Bearbeiten'); time.sleep(1); check('Bearbeiten zeigt die Auswahl', 'Schrift: Handschrift' in text() and 'Würfel' in text()); tap('Abbrechen')
tap_tool('Theme'); time.sleep(3); tap('Mehr zu Mein Theme 1'); tap('Löschen'); time.sleep(1); tap('Löschen'); time.sleep(2); check('Theme geloescht', 'Mein Theme 1' not in text()); tap('Abbrechen')

# Ein Lied von 9 Sekunden reicht fuer den Film nicht: Es muss sich im Takt wiederholen
subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', 'ci/song.mp3', '-t', '9', '-c', 'copy', 'ci/kurz.mp3'], check=True)
adb('push', 'ci/kurz.mp3', '/sdcard/Download/kurz.mp3', timeout=120); shell('am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', 'file:///sdcard/Download/kurz.mp3'); shell('content', 'call', '--uri', 'content://media', '--method', 'scan_volume', '--arg', 'external_primary'); time.sleep(3)
tap('Schnitt'); time.sleep(3); clear(); tap('Musik'); time.sleep(1); tap('Anderes Lied'); tap('Eigene Datei'); choose('kurz.mp3'); check('Takt kurzes Lied', logged('Takt 120', 120)); time.sleep(4)
clear(); tap_tool('Zum Takt schneiden'); check('Wiederholung wird angekuendigt', shows('Das Lied ist kürzer und wiederholt sich im Takt')); photo('35-laenge'); layout()
b = [b for t, b in screen() if t == 'Filmlänge'][0]; shell('input', 'tap', str(b[2] - 45), str((b[1] + b[3]) // 2)); check('Grenze wird erklaert', shows('So lang sind deine Aufnahmen', 10)); print('  ', [t for t, b in screen() if t.startswith('Länge')]); photo('35-grenze'); layout()
tap('Schneiden'); check('Lied springt', logged('Lied springt bei', 120)); print('  ', [l.split('videoschnitt: ')[1] for l in log() if 'Lied springt' in l or 'Musik ab' in l or 'Laengen' in l]); time.sleep(4)
late = [int(re.search(r'Musik ab (\d+)', l)[1]) for l in log() if 'Musik ab' in l][-1] / 1000
r = export('kurz')
if r:
    spots = [(t, kick(sound('kurz.mp4', late + t, 5))) for t in range(0, int(r[0] - late - 5), 3)]; whole = sound('kurz.mp4', late, r[0] - late - 3); parts = [round(float(np.abs(whole[i:i + RATE // 2]).mean())) for i in range(0, len(whole) - RATE // 2, RATE // 2)]
    print('   Kicks neben dem Raster', spots, 'Ton je halbe Sekunde', parts, 'Laenge', r[0]); check('Wiederholung im Takt', len(spots) > 3 and all(abs(k) <= 35 for t, k in spots) and max(k for t, k in spots) - min(k for t, k in spots) <= 10); check('Wiederholung ohne Loch', r[0] > 20 and min(parts) > 0.2 * np.median(parts))

# Tonspur antippen: Sie wird als Kurve gezeigt, und die Lautstaerke laesst sich darin ziehen
tap('Gestalten'); time.sleep(3); dp = int(re.findall(r'(\d+)', shell('wm', 'density'))[-1]) / 160
def spot(dx, dy): x1, y1, x2, y2 = timeline(); return (x1 + x2) // 2 + int(dx * dp), y1 + int(dy * dp)
def verlauf(): found = [re.search(r'Verlauf (\d+) ein (\d+) aus (\d+):(.*)', l) for l in log()]; found = [m for m in found if m]; return (int(found[-1][1]), int(found[-1][2]), int(found[-1][3]), [tuple(int(v) for v in p.split('=')) for p in found[-1][4].split()]) if found else None
def swipe(a, b): shell('input', 'swipe', str(a[0]), str(a[1]), str(b[0]), str(b[1]), '900'); time.sleep(4)
for _ in range(9): pull(-900)
for _ in range(20):
    if where() > late + 6: break
    pull(300)
flat = timeline(); clear(); shell('input', 'tap', *map(str, spot(20, 90))); time.sleep(2); tall = timeline()
check('Tonspur wird gross', tall[3] - tall[1] > flat[3] - flat[1] + 50 * dp and shows('Hier leiser')); check('Ton wird gezeichnet', logged('Tonbild ', 60)); time.sleep(2); photo('36-kurve'); layout()
dip = where() - late; clear(); tap_tool('Hier leiser'); time.sleep(4); v = verlauf(); print('   Abgesenkt bei', dip, v); check('Absenkung', bool(v) and len(v[3]) == 4 and abs(v[3][0][0] / 1000 - dip) < 0.15 and v[3][1][1] == 30); photo('36-leiser'); layout()
r = export('leiser')
if r:
    loud = [round(float(np.abs(sound('leiser.mp4', late + dip + a, 1)).mean())) for a in (-2, 1, 4)]; print('   Pegel davor, darin, danach', loud); check('Absenkung ist zu hoeren', 0.2 < loud[1] / loud[0] < 0.42 and loud[2] > 0.8 * loud[0])
# Punkt setzen und ziehen, ganze Linie ziehen, einblenden
tap('Gestalten'); time.sleep(3)
if 'Hier leiser' not in text(): shell('input', 'tap', *map(str, spot(20, 90))); time.sleep(2)
for _ in range(9): pull(-900)
for _ in range(20):
    if where() > late + 1.5: break
    pull(200)
low = 78 + 20 + (92 if tall[3] - tall[1] > flat[3] - flat[1] + 80 * dp else 60); top = 78 + 27 + 11
clear(); shell('input', 'tap', *map(str, spot(40, low - 20))); time.sleep(4); v = verlauf(); print('   Neuer Punkt', v); check('Punkt auf der Linie', bool(v) and len(v[3]) == 5 and v[3][0][1] == 100 and shows('Punkt löschen')); photo('36-punkt')
clear(); swipe(spot(40, top), spot(40, (top + low - 5) / 2)); v = verlauf(); print('   Gezogen', v); check('Punkt gezogen', bool(v) and len(v[3]) == 5 and 35 <= v[3][0][1] <= 65); photo('36-gezogen')
clear(); tap('Punkt löschen'); time.sleep(4); v = verlauf(); check('Punkt geloescht', bool(v) and len(v[3]) == 4)
clear(); swipe(spot(40, top), spot(40, top + 25)); v = verlauf(); print('   Linie', v); check('Ganze Lautstaerke gezogen', bool(v) and 20 < v[0] < 90 and len(v[3]) == 4); photo('36-linie')
clear(); tap_tool('Wieder gleich laut'); time.sleep(4); v = verlauf(); check('Wieder gleich laut', bool(v) and not v[3])
