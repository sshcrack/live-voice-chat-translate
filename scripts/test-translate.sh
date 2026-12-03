#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

ACTIVE_VERSION="$(cat "$PROJECT_DIR/.sc_active_version")"
VERSION_RUN_DIR="$PROJECT_DIR/versions/$ACTIVE_VERSION/run"

# Cache downloads in the root run dir, then sync to the active version
CACHE_CONFIG_DIR="$PROJECT_DIR/run/config/live_voice_translate"
CACHE_DEVTEST_DIR="$CACHE_CONFIG_DIR/devtest"

CONFIG_DIR="$VERSION_RUN_DIR/config/live_voice_translate"
DEVTEST_DIR="$CONFIG_DIR/devtest"

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

cleanup() {
    echo ""
    echo "Cleaning up..."
    cd "$PROJECT_DIR" 2>/dev/null
    ./gradlew "Refresh active project" > /dev/null 2>&1 || true
    echo "Done"
}

trap cleanup EXIT

echo "=================================="
echo " Live Voice Chat Translate - Test"
echo "=================================="

# ── Parse arguments ──────────────────────────────────────
ADD_SOURCE=""

while [ $# -gt 0 ]; do
    case "$1" in
        -*)
            echo -e "${RED}Unknown option: $1${NC}"
            echo "Usage: $0 [url-or-file]"
            exit 1
            ;;
        *)
            ADD_SOURCE="$1"
            shift
            ;;
    esac
done

# ── Check API key ──────────────────────────────────────
if [ -z "${GEMINI_API_KEY:-}" ]; then
    if [ -f "$PROJECT_DIR/.env" ]; then
        export "$(grep -E '^GEMINI_API_KEY=' "$PROJECT_DIR/.env" | xargs)"
    fi
fi

if [ -z "${GEMINI_API_KEY:-}" ]; then
    echo -e "${RED}ERROR: GEMINI_API_KEY not set${NC}"
    echo "  export GEMINI_API_KEY='your-key-here'"
    echo "  Or create a .env file with: GEMINI_API_KEY=your-key-here"
    exit 1
fi
echo -e "${GREEN}✓ GEMINI_API_KEY set${NC}"

# ── Ensure directories exist ────────────────────────────
mkdir -p "$CACHE_DEVTEST_DIR"

# ── Read speech_files.txt ──────────────────────────────
SPEECH_FILE="$SCRIPT_DIR/speech_files.txt"
DOWNLOADED=0

if [ -f "$SPEECH_FILE" ]; then
    echo "Reading: $SPEECH_FILE"
    while IFS= read -r URL; do
        # Trim whitespace
        URL="$(echo "$URL" | xargs)"

        # Skip comments and empty lines
        [[ -z "$URL" ]] && continue
        [[ "$URL" == \#* ]] && continue

        # Derive filename from URL basename, ensure uniqueness
        OUTPUT_NAME="$(basename "$URL")"
        OUTPUT_NAME="${OUTPUT_NAME%.*}.wav"
        OUTPUT_PATH="$CACHE_DEVTEST_DIR/$OUTPUT_NAME"

        # Check if any variant of this file already exists (skip download)
        BASE="${OUTPUT_NAME%.wav}"
        already_had=false
        if [ -f "$OUTPUT_PATH" ]; then
            already_had=true
        else
            for f in "$CACHE_DEVTEST_DIR/${BASE}"_*.wav; do
                if [ -f "$f" ]; then
                    already_had=true
                    break
                fi
            done
        fi

        if [ "$already_had" = true ]; then
            echo -e "${GREEN}  ✓ Already cached: $OUTPUT_NAME${NC}"
            continue
        fi

        # Ensure unique filename (handle filename collisions)
        if [ -f "$OUTPUT_PATH" ]; then
            N=1
            while [ -f "$CACHE_DEVTEST_DIR/${BASE}_${N}.wav" ]; do
                N=$((N + 1))
            done
            OUTPUT_NAME="${BASE}_${N}.wav"
            OUTPUT_PATH="$CACHE_DEVTEST_DIR/$OUTPUT_NAME"
        fi

        echo "  Downloading: $URL -> $OUTPUT_NAME"

        TMPFILE=$(mktemp)
        if command -v curl &>/dev/null; then
            curl -sL -o "$TMPFILE" "$URL" || { echo -e "${RED}  Failed to download${NC}"; rm -f "$TMPFILE"; continue; }
        elif command -v wget &>/dev/null; then
            wget -q -O "$TMPFILE" "$URL" || { echo -e "${RED}  Failed to download${NC}"; rm -f "$TMPFILE"; continue; }
        else
            echo -e "${RED}  Need curl or wget${NC}"
            rm -f "$TMPFILE"
            continue
        fi

        if command -v ffmpeg &>/dev/null; then
            ffmpeg -y -i "$TMPFILE" -ar 48000 -ac 1 -sample_fmt s16 "$OUTPUT_PATH" 2>/dev/null
            echo -e "${GREEN}  ✓ Saved: $OUTPUT_PATH${NC}"
            DOWNLOADED=$((DOWNLOADED + 1))
        else
            if [[ "$URL" == *.wav ]]; then
                cp "$TMPFILE" "$OUTPUT_PATH"
                echo -e "${YELLOW}  ⚠ No ffmpeg — copied as-is (must be 48kHz 16-bit mono)${NC}"
                DOWNLOADED=$((DOWNLOADED + 1))
            else
                echo -e "${RED}  Need ffmpeg to convert non-WAV files${NC}"
            fi
        fi
        rm -f "$TMPFILE"
    done < "$SPEECH_FILE"
fi

# ── Handle single URL argument (legacy) ──────────────────
if [ -n "$ADD_SOURCE" ] && [ "$DOWNLOADED" -eq 0 ]; then
    OUTPUT_NAME="$(basename "$ADD_SOURCE")"
    OUTPUT_NAME="${OUTPUT_NAME%.*}.wav"
    OUTPUT_PATH="$CACHE_DEVTEST_DIR/$OUTPUT_NAME"
    if [ -f "$OUTPUT_PATH" ]; then
        echo -e "${GREEN}  ✓ Already cached: $OUTPUT_NAME${NC}"
        DOWNLOADED=1
    else
        TMPFILE=$(mktemp)
        if [[ "$ADD_SOURCE" =~ ^https?:// ]]; then
            echo "Downloading: $ADD_SOURCE"
            if command -v curl &>/dev/null; then
                curl -sL -o "$TMPFILE" "$ADD_SOURCE"
            elif command -v wget &>/dev/null; then
                wget -q -O "$TMPFILE" "$ADD_SOURCE"
            else
                echo -e "${RED}Need curl or wget${NC}"
                rm -f "$TMPFILE"
                exit 1
            fi
            ADD_SOURCE="$TMPFILE"
        fi

        if command -v ffmpeg &>/dev/null; then
            echo "Converting to 48kHz 16-bit mono WAV..."
            ffmpeg -y -i "$ADD_SOURCE" -ar 48000 -ac 1 -sample_fmt s16 "$OUTPUT_PATH" 2>/dev/null
            echo -e "${GREEN}✓ Saved: $OUTPUT_PATH${NC}"
            DOWNLOADED=$((DOWNLOADED + 1))
        else
            if [[ "$ADD_SOURCE" == *.wav ]]; then
                cp "$ADD_SOURCE" "$OUTPUT_PATH"
                echo -e "${YELLOW}⚠ No ffmpeg — copied as-is${NC}"
                DOWNLOADED=$((DOWNLOADED + 1))
            else
                echo -e "${RED}Need ffmpeg to convert non-WAV files${NC}"
                exit 1
            fi
        fi

        if [[ "$ADD_SOURCE" =~ ^https?:// ]] && [ -f "$TMPFILE" ]; then
            rm -f "$TMPFILE"
        fi
    fi
fi

# ── Show current test files ─────────────────────────────
WAV_COUNT=$(find "$CACHE_DEVTEST_DIR" -name '*.wav' 2>/dev/null | wc -l)

if [ "$WAV_COUNT" -eq 0 ]; then
    echo ""
    echo -e "${YELLOW}No WAV files in $CACHE_DEVTEST_DIR${NC}"
    echo "  Create a speech list at:"
    echo "    $SPEECH_FILE"
    echo "  Format (one URL per line):"
    echo "    https://example.com/audio_fr.wav"
    echo "    https://example.com/speech_de.wav"
    echo ""
    echo "  Or place .wav files directly in:"
    echo "    $CACHE_DEVTEST_DIR"
else
    echo ""
    echo -e "${GREEN}✓ $WAV_COUNT test file(s) ready:${NC}"
    for f in "$CACHE_DEVTEST_DIR"/*.wav; do
        [ -f "$f" ] || continue
        BASENAME=$(basename "$f" .wav)
        DURATION="?"
        if command -v ffprobe &>/dev/null; then
            DURATION=$(ffprobe -v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 "$f" 2>/dev/null || echo "?")
        fi
        echo "    $BASENAME  (${DURATION}s)"
    done
    echo ""
    echo "  Syncing to: $DEVTEST_DIR"
fi

# ── Pick the recording the test speaker plays ─────────────
TEST_WAV="$(find "$CACHE_DEVTEST_DIR" -name '*.wav' 2>/dev/null | sort | head -n 1)"
if [ -z "$TEST_WAV" ]; then
    echo -e "${RED}No test recording; add one first (see above)${NC}"
    exit 1
fi

# ── Launch the dev client ───────────────────────────────
echo ""
echo "=================================="
echo " Launching Minecraft (test speaker)"
echo "=================================="
echo ""
echo "  1. Finish the Live Voice Chat Translate setup (the key comes from GEMINI_API_KEY)"
echo "     and Simple Voice Chat's own setup (press V)."
echo "  2. Open a singleplayer world: ~5 s after voice chat connects, the integrated server"
echo "     plays $(basename "$TEST_WAV") to you under your own player id."
echo "  3. It is only translated after you switch on \"My voice\" yourself (Mods > Live Voice"
echo "     Chat Translate > Config > My voice; off again there or with /voicetranslate consent"
echo "     withdraw). Rejoin the world to replay it."
echo "  Use only synthetic speech or recordings of people who agreed to this use."
echo ""

cd "$PROJECT_DIR"
export LIVE_VOICE_TRANSLATE_TEST_SPEAKER="$TEST_WAV"
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dlive_voice_translate.testSpeaker.as=self"
# The test speaker only exists in devtools builds (never in releases).
./gradlew "Refresh active project" -Plive_voice_translate.devtools=true > /dev/null 2>&1
./gradlew runActiveClient -Plive_voice_translate.devtools=true
