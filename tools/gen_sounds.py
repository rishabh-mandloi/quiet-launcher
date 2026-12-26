"""
Generates the launcher's original interface sounds into app/src/main/res/raw.

Usage: python -I tools/gen_sounds.py   (from the project folder)

The sounds are modelled as a small physical object being tapped (modal synthesis) instead of
plain beeps: a few inharmonic resonances with their own decays, a soft (not instant) attack,
a tiny pitch settle right after the hit, a breath of filtered noise for the contact, and a
very short, quiet room tail. That is what makes a UI click sound soft and "expensive"
rather than digital.
"""
import math
import os
import random
import struct
import wave

SR = 48000  # the TV mixes at 48 kHz, so no resampling on playback
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res", "raw")


def biquad_bandpass(x, f0, q):
    w0 = 2 * math.pi * f0 / SR
    alpha = math.sin(w0) / (2 * q)
    b0, b1, b2 = alpha, 0.0, -alpha
    a0, a1, a2 = 1 + alpha, -2 * math.cos(w0), 1 - alpha
    b0, b1, b2, a1, a2 = b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0
    y = [0.0] * len(x)
    x1 = x2 = y1 = y2 = 0.0
    for i, v in enumerate(x):
        o = b0 * v + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2, x1, y2, y1 = x1, v, y1, o
        y[i] = o
    return y


def one_pole_lowpass(x, fc):
    a = math.exp(-2 * math.pi * fc / SR)
    y, s = [], 0.0
    for v in x:
        s = (1 - a) * v + a * s
        y.append(s)
    return y


def dc_block(x, fc=60.0):
    r = math.exp(-2 * math.pi * fc / SR)
    y, px, py = [], 0.0, 0.0
    for v in x:
        o = v - px + r * py
        px, py = v, o
        y.append(o)
    return y


def render(duration, modes, attack_ms, glide, glide_ms, click_freq, click_amp, click_ms,
           room_ms, room_db, seed):
    rnd = random.Random(seed)
    n = int(SR * duration)
    out = [0.0] * n

    # Resonant body: (frequency, amplitude, decay time constant in ms).
    for f, amp, tau_ms in modes:
        phase = rnd.random() * 0.2
        tau = tau_ms / 1000.0
        for i in range(n):
            t = i / SR
            # The pitch starts a touch sharp and settles, like a real struck object.
            inst = f * (1 + glide * math.exp(-t / (glide_ms / 1000.0)))
            phase += 2 * math.pi * inst / SR
            out[i] += amp * math.exp(-t / tau) * math.sin(phase)

    # Soft attack (raised cosine) so it never "pops".
    a_n = max(1, int(SR * attack_ms / 1000.0))
    for i in range(min(a_n, n)):
        out[i] *= 0.5 - 0.5 * math.cos(math.pi * i / a_n)

    # Contact: a very short breath of band-passed noise.
    c_n = int(SR * click_ms / 1000.0)
    noise = [rnd.uniform(-1, 1) for _ in range(c_n * 4)]
    noise = biquad_bandpass(noise, click_freq, 1.1)
    for i in range(min(len(noise), n)):
        env = math.exp(-i / max(1.0, c_n * 0.6))
        out[i] += click_amp * noise[i] * env

    # Tiny room: a few early reflections plus a short, dark diffuse tail, far below the dry sound.
    dry = out[:]
    for delay_ms, gain in ((6.1, 0.10), (11.3, 0.07), (17.9, 0.045)):
        d = int(SR * delay_ms / 1000.0)
        for i in range(d, n):
            out[i] += gain * dry[i - d]
    tail_gain = 10 ** (room_db / 20.0)
    tail = [rnd.uniform(-1, 1) * math.exp(-(i / SR) / (room_ms / 1000.0)) for i in range(n)]
    tail = one_pole_lowpass(one_pole_lowpass(tail, 3500), 3500)
    energy = [0.0] * n
    acc = 0.0
    for i in range(n):  # tail follows the dry sound's loudness
        acc = 0.995 * acc + 0.005 * abs(dry[i])
        energy[i] = acc
    peak_e = max(energy) or 1.0
    for i in range(n):
        out[i] += tail_gain * 6 * tail[i] * (energy[i] / peak_e)

    # Gentle tone shaping: no sub rumble, no fizz on top.
    out = dc_block(out, 90.0)
    out = one_pole_lowpass(out, 9000)

    # Fade the last 12 ms to silence, then normalise to -7 dBFS.
    f_n = int(SR * 0.012)
    for i in range(f_n):
        out[n - 1 - i] *= i / f_n
    peak = max(abs(v) for v in out) or 1.0
    k = (10 ** (-7 / 20.0)) / peak
    return [v * k for v in out]


def write_wav(name, samples):
    path = os.path.normpath(os.path.join(OUT, name))
    rnd = random.Random(7)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        frames = bytearray()
        for v in samples:
            # TPDF dither so the quiet tail fades smoothly instead of crunching.
            d = (rnd.random() - rnd.random())
            s = int(round(v * 32767 + d))
            frames += struct.pack("<h", max(-32768, min(32767, s)))
        w.writeframes(bytes(frames))
    print("wrote", path, len(samples), "samples")


# Focus move: a light, soft "tik", like tapping a small piece of glass with a fingertip.
tick = render(
    duration=0.075,
    modes=[(1240, 1.00, 5.5), (2830, 0.32, 3.0), (4370, 0.10, 1.8), (560, 0.22, 8.0)],
    attack_ms=0.9, glide=0.035, glide_ms=3.0,
    click_freq=3800, click_amp=0.22, click_ms=1.0,
    room_ms=14, room_db=-30, seed=11,
)

# Select / open: a rounder, deeper "tock" with a little more weight and air.
select = render(
    duration=0.20,
    modes=[(640, 1.00, 22.0), (1490, 0.38, 11.0), (2960, 0.14, 5.5), (215, 0.40, 24.0)],
    attack_ms=1.4, glide=0.05, glide_ms=6.0,
    click_freq=2300, click_amp=0.18, click_ms=1.6,
    room_ms=30, room_db=-27, seed=23,
)

write_wav("ui_tick.wav", tick)
write_wav("ui_select.wav", select)
