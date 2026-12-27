"""Weitere Beispielmusik: 25 Stuecke aus einem gemeinsamen Baukasten. Auch hier ist alles selbst komponiert und synthetisiert."""
import os, re, sys, zlib
import numpy as np
from scipy import signal
import musik as M
from musik import (SR, Song, bass, bass808, bp, clap, crash, drumhit, env, fill, hat, hp, hz, keys, kick, lead, lp, pluck, reese, riser, saw, snare, spicc, strings, supersaw, time)

# ---------- Weitere Instrumente ----------

def string(note, sec, bright=.5, damp=.996):
    """Gezupfte Saite (Karplus-Strong) als rueckgekoppeltes Filter."""
    n = int(sec * SR); period = SR / hz(note); d = int(period - .5); frac = period - .5 - d
    x = np.zeros(n); burst = M.rng.uniform(-1, 1, d + 1); x[:d + 1] = lp(burst, 1500 + 9000 * bright, 1)
    a = np.zeros(d + 3); a[0] = 1; g = damp
    a[d] -= g * .5 * (1 - frac); a[d + 1] -= g * .5; a[d + 2] -= g * .5 * frac
    y = signal.lfilter([1], a, x)
    return y / (np.abs(y).max() + 1e-9) * np.minimum(1, (n - np.arange(n)) / (.03 * SR))

def guitar(note, sec): return string(note, sec + .3, .55, .9965)
def power(note, sec, mute=False):
    """Verzerrte Gitarre: Grundton, Quinte, Oktave, von links und rechts verschieden eingespielt."""
    out = []
    for side in range(2):
        y = sum(string(n + (.04 if side else -.03), sec + .06, .8, .985 if mute else .9985) for n in (note, note + 7, note + 12))
        y = np.tanh(7 * hp(y, 110)); y = lp(hp(y, 120), 4300, 4); y += .5 * bp(y, 1500, 3000)
        out.append(y * env(y.size, .002, .12 if mute else 3, .15 if mute else .9, .04))
    return np.stack(out) * .5

def piano(note, sec):
    n = int((sec + .8) * SR); t = np.arange(n) / SR; f = hz(note); y = np.zeros(n)
    for k in range(1, 9):
        fk = f * k * np.sqrt(1 + .0004 * k * k)
        if fk < 9000: y += np.sin(2 * np.pi * fk * t + k) * np.exp(-t * (1.1 + .55 * k) * (f / 262) ** .5) / k ** 1.25
    y[:400] += .12 * M.rng.normal(size=400) * np.linspace(1, 0, 400)
    return y * env(n, .002, 2, .7, .6) * .6

def square(note, sec, duty=.5):
    n = int((sec + .01) * SR); t = np.arange(n) / SR; f = hz(note) * (1 + .006 * np.sin(2 * np.pi * 6 * t) * (t > .15))
    p = np.cumsum(f) / SR
    return lp(np.where(p % 1 < duty, 1., -1.) - (2 * duty - 1), 7000) * env(n, .002, .25, .55, .01) * .5

def acid(note, sec, cut=900):
    n = int((sec + .02) * SR); t = np.arange(n) / SR; y = saw(hz(note), n); out = np.zeros(n)
    for k, c in enumerate((cut * 3, cut * 1.7, cut)):
        b, a = signal.iirpeak(min(c, 9000), 3, fs=SR)
        w = np.exp(-((t / .05 - k) ** 2)) if k < 2 else 1 - np.exp(-((t / .05) ** 2) / 3)
        out += (lp(y, c) + 1.6 * signal.lfilter(b, a, y)) * w
    return np.tanh(1.5 * out) * env(n, .002, .2, .6, .02) * .7

def wobble(note, sec, rate):
    n = int((sec + .02) * SR); t = np.arange(n) / SR
    y = saw(hz(note), n) + saw(hz(note) * 1.01, n, .3) + np.sign(np.sin(2 * np.pi * hz(note - 12) * t)) * .6
    m = (.5 - .5 * np.cos(2 * np.pi * rate * t)) ** 1.5
    a, b, c = lp(y, 220), bp(y, 250, 900), bp(y, 900, 3800)
    return np.tanh(1.6 * (a + b * m * 1.3 + c * m ** 2 * 1.2 + 1.1 * np.sin(2 * np.pi * hz(note - 12) * t))) * env(n, .004, 1, .9, .02)

def cowbell(note, sec):
    t = time(.35); f = hz(note)
    return np.tanh(2 * bp(np.sign(np.sin(2 * np.pi * f * t)) + np.sign(np.sin(2 * np.pi * f * 1.481 * t)), 500, 5000)) * np.exp(-t / .09) * .7

def bell(note, sec):
    t = time(sec + 1.2); f = hz(note)
    return (np.sin(2 * np.pi * f * t + 2.2 * np.exp(-t / .4) * np.sin(2 * np.pi * f * 3.5 * t)) * np.exp(-t / .6)) * env(t.size, .002, 3, .8, .3) * .6

def marimba(note, sec):
    t = time(.5); f = hz(note)
    return (np.sin(2 * np.pi * f * t) * np.exp(-t / .16) + .35 * np.sin(2 * np.pi * f * 3.93 * t) * np.exp(-t / .035)) * np.minimum(1, (.5 - t) / .05)

def choir(note, sec):
    y = supersaw(note, sec, 3000, a=.18, r=.6, d=3, s=.9, voices=6, spread=.008)
    return bp(y, 450, 900) * 1.2 + bp(y, 1000, 1500) * .6 + .25 * lp(y, 400)

def brass(note, sec):
    n = int((sec + .1) * SR); t = np.arange(n) / SR; y = saw(hz(note), n) + saw(hz(note) * 1.005, n, .4)
    e = np.minimum(1, t / .05)
    return (lp(y, 700) * (1 - e) + lp(y, 3200) * e) * env(n, .02, .25, .7, .09) * .5

def whistle(note, sec):
    n = int((sec + .08) * SR); t = np.arange(n) / SR
    f = hz(note) * (1 + .007 * np.sin(2 * np.pi * 5.5 * t) * np.clip(t / .2 - .6, 0, 1))
    return (np.sin(2 * np.pi * np.cumsum(f) / SR) + .04 * bp(M.rng.normal(size=n), 1500, 4000)) * env(n, .03, 1, .85, .07) * .8

def saws(note, sec): return supersaw(note, sec, 6500, a=.008, r=.15, d=.6, s=.75)
def soft(note, sec): return supersaw(note, sec, 1700, a=.06, r=.4, d=2, s=.85)
def chop(note, sec): return supersaw(note, min(sec, .22), 4200, a=.004, r=.1, d=.12, s=.35)
def warm(note, sec): return bass(note, sec, 380, 1.3)
def sub(note, sec): return bass808(note, sec)
def slap(note, sec):
    y = string(note, min(sec, .4) + .1, .9, .992) * 1.1; b = .5 * bass(note, min(sec, .3), 300, 1); n = min(y.size, b.size)
    y[:n] += b[:n]
    return y
def fat(note, sec): return reese(note, sec)
def stomp(): return drumhit(70, .5) * .9 + np.pad(clap() * .5, (0, max(0, int(.5 * SR) - clap().size)))[:int(.5 * SR)]
def shaker():
    t = time(.09); return hp(M.rng.normal(size=t.size), 6000) * np.sin(np.pi * t / .09) ** 2 * .35
def tom(f=110):
    t = time(.35); return np.sin(2 * np.pi * (f * t + 25 * .03 * (1 - np.exp(-t / .03)))) * np.exp(-t / .1)
def rim(): t = time(.05); return np.sin(2 * np.pi * 1700 * t) * np.exp(-t / .009) * .7 + hp(M.rng.normal(size=t.size), 3000) * np.exp(-t / .004) * .3

KITS = {
    'club': (lambda: kick(1, 50, .36), clap), 'hart': (lambda: np.tanh(2.4 * kick(1.3, 52, .34)), lambda: snare(210, .24, 1.2)),
    'dnb': (lambda: kick(1.2, 54, .28), lambda: snare(205, .22, 1.3)), 'rock': (lambda: kick(1.5, 58, .3), lambda: snare(185, .3, 1.1)),
    'boom': (lambda: lp(kick(.6, 52, .34), 5000), lambda: lp(snare(180, .24, .9), 6500)), 'gross': (lambda: drumhit(58, 1.2), lambda: drumhit(105, .6)),
    'chip': (lambda: square(33, .09) * 1.2 + kick(.5, 60, .15)[:int(.1 * SR)], lambda: snare(240, .12, 1)), 'stampf': (stomp, clap)}

# ---------- Komposition ----------

MINOR, MAJOR, DORIAN, PHRYG = (0, 2, 3, 5, 7, 8, 10), (0, 2, 4, 5, 7, 9, 11), (0, 2, 3, 5, 7, 9, 10), (0, 1, 3, 5, 7, 8, 10)

def pitch(key, scale, degree): return key + 12 * (degree // 7) + scale[degree % 7]

def chord(key, scale, degree, seventh, centre=62):
    out = []
    for k in (0, 2, 4, 6)[:4 if seventh else 3]:
        n = pitch(key, scale, degree + k)
        while n < centre - 6: n += 12
        while n > centre + 6: n -= 12
        out.append(n)
    return sorted(set(out))

RHYTHMS = [[(0, 1.5), (1.5, .5), (2, 1), (3, 1)], [(0, 1), (1, .5), (1.5, 1), (2.5, .5), (3, 1)], [(0, .75), (.75, .75), (1.5, 1), (2.5, .5), (3, .5), (3.5, .5)],
           [(0, 2), (2, 1), (3, 1)], [(.5, .5), (1, .5), (1.5, 1.5), (3, 1)], [(0, .5), (.5, .5), (1, 1), (2, .5), (2.5, .5), (3, 1)], [(0, 3), (3, .5), (3.5, .5)]]

def melody(r, key, scale, prog, busy):
    """Acht Takte aus zwei Motiven, Form A A' B A''; betonte Toene liegen im Akkord."""
    pool = RHYTHMS if busy else [RHYTHMS[i] for i in (0, 3, 6)]
    ideas = [(pool[r.integers(len(pool))], r.integers(-2, 3, 8)) for _ in range(3)]
    out, place = [], 7
    for bar in range(8):
        rhythm, steps = ideas[(0, 1, 0, 1, 2, 1, 0, 2)[bar]]
        tones = [prog[bar % len(prog)] % 7 + k for k in (0, 2, 4)]
        for i, (b, l) in enumerate(rhythm):
            place = int(np.clip(place + steps[i % 8], 4, 13))
            if b % 2 == 0 or l >= 1:
                place = min((t + 7 * o for t in tones for o in (0, 1, 2) if 4 <= t + 7 * o <= 13), key=lambda x: (abs(x - place), x))
            out.append((bar, b, place, l))
        if bar in (3, 7): out[-1] = (*out[-1][:3], 4 - out[-1][1])
    return [(bar, b, pitch(key, scale, p), l) for bar, b, p, l in out]

def steps(p):
    """'x--.' -> Zeichen, Beginn in Schlaegen, Dauer in Schlaegen."""
    return [(m[0][0], m.start() / 4, len(m[0]) / 4) for m in re.finditer(r'[^.\-]-*', p)]

FORMS = {
    'drop': [('intro', 8), ('auf', 8), ('voll', 16), ('ruhe', 8), ('auf', 4), ('voll', 16), ('ende', 4)],
    'kurz': [('intro', 4), ('halb', 8), ('voll', 16), ('ruhe', 4), ('voll', 12), ('ende', 4)],
    'lied': [('intro', 4), ('halb', 8), ('voll', 8), ('halb', 8), ('voll', 8), ('ruhe', 4), ('voll', 8), ('ende', 2)],
    'steig': [('intro', 8), ('halb', 8), ('auf', 8), ('voll', 12), ('ende', 4)],
    'direkt': [('voll', 8), ('halb', 8), ('voll', 16), ('ruhe', 4), ('voll', 12), ('ende', 2)]}
# Welche Stimmen in welchem Teil spielen: Flaeche, Begleitung, Bass, Schlagzeug (0 bis 2), Melodie, Arpeggio
PARTS = {'intro': (1, .7, 0, 0, 0, .6), 'halb': (1, 1, .9, 1, 0, .7), 'auf': (1, .9, .5, 1, 0, 1), 'voll': (.8, 1, 1, 2, 1, .9), 'ruhe': (1, .6, 0, 0, .7, .8), 'ende': (1, .6, 0, 0, 0, .5)}

def build(name, spec, folder):
    g = dict(scale=MINOR, prog=(0, 5, 2, 6), seventh=False, per=1, kit='club', k=['x...x...x...x...'], s=['....x.......x...'], h=['..x...x...x...x.'], o=[], perc=[], percs=shaker,
             bass=None, basspat=['r---r---r---r---'], comp=None, comppat=['x---------------'], lead=None, busy=True, up=0, arp=None, arppat='0120312021302312', pad=soft, form='drop', swing=0,
             duck=.5, echo=.4, loud=-13.8, mix={}, rev={}, bassoct=-24, tail=.9)
    g.update(spec)
    M.rng = np.random.default_rng(zlib.crc32(name.encode())); r = np.random.default_rng(zlib.crc32(name.encode()) + g.get('seed', 0))
    form = FORMS[g['form']]; bars = sum(n for _, n in form)
    s = Song(g['bpm'], bars, g['swing']); key, scale, beat = g['key'], g['scale'], s.beat
    snd = {'k': KITS[g['kit']][0](), 's': KITS[g['kit']][1]()}
    tune = melody(r, key + 12, scale, [g['prog'][b // g['per'] % len(g['prog'])] for b in range(8)], g['busy']) if g['lead'] else []
    bar0 = 0
    for part, length in form:
        pad, comp, low, drum, tuneful, arp = PARTS[part]
        for i in range(length):
            bar = bar0 + i; deg = g['prog'][bar // g['per'] % len(g['prog'])]
            ch = chord(key, scale, deg, g['seventh']); root = pitch(key, scale, deg) + g['bassoct']
            while root < 28: root += 12
            while root > 45: root -= 12
            if g['pad'] and pad and bar % g['per'] == 0:
                for n in ch: s.put('pad', g['pad'](n, 4 * g['per'] * beat), bar, 0, .5 * pad)
            if g['comp'] and comp:
                for c, b, l in steps(g['comppat'][bar % len(g['comppat'])]):
                    if g['comp'] is power: s.put('comp', power(root + 12 if root < 34 else root, l * beat, c == 'm'), bar, b, comp)
                    else:
                        notes = ch if c == 'x' else [ch[int(c) % len(ch)] + 12 * (int(c) // len(ch))] if c.isdigit() else ch[1:]
                        for q, n in enumerate(notes): s.put('comp', g['comp'](n, l * beat * g['tail']), bar, b + (.012 * q if g['comp'] in (guitar, piano) else 0), .75 * comp, (q - 1) * .2)
            if g['bass'] and low:
                for c, b, l in steps(g['basspat'][bar % len(g['basspat'])]):
                    n = root + {'r': 0, 'o': 12, '5': 7, '7': 10, '3': 3 if scale[2] == 3 else 4}.get(c, 0)
                    if g['bass'] is wobble: y = wobble(n, l * beat, {'r': 2, 'o': 4, '5': 3, '7': 1, '3': 6}[c] / beat)
                    else: y = g['bass'](n, l * beat * .95)
                    s.put('bass', y, bar, b, low)
            if drum:
                last = i == length - 1 and length > 2
                p = lambda key_: g[key_][bar % len(g[key_])] if g[key_] else ''
                for c, b, l in steps(p('k')): s.put('kick', snd['k'], bar, b, 1 if c == 'x' else .6)
                if drum > 1 or part == 'halb':
                    for c, b, l in steps(p('s')): s.put('snare', snd['s'], bar, b, 1 if c == 'x' else .25)
                for c, b, l in steps(p('h')): s.put('hat', hat(), bar, b, (.55 if c == 'x' else .3) * r.uniform(.85, 1.1), .15)
                if drum > 1:
                    for c, b, l in steps(p('o')): s.put('hat', hat(True), bar, b, .4, -.15)
                    for c, b, l in steps(p('perc')): s.put('perc', g['percs'](), bar, b, .8 if c == 'x' else .5, .35)
                if last and part in ('auf', 'voll', 'halb'):
                    if part == 'auf': fill(s, bar, snd)
                    else:
                        for q, b in enumerate((2.5, 3, 3.25, 3.5, 3.75)): s.put('snare', snd['s'], bar, b, .35 + .12 * q)
            if g['arp'] and arp:
                for q, c in enumerate(g['arppat']):
                    if c != '.': s.put('arp', g['arp'](ch[int(c) % len(ch)] + 12 * (1 + int(c) // len(ch)), .3), bar, q * 4 / len(g['arppat']), .5 * arp, .5 * (-1) ** q)
            if tuneful:
                for b0, b, n, l in tune:
                    if b0 == i % 8: s.put('lead', g['lead'](n + 12 * g['up'], l * beat * .95), bar, b, tuneful)
        if part == 'auf': s.put('fx', riser(min(length, 4) * 4 * beat), bar0 + length - min(length, 4), 0, .6)
        if bar0 and part in ('voll', 'ruhe', 'ende'): s.put('fx', crash(), bar0, 0, .8)
        bar0 += length
    for b, d in (('pad', 1.1), ('comp', .7 if g['comp'] not in (power, guitar, piano) else .15), ('bass', .7), ('arp', .4), ('lead', .25)): s.duck(b, min(.85, g['duck'] * d), .2)
    if 'arp' in s.bus: s.echo('arp', .75, g['echo'])
    if 'lead' in s.bus: s.echo('lead', .75, g['echo'] * .8)
    levels = {'kick': 1, 'snare': .68, 'hat': .42, 'perc': .4, 'bass': .55, 'pad': .5, 'comp': .5, 'arp': .34, 'lead': .42, 'fx': .42}; levels.update(g['mix'])
    rev = {'pad': .35, 'comp': .25, 'arp': .4, 'lead': .38, 'snare': .15, 'perc': .2, 'fx': .4}; rev.update(g['rev'])
    # Jede Stimme auf gleiche Lautstaerke bringen, dann gelten die Pegel fuer alle Stuecke gleich
    want = {'pad': .11, 'comp': .13, 'arp': .09, 'lead': .13, 'bass': .22}
    for b, w in want.items():
        if b in s.bus:
            e = (s.bus[b] ** 2).mean(0); loud = np.sqrt(np.mean(np.sort(e[::50])[-e[::50].size // 3:]) + 1e-12); s.bus[b] *= w * 1.7 / loud
    s.master(rev, levels, f'{folder}/{name}.m4a', g['loud'])
    first = 0
    for part, n in form:
        if part == 'voll' and first: break
        if part == 'voll': break
        first += n
    return first

S = {}
S['luftschacht'] = dict(bpm=174, key=53, prog=(0, 5, 3, 4), seventh=True, kit='dnb', k=['x.........x.....', 'x......x..x.....'], s=['....x..g.g..x..g'], h=['x.x.x.x.x.x.x.x.'], bass=warm, basspat=['r-----o---r---5-'], comp=keys, comppat=['x-----x-------..'], lead=whistle, busy=False, arp=pluck, arppat='01230123')
S['vollgas'] = dict(bpm=176, key=52, scale=PHRYG, prog=(0, 0, 1, 0), kit='dnb', k=['x.........x.....', 'x..x......x...x.'], s=['....x.......x...', '....x..g..g.x.g.'], h=['xgxgxgxgxgxgxgxg'], bass=lambda n, l: np.tanh(2 * reese(n, l, 8)), basspat=['r--r--r-o--r5-r-', 'r--r--r-7--r--o-'], comp=chop, comppat=['..x.....x.......'], lead=lead, pad=choir, duck=.6, mix={'bass': .62})
S['mitternacht'] = dict(bpm=128, key=50, prog=(0, 0, 5, 6), per=2, kit='hart', h=['..x...x...x...x.'], o=['..x...x...x...x.'], perc=['x..x..x.x..x..x.'], percs=rim, bass=warm, basspat=['..rr..rr..rr..rr'], arp=pluck, arppat='0.1.20.10.2.1021', comp=chop, comppat=['x..x..x.........', '...x..x...x.....'], duck=.75)
S['strandbar'] = dict(bpm=112, key=55, scale=MAJOR, prog=(0, 4, 5, 3), kit='club', k=['x...x...x...x...'], s=['....x.......x...'], h=['..x...x...x...x.'], perc=['x.xxx.xxx.xxx.xx'], bass=warm, basspat=['r--r--r-..o-5-..'], comp=marimba, comppat=['x..x..x...x.x...', '0..1..2..3..2.1.'], lead=whistle, form='kurz', echo=.3, duck=.6)
S['kontrollraum'] = dict(bpm=132, key=48, scale=PHRYG, prog=(0, 0, 0, 1), per=2, kit='hart', h=['xgxgxgxgxgxgxgxg'], o=['..x...x...x...x.'], bass=acid, basspat=['r.ror.r7r.rorr5.', 'r.ror.r7o.r.r3r.'], bassoct=-12, pad=choir, comp=chop, comppat=['................', '..........x.....'], perc=['....x.......x..x'], percs=rim, duck=.6, mix={'bass': .5})
S['goldene_stunde'] = dict(bpm=122, key=57, scale=DORIAN, prog=(0, 3, 4, 3), seventh=True, k=['x...x...x...x...'], h=['..x...x...x..gx.'], perc=['x.gxx.gxx.gxx.gx'], bass=warm, basspat=['r-....r.o-....5-', 'r-....r.o-..7-5-'], comp=keys, comppat=['x-..x-....x-..x-', '..x-..x-....x---'], lead=keys, busy=False, up=0, form='drop', duck=.65)
S['horizont'] = dict(bpm=138, key=57, prog=(0, 5, 2, 6), k=['x...x...x...x...'], o=['..x...x...x...x.'], h=['xgxgxgxgxgxgxgxg'], bass=warm, basspat=['..rr..rr..rr..rr'], comp=chop, comppat=['x..x..x.x..x..x.'], lead=saws, busy=False, up=0, arp=pluck, arppat='0123210301232103', pad=saws, duck=.75, rev={'lead': .5})
S['aufstieg'] = dict(bpm=136, key=54, prog=(5, 6, 0, 0), o=['..x...x...x...x.'], h=['..x...x...x...x.'], bass=warm, basspat=['..ro..ro..ro..r5'], lead=lead, arp=saws, arppat='0.12.0.12.0.1.2.', pad=strings, comp=piano, comppat=['x-----x-----x---'], duck=.7, form='steig')
S['erdrutsch'] = dict(bpm=140, key=53, scale=PHRYG, prog=(0, 0, 1, 0), kit='hart', k=['x..........x....', 'x.....x...x.....'], s=['........x.......'], h=['x.x.x.x.x.x.xxxx'], bass=wobble, basspat=['r---o-3-r---7---', 'r-o-r---3-3-o---'], comp=brass, comppat=['x...............', '................'], lead=lead, busy=False, pad=choir, duck=.5, mix={'bass': .72, 'lead': .28})
S['grosses_feld'] = dict(bpm=150, key=56, scale=MAJOR, prog=(3, 4, 5, 0), seventh=True, kit='club', k=['x.....x...x.....', 'x..x......x..x..'], s=['........x.......'], h=['x.x.x.x.x.xxx.x.'], bass=sub, basspat=['r-----r---r-----'], comp=saws, comppat=['x---..x-..x---..', 'x--x--x-..x-x-x-'], lead=square, arp=bell, arppat='0.2.1.3.', duck=.8, mix={'comp': .75})
S['asphalt'] = dict(bpm=140, key=52, prog=(0, 5, 2, 6), kit='rock', k=['x.....x.x.......', 'x.....x.x..x....'], s=['....x.......x...'], h=['x.x.x.x.x.x.x.x.'], bass=lambda n, l: bass(n, l, 900, 2.4), basspat=['r-r-r-r-r-r-r-r-'], comp=power, comppat=['x-----m-m-x-m-m-', 'x---x-m-m-x-----'], lead=lambda n, l: np.tanh(3 * lead(n, l)) * .6, pad=None, form='lied', duck=.15, echo=.3, mix={'comp': .8})
S['volldampf'] = dict(bpm=168, key=57, scale=MAJOR, prog=(0, 4, 5, 3), kit='rock', k=['x.....x...x.....', 'x..x......x..x..'], s=['....x.......x...'], h=['x.x.x.x.x.x.x.x.'], o=['x...............'], bass=lambda n, l: bass(n, l, 1000, 2.2), basspat=['r-r-r-r-r-r-r-r-'], comp=power, comppat=['x-x-x-x-x-x-x-x-', 'x---x-x-x-x-x-x-'], lead=lead, pad=None, form='direkt', duck=.1, echo=.25, mix={'comp': .8})
S['nachtfahrt'] = dict(bpm=110, key=52, prog=(0, 3, 5, 6), kit='rock', k=['x.......x.......', 'x.......x.x.....'], s=['....x.......x...'], h=['x.x.x.x.x.x.x.x.'], bass=lambda n, l: bass(n, l, 600), basspat=['rrorrrorrrorrror'], lead=lead, busy=False, arp=pluck, arppat='0120120120120123', pad=soft, comp=chop, comppat=['..x...x...x...x.'], form='lied')
S['arcade'] = dict(bpm=125, key=60, scale=MAJOR, prog=(0, 5, 3, 4), kit='chip', k=['x...x...x...x...', 'x...x..xx...x...'], s=['....x.......x...'], h=['..x...x...x...x.'], bass=lambda n, l: square(n + 12, l, .5), basspat=['r-o-r-o-r-o-r-o-', 'r-o-5-o-r-o-5-7-'], lead=lambda n, l: square(n, l, .25), arp=lambda n, l: square(n, .07, .125), arppat='0123012301230123', pad=None, comp=lambda n, l: square(n, l, .5), comppat=['x-..x-..x-..x-..'], form='direkt', duck=.2, echo=.3)
S['hinterhof'] = dict(bpm=92, key=55, scale=DORIAN, prog=(0, 3, 0, 4), seventh=True, kit='boom', k=['x.....x...x.....', 'x..x......xx....'], s=['....x.......x..g'], h=['x.x.x.x.x.xgx.x.'], bass=warm, basspat=['r--.r-..5-r-..7-', 'r--...r-o-....5-'], comp=piano, comppat=['x-....x-........', '..x-......x-..x-'], lead=brass, busy=False, pad=None, form='kurz', swing=.16, duck=.3)
S['goldkette'] = dict(bpm=145, key=49, scale=PHRYG, prog=(0, 1, 0, 5), per=2, kit='club', k=['x......x..x.....', 'x.....x.......x.'], s=['........x.......'], h=['x.x.x.xxx.x.xxxx', 'x.xxx.x.xxx.x.x.'], bass=sub, basspat=['r------r--o-----', 'r-----r-------3-'], comp=brass, comppat=['x-..x-....x-....', '................'], lead=bell, arp=None, pad=choir, form='kurz', duck=.4, mix={'bass': .68})
S['drift'] = dict(bpm=130, key=53, scale=PHRYG, prog=(0, 0, 1, 0), kit='hart', k=['x...x...x...x...', 'x...x..xx...x.x.'], s=['....x.......x...'], h=['x.xxx.xxx.xxx.xx'], bass=lambda n, l: np.tanh(3 * bass808(n, l)), basspat=['r--r--r-r--r--o-', 'r--r--r-3--r--7-'], lead=cowbell, busy=True, pad=choir, comp=None, form='direkt', duck=.6, mix={'bass': .72, 'lead': .55})
S['titanen'] = dict(bpm=120, key=50, prog=(0, 5, 2, 6), kit='gross', k=['x.....x...x.....', 'x..x..x...x.x...'], s=['....x.......x.x.'], h=['x.xxx.xxx.xxx.xx'], comp=lambda n, l: spicc(n), comppat=['x.xxx.xxx.xxx.xx'], bass=brass, basspat=['r-------r---r---'], bassoct=-12, lead=brass, busy=False, pad=strings, arp=None, form='steig', duck=.1, loud=-14.3, rev={'comp': .4, 'lead': .5, 'kick': .25, 'snare': .3}, mix={'comp': .7, 'kick': .85})
S['weite'] = dict(bpm=76, key=55, scale=MAJOR, prog=(0, 4, 5, 3), seventh=True, kit='gross', k=['x...............', 'x.........x.....'], s=['........g.......'], h=['................'], comp=piano, comppat=['0-1-2-3-2-1-2-3-'], bass=warm, basspat=['r---------------'], lead=whistle, busy=False, pad=strings, form='kurz', duck=.05, loud=-15.5, rev={'comp': .55, 'pad': .5, 'lead': .6}, mix={'comp': .75, 'kick': .4}, tail=1.6)
S['countdown'] = dict(bpm=100, key=48, scale=PHRYG, prog=(0, 0, 1, 0), per=2, kit='gross', k=['x.......x.......', 'x...x...x...x.x.'], s=['............x...'], h=['x...x...x...x...', 'x.x.x.x.x.x.x.x.'], comp=lambda n, l: spicc(n), comppat=['0.0.0.1.0.0.2.1.'], bass=fat, basspat=['r---------------'], lead=strings, busy=False, pad=strings, arp=None, perc=['..x...x...x...x.'], percs=tom, form='steig', duck=.1, loud=-14.5, rev={'comp': .4, 'perc': .4})
S['lagerfeuer'] = dict(bpm=104, key=55, scale=MAJOR, prog=(0, 3, 5, 4), kit='stampf', k=['x.......x.......'], s=['....g.......g...'], h=[], perc=['x.gxx.gxx.gxx.gx'], bass=warm, basspat=['r-----r-5---r---'], comp=guitar, comppat=['0-2-1-2-0-2-1-2-', '0-2-1-3-2-1-2-1-'], lead=whistle, busy=False, pad=None, form='lied', duck=.05, echo=.2, loud=-14.8, mix={'comp': .95}, tail=1.4)
S['wanderlust'] = dict(bpm=116, key=57, scale=MAJOR, prog=(0, 4, 5, 3), kit='stampf', k=['x...x...x...x...'], s=['....x.......x...'], h=['..x...x...x...x.'], perc=['xgxgxgxgxgxgxgxg'], bass=warm, basspat=['r---r---r---5---'], comp=guitar, comppat=['x-..x-xxx-..x-xx', 'x-..x-xxx-x-x-xx'], lead=marimba, arp=None, pad=soft, form='lied', duck=.15, echo=.2, mix={'comp': .9, 'lead': .55, 'pad': .3})
S['sonnendeck'] = dict(bpm=108, key=52, scale=DORIAN, prog=(0, 3, 0, 4), seventh=True, kit='rock', k=['x..x......x..x..', 'x.....x...x.....'], s=['....x..g.g..x...'], h=['xgxgxgxgxgxgxgxg'], o=['......x.......x.'], bass=slap, basspat=['r..or.r...7.5.o.', 'r..or.r.3.5.7.o.'], comp=chop, comppat=['..x...x.x.....x.', '..x...x...x.x...'], lead=brass, pad=None, form='direkt', duck=.15, echo=.25)
S['karneval'] = dict(bpm=98, key=57, prog=(0, 5, 2, 6), kit='club', k=['x...x...x...x...'], s=['...x..x....x..x.'], h=['x.x.x.x.x.x.x.x.'], perc=['x..x..x.x..x..x.'], percs=rim, bass=sub, basspat=['r--r--r-r--r--o-'], comp=marimba, comppat=['..x...x...x...x.', '0..1..2...3.2.1.'], lead=square, arp=pluck, arppat='0.1.2.1.', form='direkt', duck=.5, echo=.3, mix={'lead': .34})
S['regentag'] = dict(bpm=78, key=53, scale=MAJOR, prog=(1, 4, 0, 5), seventh=True, kit='boom', k=['x......xx.......', 'x.........x.....'], s=['....x.......x...'], h=['x.x.x.x.x.x.x.xg'], bass=warm, basspat=['r-----..5-r-....'], comp=piano, comppat=['x---..x-....x---', 'x-----....x-..x-'], lead=bell, busy=False, pad=soft, form='kurz', swing=.2, duck=.3, loud=-15.3, mix={'pad': .3, 'lead': .3})

if __name__ == '__main__':
    out, names = sys.argv[1], sys.argv[2:] or list(S)
    for n in names: print(n, S[n]['bpm'], 'Hoehepunkt ab Takt', build(n, S[n], out), flush=True)
