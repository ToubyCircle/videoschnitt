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

tap('Videos auswählen'); choose('flug-eins.mp4'); shows('Format des Films', 30); tap('Übernehmen'); check('Aufnahme', shows('/ 0:20,0', 30)); time.sleep(3); takeover()
for nr, name in enumerate(('lied.m4a', 'song.mp3')):
    tap('Schnitt'); time.sleep(3); clear(); tap('Musik'); time.sleep(1)
    if nr: tap('Anderes Lied')
    tap('Eigene Datei'); choose(name); check('Takt ' + name, logged('Takt 120', 120)); time.sleep(4)
    clear(); tap_tool('Zum Takt schneiden'); tap('Schneiden'); check('Taktschnitt ' + name, logged('Ton ab', 120)); time.sleep(4)
    start = [int(re.search(r'uebersprungen (\d+)', l)[1]) for l in log() if 'Ton ab' in l][-1] / 1000
    r = export('ton' + str(nr))
    if not r: continue
    film, song = sound(f'ton{nr}.mp4', 0.5, 4), sound('ci/' + name, start, 5)
    fit = np.correlate(song, film, 'valid'); best = int(fit.argmax()); shift = 500 - best * 1000 / RATE
    here, there = kick(sound(f'ton{nr}.mp4', 0, 5)), kick(sound('ci/' + name, start, 5))
    info = subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'stream=codec_type,start_time,initial_padding', '-of', 'compact', f'ton{nr}.mp4'], capture_output=True, text=True).stdout.split()
    print(f'   {name} ab {start} s: im Film {shift:.0f} ms zu spaet, Kicks im Film bei {here} ms, im Lied {there} ms neben dem Schnitt', info)
    check('Im Takt ' + name, abs(here) <= 30)
