"""Composes Laqta's own looping songs from scratch with numpy. Usage: make_music.py path/to/ffmpeg"""
import subprocess, sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import numpy as np

SR = 32000
OUT = Path(__file__).resolve().parent.parent / "src/main/resources/laqta-music"
A4 = 440.0
def f(n): return A4 * 2 ** ((n - 69) / 12)
def t(d): return np.arange(int(SR * d)) / SR
def saw(freq, d, top=14):
    x = t(d); return sum(np.sin(2 * np.pi * freq * k * x + k) / k for k in range(1, top) if freq * k < 14000) * .55
def sine(freq, d): return np.sin(2 * np.pi * freq * t(d))
def env(d, a, r):
    x = t(d); return np.minimum(1, x / a) * np.minimum(1, np.maximum(0, d - x) / r)
def noise(d, seed): return np.random.default_rng(seed).uniform(-1, 1, int(SR * d))
def low(x, c):
    F = np.fft.rfft(x); q = np.fft.rfftfreq(len(x), 1 / SR); return np.fft.irfft(F / np.sqrt(1 + (q / c) ** 6), len(x))
def high(x, c):
    F = np.fft.rfft(x); q = np.fft.rfftfreq(len(x), 1 / SR); return np.fft.irfft(F / np.sqrt(1 + (c / np.maximum(q, 1e-3)) ** 6), len(x))

KICK = lambda: np.tanh(2.2 * np.sin(2 * np.pi * np.cumsum(46 + 120 * np.exp(-t(.32) * 38)) / SR) * np.exp(-t(.32) * 9))
SNARE = lambda: (high(noise(.2, 3), 1200) * np.exp(-t(.2) * 22) + .6 * sine(190, .2) * np.exp(-t(.2) * 28)) * .8
CLAP = lambda: high(noise(.18, 4), 900) * np.exp(-t(.18) * 26) * (1 + .7 * np.sign(np.sin(2 * np.pi * 75 * t(.18))) * (t(.18) < .03)) * .7
HAT = lambda: high(noise(.05, 5), 7000) * np.exp(-t(.05) * 90) * .6
OPEN = lambda: high(noise(.22, 6), 6500) * np.exp(-t(.22) * 14) * .45

class Song:
    """A loop whose tails wrap around, so it repeats without a gap."""
    def __init__(self, bpm, bars): self.beat = 60 / bpm; self.bars = bars; self.n = int(SR * self.beat * 4 * bars); self.y = np.zeros((self.n, 2))
    def put(self, beat, x, gain=1, pan=0):
        i = int(beat * self.beat * SR); at = (i + np.arange(len(x))) % self.n
        np.add.at(self.y[:, 0], at, x * gain * (1 - max(0, pan))); np.add.at(self.y[:, 1], at, x * gain * (1 + min(0, pan)))
    def drums(self, kick, snare, hat, s=SNARE, gain=1, start=0, end=None):
        k, sn, h = KICK(), s(), HAT()
        for bar in range(start, end or self.bars):
            for b in kick: self.put(bar * 4 + b, k, .95 * gain)
            for b in snare: self.put(bar * 4 + b, sn, .55 * gain)
            for i, b in enumerate(hat): self.put(bar * 4 + b, h, (.4 if i % 2 else .28) * gain, .25)
    def chord(self, bar, notes, beats, voice, gain):
        for i, n in enumerate(notes): self.put(bar * 4, voice(n, beats * self.beat), gain / len(notes), (-.4, 0, .4, .2)[i % 4])
    def echo(self, beats, amount):
        s = int(beats * self.beat * SR); d = np.roll(self.y, s, 0)[:, ::-1] * amount; self.y += d + np.roll(d, s, 0)[:, ::-1] * amount
    def pump(self, depth):
        p = (np.arange(self.n) / SR / self.beat) % 1; self.y *= (1 - depth * np.exp(-p * 7))[:, None]

pad = lambda n, d: low(sum(saw(f(n) * k, d) for k in (.996, 1, 1.004)), 1500) * env(d, .25, .4) * .5
pluck = lambda n, d=.45: (saw(f(n), d, 9) * np.exp(-t(d) * 9) + .5 * sine(f(n) * 2, d) * np.exp(-t(d) * 14)) * env(d, .003, .02)
keys = lambda n, d=1.2: (sine(f(n), d) + .35 * sine(f(n) * 2, d) * np.exp(-t(d) * 5) + .12 * sine(f(n) * 4, d) * np.exp(-t(d) * 12)) * np.exp(-t(d) * 2.6) * env(d, .004, .05)
bass = lambda n, d: np.tanh(1.8 * low(saw(f(n), d, 10), 420)) * env(d, .006, .03)
sub = lambda n, d: np.tanh(1.5 * sine(f(n), d)) * env(d, .008, .06)
bell = lambda n, d=1.4: (sine(f(n), d) + .4 * sine(f(n) * 2.76, d) * np.exp(-t(d) * 7)) * np.exp(-t(d) * 3.5)
lead = lambda n, d: low(np.sign(sine(f(n), d)) * .4 + saw(f(n) * 1.003, d) * .4, 3200) * env(d, .01, .05)

E8 = [i / 2 for i in range(8)]; S16 = [i / 4 for i in range(16)]

def sunny_ride():
    s = Song(112, 8); prog = [(60, 64, 67, 71), (57, 60, 64, 67), (53, 57, 60, 64), (55, 59, 62, 65)] * 2
    s.drums([0, 1.5, 2, 3.25], [1, 3], E8, CLAP)
    tune = [76, None, 74, 71, None, 72, 74, None, 79, None, 76, 74, None, 72, 69, None]
    for b, c in enumerate(prog):
        s.chord(b, c, 4, pad, .5)
        for i, at in enumerate((0, .75, 1.5, 2.5, 3)): s.put(b * 4 + at, bass(c[0] - 24, .3), .55)
        for i in range(8):
            n = tune[(b % 2) * 8 + i]
            if n: s.put(b * 4 + i / 2, pluck(n), .32, .2)
    s.echo(.75, .28); return s
def night_drive():
    s = Song(98, 8); prog = [(57, 60, 64), (53, 57, 60), (48, 52, 55), (55, 59, 62)] * 2
    s.drums([0, 2], [1, 3], E8)
    for b, c in enumerate(prog):
        s.chord(b, [n + 12 for n in c], 4, pad, .75)
        for i in range(8): s.put(b * 4 + i / 2, bass(c[0] - 24 + (12 if i % 2 else 0), .24), .5)
        for i in range(16): s.put(b * 4 + i / 4, pluck(c[i * 2 % 3] + 24, .25), .13, (-.5, .5)[i % 2])
        for i, n in enumerate((c[2] + 12, c[1] + 12, c[0] + 24)):
            if b % 2: s.put(b * 4 + (0, 1.5, 2.5)[i], lead(n, .6), .2)
    s.echo(.75, .3); return s
def big_moment():
    s = Song(140, 8); prog = [(50, 57, 62, 65)] * 2 + [(46, 53, 58, 62)] * 2 + [(53, 60, 65, 69)] * 2 + [(48, 55, 60, 64)] * 2
    s.drums([0, 1.5, 2.75], [2], S16, CLAP); o = OPEN()
    for b, c in enumerate(prog):
        s.put(b * 4 + 3.5, o, .4)
        s.put(b * 4, sub(c[0] - 12, .55), .85); s.put(b * 4 + 1.5, sub(c[0] - 12, .4), .8); s.put(b * 4 + 2.75, sub(c[0] - 5, .4), .7)
        s.chord(b, c, 4, pad, .5)
        for i, at in enumerate((0, .75, 1.5, 2, 2.75, 3.25)): s.put(b * 4 + at, bell(c[(i * 3 + b) % 4] + 24, .8), .26, (-.4, .4)[i % 2])
    s.echo(.75, .3); return s
def easy_evening():
    s = Song(78, 8); prog = [(53, 57, 60, 64), (52, 55, 59, 62), (50, 53, 57, 60), (48, 52, 55, 59)] * 2
    s.drums([0, 2.5], [1, 3], [0, .5, 1.05, 1.5, 2.05, 2.5, 3.05, 3.5], gain=.75)
    r = np.random.default_rng(8)
    for b, c in enumerate(prog):
        for i, n in enumerate(c): s.put(b * 4 + i * .04, keys(n + 12, 2.4), .3, (-.3, .3)[i % 2]); s.put(b * 4 + 2.5 + i * .03, keys(n + 12, 1.2), .2)
        s.put(b * 4, sub(c[0] - 12, 1.1), .6); s.put(b * 4 + 2.5, sub(c[0] - 12, .6), .5)
        for at in (1, 1.75, 3.25):
            if r.random() < .75: s.put(b * 4 + at, keys(c[r.integers(4)] + 24, .9), .2, .3)
    s.echo(1, .22); s.y[:, 0] += high(noise(s.n / SR, 12), 3000)[:s.n] * .006; return s
def small_steps():
    s = Song(124, 8); prog = [(60, 64, 67), (65, 69, 72), (57, 60, 64), (67, 71, 74)] * 2
    s.drums([0, 2], [1, 3], [.5, 1.5, 2.5, 3.5], CLAP, .7)
    for b, c in enumerate(prog):
        for i, at in enumerate((0, .5, 1, 1.75, 2.5, 3, 3.5)): s.put(b * 4 + at, pluck(c[(i * 2 + b) % 3] + 12, .3), .38, (-.3, .3)[i % 2])
        for at in (0, 1, 2, 3): s.put(b * 4 + at, bass(c[0] - 24 if at % 2 == 0 else c[2] - 24, .22), .45)
    s.echo(.5, .15); return s
def deep_shadow():
    s = Song(80, 8); prog = [(45, 52, 57), (45, 53, 57), (43, 50, 55), (41, 48, 53)] * 2
    k = KICK()
    for b, c in enumerate(prog):
        s.chord(b, c, 4, pad, .9); s.put(b * 4, sub(c[0] - 12, 2.6), .6)
        for at in (0, .4): s.put(b * 4 + at, k, .7); s.put(b * 4 + 2 + at, k, .5)
        for i in range(8): s.put(b * 4 + i / 2, pluck((69, 72, 69, 71)[i % 4], .22), .1, (-.6, .6)[i % 2])
        if b % 2: s.put(b * 4 + 2, bell(c[2] + 24, 2), .16)
    s.echo(1.5, .35); return s
def street_bounce():
    s = Song(92, 8); prog = [(45, 57, 60, 64), (45, 57, 60, 64), (50, 57, 62, 65), (52, 56, 59, 64)] * 2
    s.drums([0, .75, 2.25], [1, 3], E8)
    for b, c in enumerate(prog):
        for at, d in ((0, .6), (.75, .4), (2.25, .5), (3.5, .25)): s.put(b * 4 + at, bass(c[0] - 12, d), .6)
        for at in (.5, 1.5, 2.5, 3.5):
            for n in c[1:]: s.put(b * 4 + at, keys(n + 12, .25), .2)
        for i, n in enumerate((76, 74, 72, 69) if b % 2 else (69, 72, 74, 72)): s.put(b * 4 + i * .75, lead(n, .22), .16, -.2)
    s.echo(.75, .2); return s
def full_power():
    s = Song(128, 8); prog = [(57, 60, 64), (53, 57, 60), (55, 59, 62), (52, 56, 59)] * 2
    s.drums([0, 1, 2, 3], [1, 3], [], CLAP); o = OPEN()
    for b, c in enumerate(prog):
        for i in range(4): s.put(b * 4 + i + .5, o, .5); s.put(b * 4 + i + .5, bass(c[0] - 24, .2), .6)
        for i in range(16):
            if i % 8 in (0, 3, 6): s.chord(b + i / 16, [n + 12 for n in c], .5, lambda n, d: low(saw(f(n), d) + saw(f(n) * 1.007, d), 5000) * env(d, .004, .05), .55)
    s.pump(.45); s.echo(.75, .18); return s

SONGS = [sunny_ride, night_drive, big_moment, easy_evening, small_steps, deep_shadow, street_bounce, full_power]
def save(make):
    y = make().y; y = np.tanh(y / np.percentile(np.abs(y), 99.7) * .85) * .82
    pcm = (y * 32767).astype("<i2").tobytes()
    out = OUT / f"{make.__name__}.ogg"
    subprocess.run([sys.argv[1], "-loglevel", "error", "-y", "-f", "s16le", "-ar", str(SR), "-ac", "2", "-i", "pipe:0", "-c:a", "libopus", "-ar", "48000", "-b:a", "80k", str(out)], input=pcm, check=True)
    return f"{make.__name__} {len(y) / SR:.1f}s {out.stat().st_size // 1024}KB"
if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(3) as pool:
        for line in pool.map(save, SONGS): print(line)
