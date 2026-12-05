#!/usr/bin/env bash
# Live round trip: synthetic speech (Piper TTS) -> the mod's translate session -> Gemini Live -> translated audio
# -> independent transcription (faster-whisper) -> checks per case (language, expected words, cut-off tail,
# nothing after withdrawal, silence stays silent). Uses your Gemini quota; synthetic voices only.
#
#   LIVE_TRANSLATE_SMOKE_KEY_FILE=path/to/config-with-geminiApiKey scripts/live-roundtrip.sh [case,case,...]
#
# Environment:
#   LIVE_TRANSLATE_SMOKE_KEY_FILE  file containing geminiApiKey: "..." (never printed)
#   PIPER                          piper executable (pip install piper-tts)
#   PIPER_VOICE_DE / PIPER_VOICE_EN  .onnx voices, e.g. de_DE-thorsten-medium / en_US-lessac-medium
#   STT_PYTHON                     python with faster-whisper==1.1.1 and numpy
#   ROUNDTRIP_DIR                  work folder (default build/roundtrip); clips are reused if present
#   WHISPER_MODEL                  default small
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIR="${ROUNDTRIP_DIR:-$ROOT/build/roundtrip}"
IN="$DIR/in"; OUT="$DIR/out"
: "${LIVE_TRANSLATE_SMOKE_KEY_FILE:?set LIVE_TRANSLATE_SMOKE_KEY_FILE}"
: "${PIPER:?set PIPER}" "${PIPER_VOICE_DE:?set PIPER_VOICE_DE}" "${PIPER_VOICE_EN:?set PIPER_VOICE_EN}" "${STT_PYTHON:?set STT_PYTHON}"
mkdir -p "$IN"; rm -rf "$OUT"

say() { # name voice text
    [ -f "$IN/$1.wav" ] && return
    echo "$3" | "$PIPER" -m "$2" -f "$IN/$1.raw.wav" >/dev/null 2>&1
    ffmpeg -loglevel error -y -i "$IN/$1.raw.wav" -ar 48000 -ac 1 -sample_fmt s16 "$IN/$1.wav"
    rm -f "$IN/$1.raw.wav"
}
say long_de "$PIPER_VOICE_DE" "Hallo zusammen. Wir treffen uns heute Abend am Dorfplatz. Bringt bitte Holz und Fackeln mit, denn wir wollen eine Brücke über den Fluss bauen. Danach gehen wir gemeinsam in die Höhle und suchen nach Eisen und Diamanten. Passt auf die Zombies auf!"
say short_de "$PIPER_VOICE_DE" "Vorsicht, hinter dir ist ein Creeper!"
say pause_a_de "$PIPER_VOICE_DE" "Ich baue gerade ein Haus aus Stein."
say pause_b_de "$PIPER_VOICE_DE" "Kannst du mir bitte etwas Glas bringen?"
say english_en "$PIPER_VOICE_EN" "Let's meet at the old castle next to the lake."

cd "$ROOT"
env -u GEMINI_LIVE_LIBRARY_DIR -u GEMINI_API_KEY LIVE_TRANSLATE_ROUNDTRIP_IN="$IN" LIVE_TRANSLATE_ROUNDTRIP_OUT="$OUT" \
    LIVE_TRANSLATE_ROUNDTRIP_CASES="${1:-}" \
    ./gradlew :1.21.1-fabric:test --tests '*LiveRoundTripTest*' --rerun --no-daemon -q || echo "(the Java side reported problems, see above; checking the audio anyway)"
"$STT_PYTHON" -I "$ROOT/scripts/roundtrip_check.py" "$OUT" --model "${WHISPER_MODEL:-small}"
