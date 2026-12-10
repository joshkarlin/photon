#!/usr/bin/env python3
"""Synthesise Photon's call tones: the ringback heard while calling, and the
sound at the end of a call. Pure Python (no numpy), 48 kHz mono, written as
WAV and then encoded to Ogg Vorbis with ffmpeg.

    python3 tools/call-tones/make_tones.py OUT_DIR [--install]

Writes every set to OUT_DIR. With --install, each set's two tones are also
encoded into app/src/main/res/raw as call_<set>_ringback.ogg and
call_<set>_end.ogg, which Settings › Chat › Call Sounds chooses between
(CallSounds in PhotonPreferences.kt names the same sets).
"""
import math
import os
import random
import struct
import subprocess
import sys
import wave

RATE = 48_000


def silence(seconds):
    return [0.0] * int(seconds * RATE)


def mix(into, sound, at):
    start = int(at * RATE)
    if len(into) < start + len(sound):
        into.extend([0.0] * (start + len(sound) - len(into)))
    for i, s in enumerate(sound):
        into[start + i] += s


def strike(freq, partials, length, attack=0.006, beat=0.0):
    """A struck tone: (ratio, amplitude, decay seconds) partials, a soft
    raised-cosine attack, and optionally each partial doubled and detuned by
    `beat` Hz for a singing bowl's slow shimmer."""
    n = int(length * RATE)
    out = [0.0] * n
    a_n = max(1, int(attack * RATE))
    for ratio, amp, tau in partials:
        f = freq * ratio
        pairs = [(f - beat / 2, 0.5), (f + beat / 2, 0.5)] if beat else [(f, 1.0)]
        for pf, share in pairs:
            w = 2 * math.pi * pf / RATE
            phase = random.random() * 2 * math.pi
            k = math.exp(-1 / (tau * RATE))
            env = amp * share
            for i in range(n):
                out[i] += env * math.sin(w * i + phase)
                env *= k
    for i in range(min(a_n, n)):
        out[i] *= 0.5 - 0.5 * math.cos(math.pi * i / a_n)
    return out


def swell(freqs, attack, hold, release, harmonic=0.12):
    """A breath-like tone: sines rising and falling on a smooth curve."""
    a, h, r = (int(x * RATE) for x in (attack, hold, release))
    n = a + h + r
    out = [0.0] * n
    for f in freqs:
        w = 2 * math.pi * f / RATE
        for i in range(n):
            out[i] += math.sin(w * i) + harmonic * math.sin(2 * w * i)
    for i in range(n):
        if i < a:
            e = math.sin(0.5 * math.pi * i / a) ** 2
        elif i < a + h:
            e = 1.0
        else:
            e = math.cos(0.5 * math.pi * (i - a - h) / r) ** 2
        out[i] *= e
    return out


def finish(samples, length, peak_db):
    """Pad or trim to `length` seconds, fade the last 120 ms to silence (so a
    loop's seam is clean), and normalise to `peak_db` dBFS."""
    n = int(length * RATE)
    samples = (samples + [0.0] * n)[:n]
    fade = int(0.12 * RATE)
    for i in range(fade):
        samples[n - fade + i] *= math.cos(0.5 * math.pi * i / fade) ** 2
    top = max(abs(s) for s in samples) or 1.0
    gain = 10 ** (peak_db / 20) / top
    return [s * gain for s in samples]


def write_wav(path, samples):
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        frames = bytearray()
        for s in samples:
            d = (random.random() - random.random()) / 32768  # TPDF dither
            frames += struct.pack("<h", max(-32768, min(32767, round((s + d) * 32767))))
        w.writeframes(bytes(frames))


def to_ogg(wav, ogg):
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-c:a", "libvorbis", "-q:a", "6", ogg],
        check=True,
    )


# Note frequencies (A4 = 440 Hz). The LP3's earpiece is thin below ~300 Hz,
# so the tunes sit from E4 up.
E4, Gs4, A4, B4, Cs5, D5, E5, A5 = 329.63, 415.30, 440.0, 493.88, 554.37, 587.33, 659.26, 880.0

# A marimba bar's partials (ratio, level, decay seconds).
MARIMBA = [(1.0, 1.0, 0.32), (3.93, 0.22, 0.07), (9.2, 0.05, 0.03)]


def tone(freqs, length, edge=0.012, odd_harmonics=0):
    """A steady tone of `freqs` with raised-cosine edges. odd_harmonics > 0
    adds a band-limited square's odd harmonics, for an 8-bit colour."""
    n = int(length * RATE)
    out = [0.0] * n
    for f in freqs:
        for k in range(1, 2 * odd_harmonics + 2, 2):
            w = 2 * math.pi * f * k / RATE
            for i in range(n):
                out[i] += math.sin(w * i) / k
    e = max(1, int(edge * RATE))
    for i in range(min(e, n)):
        g = 0.5 - 0.5 * math.cos(math.pi * i / e)
        out[i] *= g
        out[n - 1 - i] *= g
    return out


def breath_set():
    """Soft swells of an open fifth, like a slow breath."""
    ring = swell([A4, E5], attack=0.55, hold=0.35, release=0.9)
    end = []
    mix(end, swell([E5], attack=0.12, hold=0.15, release=0.6), 0.0)
    mix(end, swell([A4], attack=0.12, hold=0.25, release=0.9), 0.28)
    return finish(ring, 3.6, -18), finish(end, 1.6, -15)


def analog_set():
    """Retro: the British double ring (400 + 450 Hz, on .4 off .2 on .4),
    edges softened. The end is three short low pips."""
    ring = []
    mix(ring, tone([400, 450], 0.4, edge=0.02), 0.0)
    mix(ring, tone([400, 450], 0.4, edge=0.02), 0.6)
    end = []
    for k in range(3):
        mix(end, tone([400], 0.12, edge=0.01), 0.22 * k)
    return finish(ring, 3.0, -18), finish(end, 0.9, -16)


def pips_set():
    """Minimalist: two short soft sine pips, then quiet. The end is one pip
    falling a fifth."""
    ring = []
    mix(ring, tone([A5], 0.09, edge=0.012), 0.0)
    mix(ring, tone([A5], 0.09, edge=0.012), 0.2)
    end = []
    mix(end, tone([E5], 0.09, edge=0.012), 0.0)
    mix(end, tone([A4], 0.16, edge=0.02), 0.16)
    return finish(ring, 2.6, -20), finish(end, 0.6, -18)


def pulse_set():
    """Minimalist: one low, rounded pulse every two and a half seconds. The
    end is the same pulse, twice, a fourth lower."""
    ring = swell([Cs5], attack=0.08, hold=0.25, release=0.35, harmonic=0.05)
    end = []
    mix(end, swell([A4], attack=0.05, hold=0.08, release=0.2, harmonic=0.05), 0.0)
    mix(end, swell([E4], attack=0.05, hold=0.12, release=0.35, harmonic=0.05), 0.3)
    return finish(ring, 2.5, -18), finish(end, 1.0, -16)


def marimba_set():
    """Modern: a rising marimba third, like a gentle knock. The end falls."""
    ring = []
    mix(ring, strike(Cs5, MARIMBA, 1.0, attack=0.002), 0.0)
    mix(ring, strike(E5, MARIMBA, 1.2, attack=0.002), 0.16)
    end = []
    for k, f in enumerate([E5, Cs5, A4]):
        mix(end, strike(f, MARIMBA, 1.0, attack=0.002), 0.14 * k)
    return finish(ring, 3.0, -16), finish(end, 1.4, -15)


def arcade_set():
    """Retro 8-bit: a quick rising arpeggio of soft squares. The end
    arpeggio falls."""
    ring = []
    for k, f in enumerate([A4, Cs5, E5]):
        mix(ring, tone([f], 0.07, edge=0.006, odd_harmonics=3), 0.08 * k)
    end = []
    for k, f in enumerate([E5, Cs5, A4, E4]):
        mix(end, tone([f], 0.08 if k < 3 else 0.2, edge=0.006, odd_harmonics=3), 0.09 * k)
    return finish(ring, 2.8, -22), finish(end, 0.8, -20)


def bandpass(samples, freq, q):
    """An RBJ band-pass biquad (constant 0 dB peak gain)."""
    w = 2 * math.pi * freq / RATE
    alpha = math.sin(w) / (2 * q)
    b0, b2 = alpha, -alpha
    a0, a1, a2 = 1 + alpha, -2 * math.cos(w), 1 - alpha
    out, x1, x2, y1, y2 = [], 0.0, 0.0, 0.0, 0.0
    for x in samples:
        y = (b0 * x + b2 * x2 - a1 * y1 - a2 * y2) / a0
        out.append(y)
        x2, x1, y2, y1 = x1, x, y1, y
    return out


def purr(length, rate_hz=26.0):
    """A purr: noise in bursts at [rate_hz] (the larynx's twitch), shaped
    through body resonances, swelling in and out like a breath."""
    n = int(length * RATE)
    noise = [random.uniform(-1, 1) for _ in range(n)]
    body = [a + 0.6 * b for a, b in zip(bandpass(noise, 280, 1.4), bandpass(noise, 750, 2.0))]
    out = []
    for i, x in enumerate(body):
        t = i / RATE
        phase = (t * rate_hz) % 1.0
        pulse = math.exp(-phase * 7.0)
        breath = math.sin(math.pi * t / length) ** 1.5
        out.append(x * pulse * breath)
    return out


def meow(length, f0s, vowels):
    """A meow: a voiced tone whose pitch follows [f0s] and whose vowel moves
    through [vowels] ((F1, F2, F3) formants), "mi-a-ow". Additive: each
    harmonic is weighted by the vowel's formant envelope at its frequency."""
    n = int(length * RATE)
    out = [0.0] * n
    phases = [0.0] * 16

    def track(points, u):
        # Piecewise-linear through evenly spaced points, u in [0, 1].
        x = u * (len(points) - 1)
        i = min(int(x), len(points) - 2)
        f = x - i
        a, b = points[i], points[i + 1]
        if isinstance(a, tuple):
            return tuple(p + (q - p) * f for p, q in zip(a, b))
        return a + (b - a) * f

    widths = (130.0, 180.0, 260.0)
    levels = (1.0, 0.7, 0.35)
    for i in range(n):
        u = i / n
        f0 = track(f0s, u) * (1 + 0.012 * math.sin(2 * math.pi * 6 * i / RATE))
        formants = track(vowels, u)
        s = 0.0
        for k in range(1, 17):
            f = f0 * k
            if f > 5000:
                break
            phases[k - 1] += 2 * math.pi * f / RATE
            g = 0.04 + sum(l * math.exp(-((f - F) / w) ** 2) for F, w, l in zip(formants, widths, levels))
            s += g / k ** 0.5 * math.sin(phases[k - 1])
        env = min(1.0, i / (0.05 * RATE)) * min(1.0, (n - i) / (0.18 * RATE))
        out[i] = s * env
    return out


I, AH, OO = (350, 2300, 3000), (850, 1500, 2700), (450, 1000, 2500)


def cat_set():
    """Playful: a cat purring while it rings, and a meow at the end."""
    ring = purr(1.8)
    end = meow(0.8, [520, 700, 640, 430], [I, AH, AH, OO])
    return finish(ring, 3.0, -14), finish(end, 1.0, -14)


SETS = {
    "breath": breath_set,
    "analog": analog_set,
    "pulse": pulse_set,
    "marimba": marimba_set,
    "arcade": arcade_set,
    "cat": cat_set,
}


def main():
    random.seed(7)  # the same tones every run
    out = sys.argv[1]
    install = "--install" in sys.argv[2:]
    os.makedirs(out, exist_ok=True)
    raw = os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "res", "raw")
    for name, make in SETS.items():
        ring, end = make()
        for kind, samples in (("ringback", ring), ("end", end)):
            wav = os.path.join(out, f"{name}_{kind}.wav")
            write_wav(wav, samples)
            to_ogg(wav, os.path.join(out, f"{name}_{kind}.ogg"))
            if install:
                to_ogg(wav, os.path.join(raw, f"call_{name}_{kind}.ogg"))
        print(f"{name}: ringback and end written")


if __name__ == "__main__":
    main()
