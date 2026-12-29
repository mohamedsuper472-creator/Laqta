"""Builds the sound effects from scratch with numpy, so they are free of anyone's copyright.
Usage: make_sounds.py path/to/ffmpeg"""
import subprocess, sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import numpy as np

SR = 48000
OUT = Path(__file__).resolve().parent.parent / "src/main/resources/laqta-sounds"
SOUNDS = {}

def sound(f):
    SOUNDS[f.__name__] = f
    return f

def T(d): return np.arange(int(SR * d)) / SR
def rng(seed=1): return np.random.default_rng(seed)
def noise(d, seed=1): return rng(seed).uniform(-1, 1, int(SR * d))
def osc(freq, d=None, kind="sin"):
    """freq: number (with d) or an array of frequencies per sample."""
    f = np.full(int(SR * d), float(freq)) if np.isscalar(freq) else freq
    p = np.cumsum(f) / SR
    if kind == "sin": return np.sin(2 * np.pi * p)
    if kind == "sq": return np.tanh(6 * np.sin(2 * np.pi * p))
    if kind == "saw":  # a few harmonics only, so it does not alias
        top = max(1, int(min(24, 16000 / max(f.max(), 1))))
        return sum(np.sin(2 * np.pi * p * k) / k for k in range(1, top + 1)) * .6
    return 2 * np.abs(2 * (p % 1) - 1) - 1
def glide(a, b, d, curve=1): return a * (b / a) ** (np.linspace(0, 1, int(SR * d)) ** curve)
def dec(d, k): return np.exp(-T(d) * k)
def ad(d, a, k): t = T(d); return np.minimum(1, t / a) * np.exp(-np.maximum(0, t - a) * k)
def bell(d, peak=.5, sharp=2):
    x = np.linspace(0, 1, int(SR * d)); y = np.where(x < peak, x / peak, (1 - x) / (1 - peak)); return y ** sharp
def band(x, lo, hi):
    F = np.fft.rfft(x); f = np.fft.rfftfreq(len(x), 1 / SR)
    g = 1 / np.sqrt(1 + (lo / np.maximum(f, 1e-3)) ** 6) / np.sqrt(1 + (f / hi) ** 6)
    return np.fft.irfft(F * g, len(x))
def sweep(x, centers, width=.5):
    """Band-pass noise whose center moves: overlapped blocks filtered one by one."""
    n, h = 2048, 512; w = np.hanning(n); y = np.zeros(len(x) + n); f = np.fft.rfftfreq(n, 1 / SR)
    for i in range(0, len(x), h):
        b = np.zeros(n); piece = x[i:i + n]; b[:len(piece)] = piece
        c = centers[min(i, len(centers) - 1)]
        y[i:i + n] += np.fft.irfft(np.fft.rfft(b * w) * np.exp(-(np.log(np.maximum(f, 1) / c) / width) ** 2), n)
    return y[:len(x)]
def mix(*parts):
    """parts: (start seconds, samples)"""
    n = max(int(s * SR) + len(x) for s, x in parts); y = np.zeros(n)
    for s, x in parts: i = int(s * SR); y[i:i + len(x)] += x
    return y
def room(x, size=.8, wet=.3, seed=9):
    ir = noise(size, seed) * dec(size, 6 / size); ir = band(ir, 150, 6000); n = len(x) + len(ir)
    r = np.fft.irfft(np.fft.rfft(x, n) * np.fft.rfft(ir, n), n); r /= np.abs(r).max() + 1e-9
    y = np.zeros(n); y[:len(x)] = x / (np.abs(x).max() + 1e-9); return y + wet * r
def drive(x, g=3): return np.tanh(x / (np.abs(x).max() + 1e-9) * g)
def tone(f, d, k=6, parts=((1, 1), (2, .4), (3, .2))): return sum(a * osc(f * m, d) * dec(d, k * (.7 + .3 * m)) for m, a in parts) * np.minimum(1, T(d) / .003)
def struck(f, d, k=5): return tone(f, d, k, ((1, 1), (2.76, .5), (5.4, .25), (8.9, .1)))
def brass(f, d, vib=0):
    t = T(d); fr = f * (1 + vib * np.sin(2 * np.pi * 5.5 * t)); env = np.minimum(1, t / .04) * np.minimum(1, (d - t) / .05)
    return band(osc(fr, kind="saw"), 80, 3200) * env

# whooshes
@sound
def whoosh(): return sweep(noise(.6), glide(300, 2600, .6)) * bell(.6, .55)
@sound
def whoosh_fast(): return sweep(noise(.28, 2), glide(700, 5000, .28)) * bell(.28, .5)
@sound
def whoosh_deep(): return sweep(noise(1.1, 3), glide(90, 700, 1.1), .7) * bell(1.1, .6) + .4 * osc(glide(50, 90, 1.1)) * bell(1.1, .6)
@sound
def whoosh_back(): return sweep(noise(.6, 4), glide(3000, 250, .6)) * bell(.6, .35)
@sound
def swipe(): return sweep(noise(.18, 5), glide(1800, 6500, .18)) * bell(.18, .4, 1.5)
@sound
def spin(): return sweep(noise(1.2, 6), 900 + 700 * np.sin(2 * np.pi * 5 * T(1.2))) * bell(1.2, .5, 1) * (.6 + .4 * np.sin(2 * np.pi * 5 * T(1.2)))
@sound
def riser(): return (sweep(noise(2.5, 7), glide(200, 7000, 2.5)) * 1.5 + .5 * osc(glide(110, 880, 2.5), kind="saw")) * np.linspace(0, 1, int(SR * 2.5)) ** 1.6
# hits
@sound
def boom(): return drive(osc(glide(120, 34, 1.8, .4)) * dec(1.8, 2.4) + .5 * band(noise(1.8, 8), 30, 400) * dec(1.8, 7), 2)
@sound
def bass_drop(): return drive(osc(glide(190, 28, 2.2, .7)) * ad(2.2, .01, 1), 1.8)
@sound
def cinematic_hit(): return room(drive(osc(glide(90, 40, 1.2, .3)) * dec(1.2, 3) + .8 * band(noise(1.2, 9), 40, 1800) * dec(1.2, 9), 2.5), 2.6, .55)
@sound
def braam(): d = 2.6; return room(drive(sum(osc(f, d, "saw") for f in (55, 55.4, 82.4, 110.5)) * ad(d, .06, 1.1), 2.2), 1.6, .35)
@sound
def punch(): return drive(osc(glide(210, 55, .22, .4)) * dec(.22, 18) + .9 * band(noise(.22, 10), 200, 3500) * dec(.22, 45), 2.5)
@sound
def slap(): return room(band(noise(.12, 11), 700, 7000) * dec(.12, 55), .25, .25)
@sound
def metal_clang(): return room(sum(a * osc(f, 1.4) * dec(1.4, k) for f, a, k in ((523, 1, 4), (1187, .8, 5), (1873, .7, 6), (2741, .5, 8), (4127, .3, 11))), .8, .2)
@sound
def explosion(): return room(drive(band(noise(2.2, 12), 25, 1400) * dec(2.2, 2.6) * 2 + osc(glide(80, 25, 2.2, .3)) * dec(2.2, 2), 3), 1.5, .3)
@sound
def glass_break():
    r = rng(13); parts = [(0, band(noise(.15, 13), 2500, 14000) * dec(.15, 35) * 2)]
    for _ in range(38): parts.append((r.uniform(0, .5) ** 1.3, r.uniform(.15, .6) * osc(r.uniform(2200, 9000), .25) * dec(.25, r.uniform(18, 50))))
    return mix(*parts)
@sound
def gunshot(): return room(drive(band(noise(.3, 14), 60, 9000) * dec(.3, 28) + osc(glide(160, 45, .3)) * dec(.3, 20), 4), 1.1, .3)
# comedy
@sound
def air_horn():
    h = lambda d: drive(sum(osc(f, d, "saw") for f in (466, 470, 587, 698)) * np.minimum(1, T(d) / .01) * np.minimum(1, (d - T(d)) / .03), 3)
    return mix((0, h(.13)), (.18, h(.13)), (.36, h(.13)), (.54, h(.95)))
@sound
def sad_trombone(): return mix((0, brass(233, .32)), (.36, brass(220, .32)), (.72, brass(208, .32)), (1.08, brass(196, 1.3, .03)))
@sound
def rimshot():
    sn = lambda s: (band(noise(.18, s), 900, 9000) * dec(.18, 28) + .7 * osc(glide(240, 170, .18)) * dec(.18, 30))
    cy = band(noise(1.2, 17), 4500, 15000) * dec(1.2, 5)
    return mix((0, sn(15)), (.17, sn(16)), (.42, osc(glide(130, 50, .25)) * dec(.25, 14) * 1.2), (.42, cy * .8))
@sound
def boing(): t = T(.9); return osc(180 + 160 * np.exp(-t * 3) * np.sin(2 * np.pi * (14 - 5 * t) * t) + 90 * t) * dec(.9, 4) + .3 * osc(420 + 300 * np.sin(2 * np.pi * 13 * t) * np.exp(-t * 4)) * dec(.9, 6)
@sound
def slide_up(): t = T(.8); return osc(glide(420, 1700, .8) * (1 + .012 * np.sin(2 * np.pi * 7 * t))) * bell(.8, .5, .4)
@sound
def slide_down(): t = T(1.); return osc(glide(1700, 260, 1.) * (1 + .012 * np.sin(2 * np.pi * 7 * t))) * bell(1., .4, .4)
@sound
def squeak(): return mix((0, osc(glide(900, 1700, .1)) * bell(.1, .5, .7)), (.13, osc(glide(1600, 950, .11)) * bell(.11, .5, .7)))
@sound
def pop(): return osc(glide(380, 1300, .07)) * dec(.07, 45)
@sound
def record_scratch():
    d = .75; t = T(d); rate = np.abs(np.sin(2 * np.pi * 3.2 * t)) ** .7
    return (sweep(noise(d, 18), 400 + 3800 * rate) * 1.6 + .5 * osc(120 + 900 * rate, kind="saw")) * rate * np.minimum(1, (d - t) / .1)
@sound
def clown_horn(): h = lambda f, d: drive(band(osc(f, d, "sq"), 200, 2600) * bell(d, .15, .5), 2); return mix((0, h(330, .17)), (.22, h(247, .28)))
@sound
def dun_dun_dun(): b = lambda f, d: brass(f, d) + brass(f * 1.19, d) + brass(f * 1.41, d); return room(mix((0, b(147, .3)), (.4, b(139, .3)), (.8, b(131, 1.7))), 1.4, .35)
@sound
def crickets(): t = T(3.); return osc(4300, 3.) * (np.sin(2 * np.pi * 28 * t) > 0) * ((t % .9) < .45) * .7 * np.minimum(1, (3 - t) / .4)
# alerts
@sound
def ding(): return struck(1320, 1.6, 3)
@sound
def correct(): return mix((0, tone(784, .35, 7)), (.12, tone(1175, .9, 5)))
@sound
def wrong(): h = lambda d: band(osc(155, d, "sq") + osc(164, d, "sq"), 60, 3000) * bell(d, .05, .3); return mix((0, h(.2)), (.27, h(.5)))
@sound
def buzzer(): return drive(band(osc(98, 1., "saw") + osc(123, 1., "saw"), 60, 4000) * bell(1., .02, .2), 3)
@sound
def notification(): return mix((0, struck(880, .7, 7)), (.11, struck(1319, 1., 6)))
@sound
def message(): return mix((0, osc(glide(620, 940, .09)) * bell(.09, .3, .7)), (.1, osc(glide(940, 1250, .1)) * bell(.1, .3, .7)))
@sound
def alarm(): t = T(2.); return band(osc(np.where((t % .5) < .25, 960., 720.), kind="sq"), 300, 5000) * np.minimum(1, (2 - t) / .02)
@sound
def siren(): t = T(3.); return band(osc(850 + 350 * np.sin(2 * np.pi * .5 * t - 1.5), kind="saw"), 300, 5000) * np.minimum(1, (3 - t) / .3)
@sound
def countdown(): return mix(*[(i, osc(880, .14) * bell(.14, .1, .4)) for i in range(3)], (3, osc(1760, .7) * bell(.7, .02, .4)))
@sound
def censor_beep(): return osc(1000, .8) * bell(.8, .01, .1)
# game
@sound
def coin(): return mix((0, osc(988, .08, "sq") * .8), (.08, osc(1319, .55, "sq") * dec(.55, 6) * .8))
@sound
def power_up(): return mix(*[(i * .06, osc(f, .09, "sq") * dec(.09, 8)) for i, f in enumerate((392, 494, 587, 784, 988, 1175, 1568, 1976))])
@sound
def jump(): return osc(glide(260, 900, .22), kind="sq") * dec(.22, 6)
@sound
def laser(): return osc(glide(2600, 180, .35, .6), kind="saw") * dec(.35, 7)
@sound
def victory(): b = lambda f, d: brass(f, d) + .7 * brass(f * 1.26, d) + .6 * brass(f * 1.5, d); return room(mix((0, b(392, .14)), (.17, b(392, .14)), (.34, b(392, .14)), (.51, b(523, 1.3))), .9, .25)
@sound
def game_over(): return mix(*[(i * .24, osc(f, .3 if i < 3 else 1., "sq") * dec(.3 if i < 3 else 1., 3)) for i, f in enumerate((523, 494, 466, 392))])
@sound
def hit_marker(): return mix((0, band(noise(.03, 20), 2500, 11000) * dec(.03, 120)), (.0, .5 * osc(2300, .04) * dec(.04, 90)), (.045, .7 * band(noise(.03, 21), 2500, 11000) * dec(.03, 120)))
@sound
def magic():
    r = rng(22); s = [1047, 1175, 1319, 1568, 1760, 2093, 2349, 2637, 3136, 3520]
    return room(mix(*[(i * .07, tone(s[i % 10] * (1 if i < 10 else 2 ** (r.integers(0, 2))), .6, 7) * r.uniform(.5, 1)) for i in range(16)]), 1.2, .4)
# tech
@sound
def camera(): c = lambda s: band(noise(.045, s), 1200, 9000) * dec(.045, 80); return mix((0, c(23)), (.07, .5 * band(noise(.09, 24), 600, 4000) * bell(.09)), (.16, c(25)))
@sound
def click(): return band(noise(.02, 26), 1500, 9000) * dec(.02, 260)
@sound
def typing():
    r = rng(27); t = 0; p = []
    while t < 1.8: p.append((t, r.uniform(.5, 1) * band(noise(.04, int(r.integers(1, 9999))), 900, 7000) * dec(.04, 110))); t += r.uniform(.07, .17)
    return mix(*p)
@sound
def glitch():
    r = rng(28); p = []; t = 0
    while t < .9:
        d = r.uniform(.015, .08); f = r.uniform(80, 5000)
        p.append((t, r.uniform(.4, 1) * (osc(f, d, "sq") if r.random() < .55 else np.repeat(noise(d, int(r.integers(1, 9999)))[::9], 9)[:int(SR * d)]))); t += d + r.choice([0, 0, .03, .07])
    return mix(*p)
@sound
def static(): return band(noise(1.8, 29), 300, 9000) * (.75 + .25 * np.repeat(rng(30).uniform(-1, 1, 180), SR // 100)[:int(SR * 1.8)]) * bell(1.8, .02, .1)
@sound
def tape_stop(): d = 1.1; f = glide(1, .04, d, 1.4); return sum(osc(b * f, kind="saw") for b in (220, 277, 330)) * np.linspace(1, .3, int(SR * d))
@sound
def rewind(): t = T(1.3); return sweep(noise(1.3, 31), 1500 + 900 * np.sin(2 * np.pi * 17 * t)) * 1.5 * bell(1.3, .3, .3) + .4 * osc(glide(500, 2400, 1.3) * (1 + .3 * np.sin(2 * np.pi * 19 * t))) * bell(1.3, .3, .3)
@sound
def robot_beeps(): r = rng(32); return mix(*[(i * .09, osc(r.choice([600, 800, 1100, 1500, 2000, 2600]), .075, "tri") * bell(.075, .2, .4)) for i in range(12)])
# suspense
@sound
def heartbeat(): b = lambda g: g * osc(glide(75, 42, .18)) * bell(.18, .2, .8); return mix(*[(i * .85 + o, b(g)) for i in range(4) for o, g in ((0, 1), (.24, .75))])
@sound
def clock_tick(): c = lambda f, s: struck(f, .06, 60) + band(noise(.06, s), 2000, 9000) * dec(.06, 150); return mix(*[(i * .5, c(2100 if i % 2 else 2700, 33 + i)) for i in range(8)])
@sound
def drum_roll():
    r = rng(34); p = []; t = 0
    while t < 2.2: p.append((t, (.35 + .65 * t / 2.2) * r.uniform(.8, 1) * (band(noise(.09, int(r.integers(1, 9999))), 500, 7000) + .6 * osc(190, .09)) * dec(.09, 40))); t += .042
    p += [(2.3, 1.6 * band(noise(1.2, 35), 3500, 15000) * dec(1.2, 4)), (2.3, 1.5 * osc(glide(120, 48, .3)) * dec(.3, 12))]
    return mix(*p)
@sound
def suspense(): d = 4.; t = T(d); return room(sum(osc(f * (1 + .004 * np.sin(2 * np.pi * (4 + i) * t)), kind="saw") for i, f in enumerate((220, 233, 311, 330))) * (t / d) ** 1.3, 1., .3)
@sound
def ghost(): t = T(2.5); return room(osc(520 + 190 * np.sin(2 * np.pi * .7 * t) + 14 * np.sin(2 * np.pi * 6 * t)) * bell(2.5, .5, .8), 2, .6)
# crowd and nature
@sound
def applause():
    r = rng(36); n = int(SR * 3.5); y = np.zeros(n + SR); c = [band(noise(.03, 40 + i), r.uniform(700, 1400), r.uniform(3000, 6000)) * dec(.03, 120) for i in range(12)]
    for _ in range(1500): i = int(r.uniform(0, n)); k = c[r.integers(12)]; y[i:i + len(k)] += k * r.uniform(.2, 1)
    return y[:n] * bell(3.5, .15, .5)
@sound
def clap(): return room(mix(*[(o, band(noise(.05, 52 + i), 800, 5000) * dec(.05, 90)) for i, o in enumerate((0, .011, .022))]), .4, .3)
@sound
def rain(): return (band(noise(4., 55), 1200, 11000) * (.8 + .2 * np.repeat(rng(56).uniform(0, 1, 800), SR // 200))) * bell(4., .12, .5)
@sound
def wind(): d = 4.; t = T(d); return sweep(noise(d, 57), 420 + 230 * np.sin(2 * np.pi * .4 * t) + 90 * np.sin(2 * np.pi * 1.1 * t), .35) * bell(d, .5, .6)
@sound
def thunder(): r = rng(58); d = 4.; g = np.interp(T(d), np.linspace(0, d, 40), r.uniform(.25, 1, 40)) * dec(d, .9); return drive(band(noise(d, 59), 25, 420) * g + .4 * band(noise(d, 60), 300, 5000) * dec(d, 9), 2.4)
@sound
def water_drop(): return room(osc(glide(500, 1500, .11, 2)) * dec(.11, 22), .8, .3)
@sound
def bubbles(): r = rng(61); return mix(*[(r.uniform(0, 1.4), r.uniform(.4, 1) * osc(glide(f := r.uniform(300, 900), f * 2.2, .09)) * bell(.09, .3, .8)) for _ in range(22)])
@sound
def fire():
    r = rng(62); p = [(0, .5 * band(noise(3.5, 63), 60, 700) * bell(3.5, .5, .3))]
    for _ in range(90): p.append((r.uniform(0, 3.3), r.uniform(.1, 1) ** 2 * band(noise(.02, int(r.integers(1, 9999))), 1200, 10000) * dec(.02, 200)))
    return mix(*p)

def finish(x):
    x = np.asarray(x, float); x = x - x.mean(); n = len(x); a, b = min(48, n // 4), min(480, n // 4)
    x[:a] *= np.linspace(0, 1, a); x[-b:] *= np.linspace(1, 0, b)
    x = x / np.abs(x).max() * .8
    # Steady tones feel far louder than short hits with the same peak, so they are turned down.
    return x * min(1, 10 ** (-15 / 20) / np.sqrt((x ** 2).mean()))

def build(item):
    name, f = item; x = finish(f()); assert np.isfinite(x).all(), name
    subprocess.run([sys.argv[1], "-loglevel", "error", "-y", "-f", "f32le", "-ar", str(SR), "-ac", "1", "-i", "-", "-c:a", "libopus", "-b:a", "80k",
                    "-map_metadata", "-1", "-fflags", "+bitexact", str(OUT / f"{name}.ogg")], input=x.astype("<f4").tobytes(), check=True)
    s = np.abs(np.fft.rfft(x)) ** 2; f = np.fft.rfftfreq(len(x), 1 / SR)
    return f"{name:15} {len(x) / SR:5.2f}s  loudness {20 * np.log10(np.sqrt((x ** 2).mean())):6.1f} dB  center {int((s * f).sum() / s.sum()):5} Hz"

if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(4) as pool:
        for line in pool.map(build, SOUNDS.items()): print(line)
    print(len(SOUNDS), "sounds")
