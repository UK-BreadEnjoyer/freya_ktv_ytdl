#!/usr/bin/env python3
"""Score vocal removal on your own stems.

Folder layout (16/24-bit or float WAV, same length and sample rate):
  songs/<name>/vocals.wav
  songs/<name>/accompaniment.wav
  songs/<name>/estimate.wav      <- the app's music-only export (optional)

Without estimate.wav it scores a plain centre-cut baseline, so you can
see how far the app's methods are ahead of the simplest approach.

  python3 score_folder.py songs/
"""
import os
import sys
import numpy as np
from scipy.io import wavfile
from vocal_score import score


def load(path):
    sr, x = wavfile.read(path)
    if x.dtype.kind == "i":
        x = x.astype(np.float64) / np.iinfo(x.dtype).max
    else:
        x = x.astype(np.float64)
    return sr, (x[:, None] if x.ndim == 1 else x)


def centre_cut(mix):
    if mix.shape[1] < 2:
        return mix
    side = (mix[:, 0] - mix[:, 1]) / 2
    return np.stack([side, -side], 1)


def main(root):
    rows = []
    for name in sorted(os.listdir(root)):
        d = os.path.join(root, name)
        vp, ap = os.path.join(d, "vocals.wav"), os.path.join(d, "accompaniment.wav")
        if not (os.path.isfile(vp) and os.path.isfile(ap)):
            continue
        _, v = load(vp)
        _, a = load(ap)
        n = min(len(v), len(a))
        v, a = v[:n], a[:n]
        ep = os.path.join(d, "estimate.wav")
        if os.path.isfile(ep):
            est = load(ep)[1]
            label = "estimate"
        else:
            est = centre_cut(v + a)
            label = "centre-cut baseline"
        r = score(v, a, est)
        rows.append(r["score"])
        print(f"{name:30s} {label:20s} {r}")
    if rows:
        print(f"\nsongs: {len(rows)}  mean score: {np.mean(rows):.1f}")
    else:
        print("no song folders found")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "songs")
