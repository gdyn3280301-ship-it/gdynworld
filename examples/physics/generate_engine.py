"""发动机和螺旋桨的循环声：全是合成的，头尾接得上。跑一次：python examples/physics/generate_engine.py"""
import os
import numpy as np
import soundfile as sf

RATE = 44100
HERE = os.path.dirname(os.path.abspath(__file__))
rng = np.random.default_rng(7)


def periodic_noise(n, low, high, tilt=1.0):
    """一圈正好重复的噪声：直接在频域里造。"""
    spec = np.zeros(n // 2 + 1, complex)
    f = np.fft.rfftfreq(n, 1 / RATE)
    pick = (f >= low) & (f <= high)
    spec[pick] = np.exp(2j * np.pi * rng.random(pick.sum())) / np.maximum(f[pick], 1) ** tilt
    x = np.fft.irfft(spec, n)
    return x / np.abs(x).max()


def engine(seconds=2.0, fire=55):
    """四个缸轮流点火，每个缸响得不太一样。"""
    n = int(RATE * seconds)
    t = np.arange(n) / RATE
    beats = int(fire * seconds)
    out = np.zeros(n)
    loud = [1.0, 0.82, 0.93, 0.76]
    for i in range(beats):
        at = i / fire
        d = (t - at) % seconds
        out += loud[i % 4] * np.exp(-d * 70) * (np.sin(2 * np.pi * 78 * d) + 0.55 * np.sin(2 * np.pi * 171 * d + 0.4) + 0.25 * np.sin(2 * np.pi * 390 * d))
    out /= np.abs(out).max()
    out += 0.10 * periodic_noise(n, 300, 3500) * (0.6 + 0.4 * np.sin(2 * np.pi * fire / 4 * t))
    return np.tanh(out * 1.5) * 0.7


def rotor(seconds=2.0, chop=24):
    """桨叶一下一下地切空气。"""
    n = int(RATE * seconds)
    t = np.arange(n) / RATE
    beat = (0.5 + 0.5 * np.cos(2 * np.pi * chop * t)) ** 3
    out = periodic_noise(n, 60, 2200, 0.8) * (0.25 + beat) + 0.5 * beat * np.sin(2 * np.pi * chop * 3 * t)
    return np.tanh(out / np.abs(out).max() * 1.4) * 0.6


for name, wave in (("engine", engine()), ("rotor", rotor())):
    path = os.path.join(HERE, "..", "..", "creation-expansion", "src", "main", "resources", "lordera_assets", "sounds", name + ".ogg")
    sf.write(path, wave.astype(np.float32), RATE, format="OGG", subtype="VORBIS")
    print(path, os.path.getsize(path), "seam", abs(wave[0] - wave[-1]).round(3))
