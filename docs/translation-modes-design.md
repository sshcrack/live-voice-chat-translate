# Translation modes: server-side, speak-translate, listen-translate

Status: proposal (2026-12-02). Nothing here is built yet except what "Already in place" lists.
Open questions for the user are at the end.

## Goal

- **a. Server-side.** Only the server installs the mod (plus Simple Voice Chat and Gemini Live Library).
  Players need nothing beyond SVC. Speech is translated into each listener's language automatically.
- **b. Speak-translate.** A player opts in to have their own speech translated for others.
- **c. Listen-translate.** A player opts in to hear others translated into their language.

## Core model: one engine, per-player language profiles

Each player has:

- `understands`: one or more language codes. The default comes from the Minecraft client language
  (`de_de` becomes `de`), which the server receives from every client. Players override it with a command.
- `speaks`: optional. The translate model detects the source language on its own, so this only matters
  to skip translation when speaker and listener already share a language.
- `translateMe` (b) and `translateOthers` (c): opt-in flags.

A (speaker, listener) pair needs translation when the listener hears the speaker, either through
proximity or the same group, and either the speaker set `translateMe` or the listener set `translateOthers`.
The pair is skipped when the listener understands the speaker's language. b and c are the same engine
with a different opt-in.

**Sessions are keyed by (speaker, target language), not per listener.** Five German listeners of one
English speaker share one session. Cost therefore scales with the number of distinct target languages in
earshot of an active speaker, not with the player count. Per the docs, `echoTargetLanguage: false` makes the
model stay silent when the speaker already uses the target language, so a session can be shared even
before the speaker's language is known. Not live-tested yet; the client mod sends `true` by default
("Repeat speech already in my language" in Advanced settings switches it to `false`).

## Server-only operation (Simple Voice Chat server API)

Verified against `voicechat-api` 2.6.13:

| Need | API |
|---|---|
| Speaker audio | `MicrophonePacketEvent`: Opus frames per speaker. Decode with `api.createDecoder()` (48 kHz, 20 ms), resample to 16 kHz, send in ~100 ms chunks. |
| Who hears whom | `EntitySoundPacketEvent` / `LocationalSoundPacketEvent` / `StaticSoundPacketEvent` fire once **per receiver**, with `getReceiverConnection()`, `getSenderConnection()` and `getSource()` (`proximity`/`group`/...). This gives the listener set for free, honoring SVC's range, groups and whisper. |
| Mute the original for one listener | Same events are cancellable per receiver (`cancel()`). |
| Play translation positionally | `createEntityAudioChannel(id, speakerEntity)` with `setFilter(listener predicate)`; one channel per (speaker, language). |
| Play translation in a group (non-positional) | `createStaticAudioChannel(id)` plus `addTarget(connection)` per listener. |
| Encode output | `api.createEncoder()`, one per output channel (Opus encoders keep state). |
| Volume slider for players | `registerVolumeCategory(...)` ("Translations"), set on the channel. Only effective for clients with SVC, which listeners have anyway. |

Translated audio arrives at 24 kHz. It gets resampled to 48 kHz, cut into 960-sample frames and paced
by `createAudioPlayer(channel, encoder, supplier)`, which pulls one frame every 20 ms. This also fixes a
client-mode limitation (below): the translation keeps playing after the speaker stops.

**Language default without the client mod.** 1.20.2+ exposes the client language via
`ServerPlayer.clientInformation().language()`. 1.20.1 and older store it in a private `ServerPlayer`
field, which needs a small accessor mixin per version. Verify this per version when building.

**Commands** (server, no client mod): `/translate lang <code>[,<code>]`, `/translate me on|off` (b),
`/translate others on|off` (c), `/translate status`, and an admin `/translate sessions`. Per-player
settings persist in `world/data/live_voice_translate/players.json`.

**Captions** (optional, cheap): request `outputAudioTranscription` and show the text in the listener's
action bar, which vanilla clients render. This needs no extra session.

## Output mode: mute the original or mix it

Per listener, with a server default:

- **Replace:** cancel the original packet for this listener and play only the translation. This is the
  clearest option, but the listener hears silence for ~1.6 s at the start of each utterance (measured, see below).
- **Duck:** keep the original at reduced volume under the translation. SVC packets carry no volume, so
  ducking means decoding the original, scaling it and re-encoding it into the translation channel, while
  cancelling the original packet. That costs one encode per (speaker, language), which the output channel
  pays anyway, plus a decode the input side already does.
- **Captions only:** no audio session output, only text. It still needs the Live session.

My recommendation is duck as the default, because you still hear who is talking. **This is the user's call.**

## Cost and socket limits

Measured and documented numbers:

- Pricing (paid tier, gemini-4-live-translate): about **$0.037 per session-minute** of streamed audio
  (input $0.0053/min plus output $0.0315/min, 25 tokens/s each way). The free tier is free.
- Rate limit is TPM only: a busy session uses ~3,000 TPM (50 tokens/s). That allows ~6 concurrent busy
  sessions on Free (20k TPM), ~33 on Tier 1 (100k), ~330 on Tier 2.
- Sessions only stream while someone talks. Idle sessions close after 5 s, which already exists.

Controls to build:

- `maxSessions`: global cap. When full, prefer sessions with the most listeners, then the nearest.
  The client-only path is capped at 3 today.
- `maxSessionsPerSpeaker`: caps the fan-out of one speaker across languages (default 3).
- Optional `dailyMinuteBudget`: counts streamed session-minutes and stops opening sessions when spent.
- Permission node `live_voice_translate.use`, plus op-only admin commands.
- Default on or opt-in: **the user's call** (see questions).

## Session lifetime: goAway and resumption

- A connection lasts about 10 minutes. The server sends `goAway` first.
- **Implemented:** on goAway, `PlayerTranslateSession` opens a replacement connection and keeps feeding
  the old one until the replacement is ready, then closes the old one. Unit-tested with fake connections.
- Session resumption: live-tested on gemini-4-live-translate. A setup with `sessionResumption: {}` is
  accepted, and the server sends resumable handles (5 in ~9 s). Translation needs no conversation
  history, so the fresh replacement above is enough. Resumption could later preserve the instant voice
  replication state across the handover, if that turns out to be audible.
- Audio-only sessions are capped at 15 minutes without context compression. A replacement every ~10 minutes
  also resets that, so compression is not needed.

## Client mode (shipped in 0.1.0)

The listener's client translates incoming voices with the player's own key (c), or since 0.2.0 with single-use
ephemeral tokens the server mints with its own key (`serverkey` package: `server_key` channel, offer / request /
response, tokens locked to the requested translate setup, per-player hourly limit). It is opt-in (off until the
player accepts the privacy notice and switches it on in the setup screen) and handles proximity (entity),
locational and group (static) voice packets.

Speaker consent gate (release blocker, implemented): the client can't know on its own whether a speaker agreed,
so the server side of the same mod is required. Consent v2: a speaker opts in only with the "My voice" switch in
their own mod (setup page or Config, default off, `ModConfig.shareMyVoice` plus the notice version it was turned
on for). Their client (`MyVoice`) reports it on every connection over an optional serverbound payload
(`consent_state`: protocol, notice version, on/off); the server keeps it in memory for that connection only
(`ConsentSessions`, cleared on join, leave and server stop; nothing on disk) and sends the list of consenting
UUIDs to clients with the mod (`consent_list`, protocol 2, notice v4). Commands only explain and withdraw;
`accept` is refused, so a client without the mod can never be listed. Withdrawal by command also tells the
speaker's client to switch off (`consent_revoked`). `TranslationManager` checks
`SpeakerConsent.allows(senderId)` before touching a frame; no list, an unknown protocol/notice version, an
offline-mode server or leaving the server means nobody. A list without a speaker closes their session at once and
drops unsent and unplayed audio. Plugin channels (random ids) are never in the list, so they are not translated.
Only 1.21.1-neoforge and 1.20.1-forge have the server side; other targets translate nobody.

- Each speaker's original audio is ducked (default 25%) and the translation plays through a client audio
  channel of the same kind, fed by a 20 ms timer, so the tail plays after the speaker stops.
- A session closes 5 s after the speaker's last packet once its playback has drained, or after 8 s at the
  latest: Gemini keeps streaming silent output while a connection is open, so playback never drains by itself.
- Up to 3 speakers at once (nearest first); the rest wait and are heard untranslated.
- Key, model and language errors pause translation until the setting changes; quota errors back off 60 s,
  others 10 s. Errors show in chat and in the settings screen.

b is also possible client-side: `ClientSoundEvent.setRawAudio` can replace outgoing mic audio. If both
sides have the mod, the client should defer to the server.

## Already in place (this branch)

- Default model `gemini-4-live-translate`, with 3.5 selectable in Advanced settings.
- ~100 ms input chunks, goAway handover.
- First-run setup, settings and advanced screens (1.20.1-1.21.1), key test, opt-in config.
- Unit tests, plus an opt-in live smoke test and an in-game test speaker (`-Dlive_voice_translate.testSpeaker`).

## Suggested build order

1. Server-side c: locale default, commands, entity-channel playback, captions.
2. Session sharing per (speaker, language), plus caps and budget.
3. b (`translateMe`).
4. Duck mixing.
5. More client-mode targets (Fabric with Mod Menu, newer Minecraft versions once the library is built for them).

## Open questions for the user

1. Default output: **duck** (recommended), **replace**, or captions only?
2. Server default: **opt-in per player** (recommended for cost control) or on for everyone whose
   language differs?
3. Limits: a default `maxSessions`, and whether to ship a daily minute budget (e.g. 600 min/day ≈ $22/day worst case).
4. Does client-only mode still matter, or is the focus server-first?
5. The Gemini Live Library stays a separate mod, but it only publishes 1.20.1-forge and 1.21.1-neoforge.
   Server-side on Fabric or other versions needs the library to publish more targets.
