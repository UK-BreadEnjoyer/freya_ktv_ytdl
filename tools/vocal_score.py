#!/usr/bin/env python3
"""Vocal-removal scorer: rewards removing the singer AND keeping the music.

Inputs are the true stems (vocals, accompaniment) and the method's
accompaniment estimate, all float arrays shaped (samples,) or
(samples, channels) at the same sample rate.

  vocal_removed_db : how far the singer is pushed down in the estimate
                     (energy of the true vocal inside the estimate vs
                     the original vocal). Higher = cleaner removal.
  music_kept_db    : energy of the true accompaniment inside the
                     estimate vs the original accompaniment. 0 dB =
                     all of it kept; -10 dB = most of the music lost.
  score (0-100)    : geometric mean of the two sub-scores, so a method
                     that wipes the vocal by also deleting the band
                     (or keeps everything, singer included) scores low.
"""
import sys
import numpy as np


def _mono2d(x):
    x = np.asarray(x, dtype=np.float64)
    return x[:, None] if x.ndim == 1 else x


def _component(est, ref):
    """Projection of est onto ref (single gain per channel set)."""
    num = float(np.sum(est * ref))
    den = float(np.sum(ref * ref)) + 1e-12
    g = num / den
    return g * ref, g


def score(vocals, accomp, est_accomp):
    v, a, e = _mono2d(vocals), _mono2d(accomp), _mono2d(est_accomp)
    n = min(len(v), len(a), len(e))
    v, a, e = v[:n], a[:n], e[:n]
    e_voc, gv = _component(e, v)
    e_mus, ga = _component(e, a)
    vocal_left = float(np.sum(e_voc ** 2)) / (float(np.sum(v ** 2)) + 1e-12)
    music_left = float(np.sum(e_mus ** 2)) / (float(np.sum(a ** 2)) + 1e-12)
    removed_db = -10 * np.log10(vocal_left + 1e-12)
    kept_db = 10 * np.log10(music_left + 1e-12)
    # Residual nobody asked for (artefacts / noise) also counts as damage.
    resid = e - e_voc - e_mus
    artefact_db = 10 * np.log10(float(np.sum(resid ** 2)) /
                                (float(np.sum(a ** 2)) + 1e-12) + 1e-12)
    remove_s = min(1.0, max(0.0, (removed_db - 3.0) / 22.0))   # <3 dB = nothing removed, 25 dB = excellent
    keep_s = min(1.0, max(0.0, (kept_db + 6.0) / 6.0))         # 0 dB perfect, -6 dB zero
    clean_s = min(1.0, max(0.0, (-artefact_db) / 15.0 + 0.0))  # artefacts 15 dB under music
    total = 100.0 * (remove_s * keep_s) ** 0.5 * (0.5 + 0.5 * clean_s)
    return {"score": round(float(total), 1),
            "vocal_removed_db": round(float(min(removed_db, 60)), 1),
            "music_kept_db": round(float(max(kept_db, -60)), 1),
            "artefact_db": round(float(max(artefact_db, -60)), 1)}


def _demo():
    rng = np.random.default_rng(1)
    sr, n = 22050, 22050 * 8
    t = np.arange(n) / sr
    vocal = 0.3 * np.sin(2 * np.pi * (300 + 60 * np.sin(2 * np.pi * .5 * t)) * t)
    vocals = np.stack([vocal, vocal], 1)
    bass = 0.3 * np.sin(2 * np.pi * 70 * t)                 # centre-panned
    gtr = 0.2 * np.sin(2 * np.pi * 440 * t + rng.random())
    keys = 0.2 * np.sin(2 * np.pi * 660 * t + rng.random())
    accomp = np.stack([bass + gtr, bass + keys], 1)         # bass is centred
    mix = vocals + accomp
    cases = {
        "perfect": accomp,
        "no removal (mix)": mix,
        "silence": np.zeros_like(mix),
        "centre cut (side only)": np.stack([(mix[:, 0] - mix[:, 1]) / 2,
                                            (mix[:, 1] - mix[:, 0]) / 2], 1),
        "removed vocal, half the music": 0.5 * accomp,
        "clean + noise": accomp + 0.05 * rng.standard_normal(accomp.shape),
    }
    for name, est in cases.items():
        print(f"{name:32s}", score(vocals, accomp, est))


if __name__ == "__main__":
    _demo()
