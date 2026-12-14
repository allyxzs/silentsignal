#!/usr/bin/env python3
"""Gera um GIF do espectrograma de um WAV do SilentSignal.

Uso:
    python3 generate_gif.py mensagem.wav [saida.gif] ["texto da mensagem"]

Requer Pillow (pip install pillow). Usa numpy se estiver disponível.
Na 1.0.0 este arquivo era só um placeholder que imprimia "done" e o
README apontava para um docs/demo.gif que nunca existiu.
"""
import math
import struct
import sys
import wave

from PIL import Image, ImageDraw, ImageFont

def _font(size, bold=False):
    for candidate in ("/usr/share/fonts/truetype/dejavu/DejaVuSans%s.ttf" % ("-Bold" if bold else ""),
                      "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf"):
        try:
            return ImageFont.truetype(candidate, size)
        except OSError:
            continue
    return ImageFont.load_default()

BG = (11, 16, 38)
PANEL = (20, 27, 61)
TEAL = (45, 212, 191)
AMBER = (251, 191, 36)
MUTED = (147, 160, 212)
INK = (232, 236, 255)
TONES = [(700, "preâmbulo 700"), (1200, "bit 0 · 1200"), (2200, "bit 1 · 2200")]
MAX_FREQ = 3200


def read_wav(path):
    with wave.open(path, "rb") as wav:
        rate = wav.getframerate()
        channels = wav.getnchannels()
        width = wav.getsampwidth()
        frames = wav.readframes(wav.getnframes())
    if width != 2:
        raise SystemExit("Só WAV PCM 16-bit é suportado por este script")
    values = struct.unpack("<%dh" % (len(frames) // 2), frames)
    mono = [values[i] / 32768.0 for i in range(0, len(values), channels)]
    return mono, rate


def spectrogram(samples, rate, columns=180, fft_size=2048):
    """Magnitudes por coluna (tempo) x faixa de frequência (0..MAX_FREQ)."""
    try:
        import numpy as np
        data = np.array(samples, dtype=float)
        window = np.hanning(fft_size)
        hop = max(1, (len(data) - fft_size) // columns) if len(data) > fft_size else 1
        max_bin = int(MAX_FREQ * fft_size / rate)
        cols = []
        for c in range(columns):
            start = min(c * hop, max(0, len(data) - fft_size))
            frame = data[start:start + fft_size]
            if len(frame) < fft_size:
                frame = np.pad(frame, (0, fft_size - len(frame)))
            mags = np.abs(np.fft.rfft((frame - frame.mean()) * window))[:max_bin]
            cols.append(mags / fft_size)
        return cols, max_bin
    except ImportError:
        hop = max(1, (len(samples) - fft_size) // columns) if len(samples) > fft_size else 1
        freqs = [MAX_FREQ * i / 64 for i in range(64)]
        cols = []
        for c in range(columns):
            start = min(c * hop, max(0, len(samples) - fft_size))
            frame = samples[start:start + fft_size]
            mean = sum(frame) / max(1, len(frame))
            col = []
            for freq in freqs:
                re = im = 0.0
                step = 2 * math.pi * freq / rate
                for i, value in enumerate(frame):
                    w = 0.5 - 0.5 * math.cos(2 * math.pi * i / (fft_size - 1))
                    re += (value - mean) * w * math.cos(step * i)
                    im -= (value - mean) * w * math.sin(step * i)
                col.append(math.hypot(re, im) / fft_size)
            cols.append(col)
        return cols, len(freqs)


def color_for(db):
    """Mapa índigo -> verde-água -> âmbar por intensidade em dB."""
    t = max(0.0, min(1.0, (db + 55) / 45.0))
    if t < 0.55:
        k = t / 0.55
        return tuple(int(PANEL[i] + (TEAL[i] - PANEL[i]) * k) for i in range(3))
    k = (t - 0.55) / 0.45
    return tuple(int(TEAL[i] + (AMBER[i] - TEAL[i]) * k) for i in range(3))


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    wav_path = sys.argv[1]
    out_path = sys.argv[2] if len(sys.argv) > 2 else "demo.gif"
    caption = sys.argv[3] if len(sys.argv) > 3 else ""
    samples, rate = read_wav(wav_path)
    duration = len(samples) / rate
    cols, rows = spectrogram(samples, rate)

    width, height = 960, 540
    plot_x, plot_y, plot_w, plot_h = 70, 110, 840, 300
    frames = []
    total_frames = 36
    for f in range(total_frames):
        img = Image.new("RGB", (width, height), BG)
        draw = ImageDraw.Draw(img)
        draw.text((40, 24), "SilentSignal — espectrograma da transmissão", fill=INK, font=_font(24, True))
        draw.text((40, 58), caption or wav_path, fill=MUTED, font=_font(17))
        draw.rectangle([plot_x, plot_y, plot_x + plot_w, plot_y + plot_h], fill=PANEL)
        visible = int(len(cols) * (f + 1) / total_frames)
        col_w = plot_w / len(cols)
        row_h = plot_h / rows
        for c in range(visible):
            for r in range(rows):
                mag = cols[c][r]
                db = 20 * math.log10(max(1e-6, mag * 2))
                if db < -52:
                    continue
                x = plot_x + c * col_w
                y = plot_y + plot_h - (r + 1) * row_h
                draw.rectangle([x, y, x + col_w + 1, y + row_h + 1], fill=color_for(db))
        for freq, label in TONES:
            y = plot_y + plot_h - freq / MAX_FREQ * plot_h
            draw.line([plot_x, y, plot_x + plot_w, y], fill=(147, 160, 212))
            draw.text((8, y - 9), str(freq), fill=MUTED, font=_font(15))
        # forma de onda
        wave_y, wave_h = 445, 55
        draw.rectangle([plot_x, wave_y, plot_x + plot_w, wave_y + wave_h], fill=PANEL)
        upto = int(len(samples) * (f + 1) / total_frames)
        step = max(1, len(samples) // plot_w)
        points = []
        for x in range(plot_w):
            idx = x * step
            if idx >= upto:
                break
            peak = max(abs(v) for v in samples[idx:idx + step]) if idx < len(samples) else 0
            points.append((plot_x + x, wave_y + wave_h / 2 - peak * wave_h / 2))
            points.append((plot_x + x, wave_y + wave_h / 2 + peak * wave_h / 2))
        if len(points) > 2:
            draw.line(points, fill=TEAL)
        draw.text((40, height - 30),
                  "%.1f s de áudio · FSK 1200/2200 Hz · símbolo de 50 ms" % duration,
                  fill=MUTED, font=_font(16))
        frames.append(img)
    frames += [frames[-1]] * 6
    frames[0].save(out_path, save_all=True, append_images=frames[1:],
                   duration=90, loop=0)
    print("GIF salvo em", out_path)


if __name__ == "__main__":
    main()
