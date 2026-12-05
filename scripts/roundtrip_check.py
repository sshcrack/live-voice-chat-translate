#!/usr/bin/env python3
"""Checks the output of LiveRoundTripTest with an independent transcription (faster-whisper, runs offline on CPU).

usage: roundtrip_check.py OUT_DIR [--model small]
Needs numpy and faster-whisper (pip install faster-whisper==1.1.1). Exit code 1 if any case fails.
"""
import json
import sys
import wave
from pathlib import Path

import numpy as np

# Per case: language Whisper must detect, word groups that must appear (any word of a group counts),
# words that must not appear, and "silent" for cases that must produce no speech.
EXPECT = {
    "continuous_de_en": dict(lang="en", need=[["hello", "everyone", "hi "], ["square", "village", "plaza"], ["bridge"],
                                             ["river"], ["cave"], ["iron"], ["diamond"], ["zombie"]]),
    "short_de_en": dict(lang="en", need=[["creeper"], ["behind"]]),
    "pause_de_en": dict(lang="en", need=[["house"], ["stone"], ["glass"]]),
    "chopped_de_en": dict(lang="en", need=[["bridge"], ["river"], ["cave"], ["iron"], ["diamond"], ["zombie"]], min_hits=5),
    "continuous_de_es": dict(lang="es", need=[["puente"], ["río", "rio"], ["cueva"], ["diamante"], ["zombi"]]),
    "english_echo_en": dict(lang="en", need=[["castle"], ["lake"]]),
    "english_no_echo_en": dict(info_only=True),
    "withdraw_de_en": dict(lang="en", need=[["hello", "everyone", "hi "]], forbid=["diamond", "zombie"], closed_by="withdraw"),
    "quiet_room_en": dict(silent=True),
}
VOICED_RMS = 600  # 16-bit RMS of a 100 ms window that counts as speech


def read_wav(path):
    with wave.open(str(path)) as w:
        rate = w.getframerate()
        pcm = np.frombuffer(w.readframes(w.getnframes()), np.int16).astype(np.float32)
    return pcm, rate


def voiced_windows(pcm, rate):
    n = rate // 10
    windows = len(pcm) // n
    if windows == 0:
        return np.zeros(0, bool)
    rms = np.sqrt(np.mean(pcm[: windows * n].reshape(windows, n) ** 2, axis=1))
    return rms > VOICED_RMS


def main():
    out = Path(sys.argv[1])
    model_name = sys.argv[sys.argv.index("--model") + 1] if "--model" in sys.argv else "small"
    from faster_whisper import WhisperModel
    model = WhisperModel(model_name, device="cpu", compute_type="int8")
    failed = 0
    for meta_path in sorted(out.glob("*.json")):
        meta = json.loads(meta_path.read_text())
        name = meta["case"]
        exp = EXPECT.get(name, {})
        pcm, rate = read_wav(out / f"{name}.wav")
        voiced = voiced_windows(pcm, rate)
        problems = []
        text, lang = "", "-"
        if voiced.any():
            audio16k = np.interp(np.arange(0, len(pcm), rate / 16000), np.arange(len(pcm)), pcm) / 32768
            segments, info = model.transcribe(audio16k.astype(np.float32), beam_size=5)
            text = " ".join(s.text.strip() for s in segments)
            lang = info.language
            last_voiced = (np.nonzero(voiced)[0][-1] + 1) / 10
            total = len(voiced) / 10
            # The session's audio runs in real time until it is closed; speech up to the very end means it was cut off.
            if meta["closedBy"] != "withdraw" and total - last_voiced < 0.5:
                problems.append(f"speech runs until the close ({last_voiced:.1f} of {total:.1f} s): cut off?")
        low = " " + text.lower() + " "
        if exp.get("silent"):
            if voiced.any():
                problems.append(f"expected no speech, got {voiced.sum() / 10:.1f} s")
        elif not exp.get("info_only"):
            if exp.get("lang") and lang != exp["lang"]:
                problems.append(f"language {lang}, expected {exp['lang']}")
            groups = exp.get("need", [])
            hits = [g for g in groups if any(w in low for w in g)]
            if len(hits) < exp.get("min_hits", len(groups)):
                missing = [g[0].strip() for g in groups if g not in hits]
                problems.append(f"missing: {', '.join(missing)}")
            bad = [w for w in exp.get("forbid", []) if w in low]
            if bad:
                problems.append(f"should not contain: {', '.join(bad)}")
        if exp.get("closed_by") and meta["closedBy"] != exp["closed_by"]:
            problems.append(f"closed by {meta['closedBy']}, expected {exp['closed_by']}")
        if meta["audioAfterCloseMs"] > 200:
            problems.append(f"{meta['audioAfterCloseMs']} ms of audio arrived after close")
        status = "INFO" if exp.get("info_only") else ("FAIL" if problems else "ok")
        failed += status == "FAIL"
        print(f"[{status}] {name}: lang={lang}, first audio {meta['firstAudioMs']} ms, closed by {meta['closedBy']} "
              f"{meta['closedAfterInputEndMs']} ms after input end")
        print(f"       whisper: {text or '(no speech)'}")
        if meta.get("modelTranscript"):
            print(f"       gemini : {meta['modelTranscript']}")
        for p in problems:
            print(f"       -> {p}")
    print(f"\n{failed} failed")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
