"""Rechnet die Beispielmusik der App. Alles ist hier selbst komponiert und synthetisiert, es stecken keine fremden Aufnahmen darin."""
import subprocess, sys
import numpy as np
from scipy import signal

SR = 44100
rng = np.random.default_rng(7)
hz = lambda n: 440 * 2 ** ((n - 69) / 12)

def lp(x, f, order=2): return signal.sosfilt(signal.butter(order, min(f, 20000), fs=SR, output='sos'), x, axis=-1)
def hp(x, f, order=2): return signal.sosfilt(signal.butter(order, f, 'high', fs=SR, output='sos'), x, axis=-1)
def bp(x, a, b): return signal.sosfilt(signal.butter(2, (a, b), 'band', fs=SR, output='sos'), x, axis=-1)
def time(sec): return np.arange(int(sec * SR)) / SR

def saw(f, n, start=0.0):
    """Saegezahn ohne hoerbare Spiegelfrequenzen (PolyBLEP)."""
    dt = np.broadcast_to(np.asarray(f, float) / SR, n)
    p = (start + np.cumsum(dt)) % 1
    y = 2 * p - 1
    a, b = p < dt, p > 1 - dt
    t = p[a] / dt[a]; y[a] -= 2 * t - t * t - 1
    t = (p[b] - 1) / dt[b]; y[b] -= t * t + 2 * t + 1
    return y

def env(n, a, d, s, r):
    """Huellkurve; n enthaelt das Ausklingen."""
    t = np.arange(n) / SR
    hold = max(0.001, n / SR - r)
    e = np.minimum(1, t / max(a, 1e-4)) * (s + (1 - s) * np.exp(-np.maximum(0, t - a) / max(d, 1e-3)))
    return e * np.where(t < hold, 1, np.maximum(0, 1 - (t - hold) / max(r, 1e-3)) ** 2)

# ---------- Instrumente ----------

def kick(punch=1.0, low=48, length=.42):
    t = time(length)
    y = np.sin(2 * np.pi * (low * t + 110 * .028 * (1 - np.exp(-t / .028)))) * np.exp(-t / (length * .38))
    y = np.tanh(1.8 * y) * np.minimum(1, (length - t) / .03)
    y[:220] += punch * .5 * rng.normal(size=220) * np.linspace(1, 0, 220) ** 2
    return y

def snare(tone=190, length=.26, bright=1.0):
    t = time(length)
    body = np.sin(2 * np.pi * (tone * t + 2.2 * (1 - np.exp(-t / .012)))) * np.exp(-t / .055)
    noise = hp(rng.normal(size=t.size), 1400) * np.exp(-t / (length * .3)) * .45 * bright
    return np.tanh(1.5 * (body * .8 + noise)) * np.minimum(1, (length - t) / .02)

def clap():
    t = time(.3)
    e = sum(np.where(t >= d, np.exp(-(t - d) / .008), 0) for d in (0, .011, .022)) + np.where(t >= .03, np.exp(-(t - .03) / .07), 0)
    return bp(rng.normal(size=t.size), 900, 5200) * e * .8

def hat(open_=False):
    t = time(.3 if open_ else .07)
    return hp(rng.normal(size=t.size), 7500, 4) * np.exp(-t / (.09 if open_ else .017)) * .5

def crash():
    t = time(2.6)
    return hp(rng.normal(size=t.size), 4200) * np.exp(-t / .7) * .45

def riser(sec):
    t = time(sec); x = t / sec
    n = rng.normal(size=t.size)
    y = sum(bp(n, f, f * 1.8) * np.exp(-((x - k / 7) * 6) ** 2) for k, f in enumerate(np.geomspace(300, 9000, 8)))
    return y * x ** 1.5 * .7 + .12 * np.sin(2 * np.pi * np.cumsum(180 * 2 ** (2.5 * x)) / SR) * x ** 2

def supersaw(note, sec, cut=5000, a=.01, r=.12, d=.5, s=.7, voices=5, spread=.0045):
    n = int((sec + r) * SR)
    out = np.zeros((2, n))
    for i in range(voices):
        k = i / (voices - 1) * 2 - 1
        y = saw(hz(note) * (1 + spread * k), n, rng.random())
        out += np.outer([1 - .5 * max(0, k), 1 + .5 * min(0, k)], y)
    return lp(out / voices, cut) * env(n, a, d, s, r)

def pluck(note, sec=.5, bright=6000, dark=900):
    n = int(sec * SR); t = np.arange(n) / SR
    y = saw(hz(note), n) * .6 + saw(hz(note) * 1.004, n, .3) * .4
    e = np.exp(-t / .055)
    return (lp(y, bright) * e + lp(y, dark) * (1 - e)) * env(n, .002, .16, 0, .05)

def bass(note, sec, cut=500, drive=1.6, sub=.8):
    n = int((sec + .02) * SR); t = np.arange(n) / SR
    y = lp(saw(hz(note), n), cut) + lp(saw(hz(note) * 1.006, n, .4), cut) * .6
    return np.tanh(drive * (y * .6 + sub * np.sin(2 * np.pi * hz(note) * t))) * env(n, .004, .4, .75, .02)

def reese(note, sec, wob=0):
    n = int((sec + .03) * SR); t = np.arange(n) / SR
    y = saw(hz(note) * .993, n) + saw(hz(note) * 1.007, n, .5) + .5 * saw(hz(note + 12) * 1.003, n, .2)
    m = .5 + .5 * np.sin(2 * np.pi * wob * t - np.pi / 2) if wob else np.full(n, .5)
    y = lp(y, 260) * (1 - m) + lp(y, 1500) * m
    return np.tanh(1.3 * y + .9 * np.sin(2 * np.pi * hz(note - 12 if note > 40 else note) * t)) * env(n, .005, .5, .8, .03)

def bass808(note, sec, slide=0):
    n = int((sec + .08) * SR); t = np.arange(n) / SR
    f = hz(note) * 2 ** (slide / 12 * np.clip((t - sec * .55) / .12, 0, 1)) + 60 * np.exp(-t / .02)
    return np.tanh(2.2 * np.sin(2 * np.pi * np.cumsum(f) / SR)) * env(n, .002, .9, .35, .08)

def keys(note, sec):
    """E-Piano mit zwei FM-Paaren."""
    n = int((sec + .5) * SR); t = np.arange(n) / SR; f = hz(note)
    y = np.sin(2 * np.pi * f * t + 1.1 * np.exp(-t / .35) * np.sin(2 * np.pi * f * t)) + .18 * np.exp(-t / .06) * np.sin(2 * np.pi * f * 7 * t)
    return y * env(n, .003, .9, .25, .5) * (1 + .12 * np.sin(2 * np.pi * 4.6 * t))

def lead(note, sec, glide=None):
    n = int((sec + .1) * SR); t = np.arange(n) / SR
    f = hz(note) * (1 + .005 * np.sin(2 * np.pi * 5.3 * t) * np.clip((t - .18) / .2, 0, 1))
    if glide is not None: f = f * 2 ** ((glide - note) / 12 * np.exp(-t / .035))
    y = saw(f, n) * .5 + np.sign(np.sin(2 * np.pi * np.cumsum(f) / SR)) * .22
    return lp(y, 3600) * env(n, .008, .5, .65, .1)

def drumhit(low=62, length=1.1):
    t = time(length)
    y = np.sin(2 * np.pi * (low * t + 40 * .04 * (1 - np.exp(-t / .04)))) * np.exp(-t / .28)
    return np.tanh(1.6 * y) + lp(rng.normal(size=t.size), 420) * np.exp(-t / .05) * 1.2

def strings(note, sec, cut=2600): return supersaw(note, sec, cut, a=.12, r=.5, d=2, s=.85, voices=6, spread=.006)
def spicc(note): return supersaw(note, .13, 3200, a=.006, r=.09, d=.1, s=.3, voices=4, spread=.005)

# ---------- Mischpult ----------

class Song:
    def __init__(self, bpm, bars, swing=0):
        self.beat, self.bars, self.swing = 60 / bpm, bars, swing
        self.n = int((bars * 4 * self.beat + 2.5) * SR)
        self.bus = {}
        self.kicks = []

    def at(self, bar, beat):
        b = bar * 4 + beat
        if self.swing and abs(beat * 4 % 2 - 1) < .01: b += self.swing / 4
        return int(b * self.beat * SR)

    def put(self, bus, sound, bar, beat, gain=1.0, pan=0.0):
        t = self.bus.setdefault(bus, np.zeros((2, self.n)))
        s = np.atleast_2d(sound) * gain
        if s.shape[0] == 1: s = np.vstack([s * min(1, 1 - pan), s * min(1, 1 + pan)])
        a = self.at(bar, beat); e = min(self.n, a + s.shape[1])
        if a < self.n: t[:, a:e] += s[:, :e - a]
        if bus == 'kick': self.kicks.append(a)

    def duck(self, bus, depth, sec=.22):
        if bus not in self.bus: return
        g = np.ones(self.n); m = int(sec * SR); shape = 1 - depth * (1 - np.linspace(0, 1, m)) ** 1.6
        for k in self.kicks: e = min(self.n, k + m); g[k:e] = np.minimum(g[k:e], shape[:e - k])
        self.bus[bus] *= g

    def echo(self, bus, beats, amount, times=4):
        x = self.bus[bus]; d = int(beats * self.beat * SR); wet = np.zeros_like(x)
        for i in range(1, times + 1):
            wet[:, i * d:] += (x[::-1] if i % 2 else x)[:, :self.n - i * d] * amount ** i
        self.bus[bus] = x + hp(lp(wet, 4500), 250)

    def master(self, rev, levels, path, loud=-13.5):
        t = time(2.4)
        ir = np.stack([hp(lp(rng.normal(size=t.size), 6500), 250) * np.exp(-t / .55) for _ in range(2)])
        ir /= np.sqrt((ir ** 2).sum(1, keepdims=True))
        mix, send = np.zeros((2, self.n)), np.zeros((2, self.n))
        for b, x in self.bus.items():
            mix += x * levels.get(b, 1)
            send += x * levels.get(b, 1) * rev.get(b, 0)
        mix += signal.fftconvolve(send, ir, axes=1)[:, :self.n]
        mix = hp(mix, 28)
        # Pegel angleichen, Spitzen weich begrenzen
        for _ in range(3):
            power = np.sqrt((hp(mix, 80) ** 2).mean(0)); w = int(3 * SR)
            c = np.cumsum(power ** 2); blocks = (c[w::SR] - c[:-w:SR][:len(c[w::SR])]) / w
            level = 10 * np.log10(np.sort(blocks)[-max(1, len(blocks) // 2):].mean())
            mix *= 10 ** ((loud - level) / 20)
            peak = np.abs(mix).max(0); need = np.minimum(1, .89 / np.maximum(peak, 1e-9)); look = 220
            from scipy.ndimage import minimum_filter1d, uniform_filter1d
            g = uniform_filter1d(minimum_filter1d(need, 2 * look + 1), look)
            slow = minimum_filter1d(need, 4410); g = np.minimum(g, .6 * g + .4 * uniform_filter1d(slow, 4410))
            mix = np.clip(mix * g, -.891, .891)
        fade = int(2 * SR); mix[:, -fade:] *= np.linspace(1, 0, fade) ** 1.5
        pcm = (mix.T * 32767).astype('<i2').tobytes()
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 's16le', '-ar', str(SR), '-ac', '2', '-i', '-', '-c:a', 'aac', '-b:a', '96k', '-movflags', '+faststart', path], input=pcm, check=True)
        print(path, 'Sekunden %.0f' % (self.n / SR), 'Pegel %.1f' % level, 'Spitze %.2f' % np.abs(mix).max(), 'Seite/Mitte %.2f' % (np.std(mix[0] - mix[1]) / np.std(mix[0] + mix[1])))

def drums(s, bar, k=(), sn=(), hats=(), opens=(), snd=None, hv=.5):
    for b in k: s.put('kick', snd['k'], bar, b)
    for b in sn: s.put('snare', snd['s'], bar, b)
    for b in hats: s.put('hat', hat(), bar, b, hv * (1 if b % 1 == 0 else .7) * rng.uniform(.85, 1.1), .15)
    for b in opens: s.put('hat', hat(True), bar, b, hv * .8, -.15)

def fill(s, bar, snd):
    for i in range(16): s.put('snare', snd['s'], bar, i / 4, .15 + .5 * i / 16)

eighth, sixteenth = [i / 2 for i in range(8)], [i / 4 for i in range(16)]

# ---------- Stuecke ----------

def sturzflug(path):
    """Drum and Bass, 174: langes Intro, zwei Drops."""
    s = Song(174, 72); snd = {'k': kick(1.2, 52, .3), 's': snare(200, .24, 1.2)}
    chords = [(45, [57, 60, 64, 67]), (41, [57, 60, 65, 69]), (48, [55, 60, 64, 67]), (43, [55, 59, 62, 67])]
    mel = [(0, 76, 1.5), (1.5, 74, .5), (2, 72, 1), (3, 71, 1), (4, 69, 2), (6, 72, 1), (7, 74, 1), (8, 76, 1.5), (9.5, 79, .5), (10, 76, 2), (12, 74, 3), (15, 71, 1)]
    for bar in range(72):
        root, ch = chords[bar // 2 % 4]
        drop, brk = 16 <= bar < 36 or 48 <= bar < 68, 36 <= bar < 48
        if bar % 2 == 0:
            for n in ch: s.put('pad', supersaw(n, 8 * s.beat, 1800 if drop else 3000, a=.08, r=.4, d=3, s=.8), bar, 0, .5)
        if not drop and bar >= 4 and bar < 68:
            for i in range(8): s.put('arp', pluck((ch + [ch[0] + 12])[[0, 2, 4, 1, 3, 2, 4, 3][i]] + 12, .4, 4000 + 200 * (bar % 16)), bar, i / 2, .55, .4 * (-1) ** i)
        if drop:
            drums(s, bar, (0, 2.5) if bar % 2 == 0 else (0, 1.75, 2.5), (1, 3), eighth, (), snd, .45)
            for b in (1.75, 2.25, 3.75): s.put('snare', snd['s'], bar, b, .16)
            for i, (b, l) in enumerate([(0, 1.4), (1.5, .9), (2.5, 1.4)]): s.put('bass', reese(root - 12 + (12 if i == 1 and bar % 4 == 3 else 0), l * s.beat, [0, 5.8, 2.9][i]), bar, b)
        elif 8 <= bar < 14: drums(s, bar, (0, 2.5), (), eighth, (), snd, .3)
        if bar in (14, 15, 46, 47): fill(s, bar, snd)
        if bar in (12, 44): s.put('fx', riser(16 * s.beat), bar, 0, .6)
        if bar in (0, 16, 36, 48, 68): s.put('fx', crash(), bar, 0)
        if (bar - 16) % 8 == 0 and (24 <= bar < 36 or 48 <= bar < 68) or bar == 40:
            for k in (0, 1):
                for i, (b, n, l) in enumerate(mel): s.put('lead', lead(n, l * s.beat), bar + 4 * k, b, .8 if drop else .5)
    s.duck('pad', .6, .16); s.duck('bass', .5, .1); s.echo('arp', .75, .45); s.echo('lead', .75, .35)
    s.master({'pad': .35, 'arp': .4, 'lead': .35, 'snare': .1, 'fx': .4}, {'kick': 1, 'snare': .75, 'hat': .5, 'bass': .5, 'pad': .5, 'arp': .4, 'lead': .34, 'fx': .5}, path)

def abendlicht(path):
    """House, 124: warm und treibend."""
    s = Song(124, 52); snd = {'k': kick(.8, 50, .36), 's': clap()}
    chords = [(41, [60, 64, 67, 69]), (43, [59, 62, 67, 71]), (45, [60, 64, 67, 71]), (40, [59, 62, 64, 67])]
    for bar in range(52):
        root, ch = chords[bar % 4]
        full, brk = 8 <= bar < 24 or 32 <= bar < 48, 24 <= bar < 32
        if bar < 50 and not brk: drums(s, bar, (0, 1, 2, 3), (1, 3) if bar >= 4 else (), sixteenth if full else (), (.5, 1.5, 2.5, 3.5) if bar >= 4 else (), snd, .4)
        for b, l in ((0, .35), (.75, .35), (1.5, .6), (2.75, .35), (3.5, .4)) if not brk else ((0, 3.6),):
            for n in ch: s.put('chord', supersaw(n, l * s.beat, 1200 + 90 * min(bar, 24) if not brk else 2600, a=.006, r=.18, d=.25 if not brk else 3, s=.4 if not brk else .8), bar, b, .5)
        if full or bar >= 48:
            for b, n in ((.5, 0), (1.5, 0), (2.25, 12), (2.5, 0), (3.5, 7 if bar % 2 else 12)): s.put('bass', bass(root - 12 + n, .38 * s.beat, 700), bar, b)
        if bar >= 16 and (full or brk):
            for i, k in enumerate((0, 3, 2, 1, 3, 2)): s.put('arp', pluck(ch[k] + 12, .45, 5200), bar, i * .75 if i < 5 else 3.5, .6, .5 * (-1) ** i)
        if bar in (28, 30): s.put('fx', riser(8 * s.beat), bar, 0, .3 if bar == 28 else .7)
        if bar == 31: fill(s, bar, snd)
        if bar in (8, 16, 24, 32, 48): s.put('fx', crash(), bar, 0, .8)
    s.duck('chord', .7, .3); s.duck('bass', .6, .2); s.duck('arp', .4, .25); s.echo('arp', .75, .5)
    s.master({'chord': .3, 'arp': .45, 'snare': .15, 'fx': .4}, {'kick': 1, 'snare': .6, 'hat': .42, 'bass': .55, 'chord': .75, 'arp': .4, 'fx': .4}, path)

def neonkurve(path):
    """Synthwave, 100: Achtelbass und singende Leadstimme."""
    s = Song(100, 40); snd = {'k': kick(.9, 50, .4), 's': np.pad(snare(175, .34, 1.1), (0, 100))}
    chords = [(38, [57, 62, 65]), (34, [58, 62, 65]), (41, [57, 60, 65]), (36, [55, 60, 64])]
    mel = {0: [(0, 74, 1.5), (1.5, 77, .5), (2, 81, 2)], 1: [(0, 82, 1), (1, 81, 1), (2, 77, 2)], 2: [(0, 76, 1.5), (1.5, 77, .5), (2, 79, 1), (3, 81, 1)], 3: [(0, 79, 3), (3, 76, 1)],
           4: [(0, 74, 1.5), (1.5, 77, .5), (2, 84, 2)], 5: [(0, 82, 1.5), (1.5, 81, .5), (2, 82, 2)], 6: [(0, 81, 1), (1, 79, 1), (2, 77, 1), (3, 76, 1)], 7: [(0, 79, 1), (1, 76, 1), (2, 72, 2)]}
    for bar in range(40):
        root, ch = chords[bar % 4]
        full, brk = 8 <= bar < 20 or 24 <= bar < 38, 20 <= bar < 24
        for n in ch: s.put('pad', supersaw(n, 4 * s.beat, 2200, a=.05, r=.4, d=3, s=.8), bar, 0, .6)
        if bar < 38: 
            for i in range(8): s.put('bass', bass(root + (12 if i % 4 == 3 else 0), .42 * s.beat, 420 + 60 * min(bar, 12)), bar, i / 2, 1 if not brk else .6)
        if 4 <= bar < 38 and not brk: drums(s, bar, (0, 2) if bar % 2 == 0 else (0, 2, 2.5), (1, 3), eighth, (3.5,) if bar % 4 == 3 else (), snd, .45)
        if bar % 8 == 7 and full:
            for i, b in enumerate((2, 2.5, 2.75, 3, 3.25, 3.5, 3.75)): s.put('snare', snd['s'], bar, b, .35 + .08 * i)
        if 4 <= bar < 38:
            for i in range(16): s.put('arp', pluck(ch[i % 3] + 12 * (1 + (i // 3) % 2), .3, 3500), bar, i / 4, .4, .6 * (-1) ** (i // 2))
        if full:
            prev = None
            for b, n, l in mel[(bar - 8) % 8]: s.put('lead', lead(n, l * s.beat, prev), bar, b); prev = n
        if bar == 22: s.put('fx', riser(8 * s.beat), bar, 0, .6)
        if bar in (4, 8, 20, 24, 38): s.put('fx', crash(), bar, 0, .8)
    s.duck('pad', .4); s.duck('bass', .45, .16); s.echo('arp', .75, .4); s.echo('lead', .75, .4)
    s.master({'pad': .4, 'arp': .3, 'lead': .4, 'snare': .35, 'fx': .4}, {'kick': 1, 'snare': .75, 'hat': .4, 'bass': .62, 'pad': .5, 'arp': .28, 'lead': .42, 'fx': .45}, path)

def nachtflug(path):
    """Trap, 140 im halben Tempo: 808 und dunkle Glocken."""
    s = Song(140, 48); snd = {'k': kick(1.1, 50, .3), 's': clap() * 1.1 + np.pad(snare(210, .26, 1), (0, max(0, clap().size - snare(210, .26, 1).size)))[:clap().size] * .6}
    chords = [(37, [61, 64, 68]), (33, [57, 61, 64]), (40, [59, 64, 68]), (35, [59, 63, 66])]
    bell = [(0, 0), (.75, 2), (1.5, 1), (2.5, 2), (3.25, 1)]
    for bar in range(48):
        root, ch = chords[bar // 2 % 4]
        full = 8 <= bar < 24 or 32 <= bar < 46
        if bar % 2 == 0:
            for n in ch: s.put('pad', strings(n - 12, 8 * s.beat, 1500), bar, 0, .6)
        for b, k in bell: s.put('bell', keys(ch[k] + 12 + (12 if bar % 4 == 3 and k == 2 else 0), .5), bar, b, .8, .3 if k == 1 else -.2)
        if full:
            kk = ((0, 1.75), (.5, 3.25))[bar % 2] if bar % 4 < 2 else ((0, .75, 2.75), (1.5,))[bar % 2]
            drums(s, bar, kk, (2,), (), (), snd)
            for i, b in enumerate(kk): s.put('bass', bass808(root - 12 + (12 if root < 36 else 0), 1.3 * s.beat, 12 if bar % 4 == 3 and i == 1 else 0), bar, b)
            step = 0
            while step < 4:
                roll = bar % 2 == 1 and 3 <= step < 3.5 or bar % 4 == 2 and 1 <= step < 1.5
                s.put('hat', hat(), bar, step, .5 * rng.uniform(.6, 1), .2); step += 1 / 6 if roll else .5 if step % 1 == 0 and bar % 4 == 0 else .25
                step = round(step * 12) / 12
        elif bar >= 4: drums(s, bar, (), (2,) if bar < 46 else (), eighth, (), snd, .3)
        if bar in (30,): s.put('fx', riser(8 * s.beat), bar, 0, .6)
        if bar in (8, 24, 32, 46): s.put('fx', crash(), bar, 0, .7)
    s.duck('pad', .5); s.duck('bell', .25); s.echo('bell', .75, .4)
    s.master({'pad': .4, 'bell': .5, 'snare': .2, 'fx': .4}, {'kick': .95, 'snare': .7, 'hat': .5, 'bass': .6, 'pad': .5, 'bell': .32, 'fx': .4}, path)

def gipfel(path):
    """Filmmusik, 90: wird Schritt fuer Schritt groesser."""
    s = Song(90, 40)
    chords = [(38, [57, 62, 65]), (34, [58, 62, 65]), (41, [57, 60, 65]), (36, [55, 60, 64])]
    theme = [(0, 69, 2), (2, 74, 2), (4, 77, 3), (7, 76, 1), (8, 72, 2), (10, 77, 2), (12, 76, 2), (14, 72, 2)]
    for bar in range(40):
        root, ch = chords[bar % 4]
        level = 0 if bar < 8 else 1 if bar < 16 else 2 if bar < 24 else 0 if bar < 28 else 3 if bar < 38 else 0
        for n in [root] + ch + ([ch[0] + 12, ch[2] + 12] if level == 3 else []): s.put('str', strings(n, 4 * s.beat, 1400 + 700 * level), bar, 0, .5 + .1 * level)
        if bar < 38:
            for i in range(8 if level < 2 else 16):
                b = i / (2 if level < 2 else 4)
                s.put('spic', spicc([ch[0], ch[1], ch[2], ch[1]][i % 4] + (12 if level else 0)), bar, b, (.55 if b % 1 else .85) * (.6 + .15 * level), .3)
        if level >= 1:
            for b in ((0, 2.5, 3) if level == 1 else (0, 1.5, 2, 3, 3.5)): s.put('kick', drumhit(), bar, b, 1 if b == 0 else .6)
        if level >= 2:
            for b in (1, 3): s.put('snare', drumhit(110, .6), bar, b, .8)
        if level == 3:
            for i in range(16): s.put('hat', hat(), bar, i / 4, .4 if i % 4 else .7)
        if bar in (8, 16, 28, 32):
            for i, (b, n, l) in enumerate(theme):
                s.put('lead', strings(n, l * s.beat, 3800), bar, b, .9); s.put('lead', strings(n - 12, l * s.beat, 1800), bar, b, .8)
                if level == 3: s.put('lead', strings(n + 12, l * s.beat, 5000), bar, b, .5)
        if bar == 26: s.put('fx', riser(8 * s.beat), bar, 0, .8)
        if bar in (16, 28, 38): s.put('fx', crash(), bar, 0); s.put('fx', drumhit(45, 2.2), bar, 0, 1.2)
        if bar == 27:
            for i in range(12): s.put('snare', drumhit(100, .5), bar, 1 + i / 4, .2 + .06 * i)
    s.master({'str': .5, 'spic': .4, 'lead': .5, 'kick': .25, 'snare': .35, 'fx': .4}, {'kick': .8, 'snare': .6, 'hat': .3, 'str': .5, 'spic': .55, 'lead': .55, 'fx': .5}, path, -14.5)

def sonntag(path):
    """Lo-Fi, 84: E-Piano und weiches Schlagzeug."""
    s = Song(84, 32, swing=.18); snd = {'k': lp(kick(.3, 50, .34), 3500), 's': lp(snare(180, .22, .8), 5000)}
    chords = [(41, [57, 60, 64, 67]), (40, [55, 59, 62, 67]), (38, [57, 60, 65, 64]), (43, [53, 59, 62, 69])]
    mel = [[(0.5, 76, .5), (1, 79, 1), (2.5, 76, 1)], [(1, 74, .5), (1.5, 71, 1.5)], [(.5, 72, .5), (1, 74, .5), (1.5, 77, 1.5)], [(1, 76, 1), (2, 74, .5), (2.5, 71, 1)]]
    for bar in range(32):
        root, ch = chords[bar % 4]
        for i, n in enumerate(ch): s.put('keys', keys(n, 1.6 * s.beat), bar, .02 * i, .7, (i - 1.5) * .25); s.put('keys', keys(n, 1.1 * s.beat), bar, 2.5 + .02 * i, .45, (i - 1.5) * .25)
        if 4 <= bar < 30 and not 16 <= bar < 18:
            drums(s, bar, (0, 1.75, 2.5) if bar % 2 else (0, 2.5), (1, 3), eighth, (), snd, .3)
        if bar >= 4: 
            for b, n, l in ((0, 0, 1.4), (1.75, 0, .5), (2.5, 7, 1.2)): s.put('bass', lp(bass(root - 12 + n + (12 if root < 40 else 0), l * s.beat, 260, 1.1), 700), bar, b)
        if 8 <= bar < 16 or 20 <= bar < 30:
            for b, n, l in mel[bar % 4]: s.put('mel', keys(n + (12 if bar >= 20 and bar % 8 >= 4 else 0), l * s.beat), bar, b, .7, .1)
    s.bus['crackle'] = lp(np.where(rng.random((2, s.n)) > .9997, rng.normal(size=(2, s.n)), 0), 5000) * .8
    s.duck('keys', .35, .3); s.echo('mel', .75, .35)
    s.master({'keys': .25, 'mel': .4, 'snare': .15}, {'kick': .9, 'snare': .6, 'hat': .35, 'bass': .6, 'keys': .42, 'mel': .38, 'crackle': .35}, path, -15)

if __name__ == '__main__':
  out = sys.argv[1]
  for f in (sturzflug, abendlicht, neonkurve, nachtflug, gipfel, sonntag):
      if len(sys.argv) < 3 or f.__name__ in sys.argv[2:]: f(out + '/' + f.__name__ + '.m4a')
