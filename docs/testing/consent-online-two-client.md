# Speaker consent: online-mode two-client test

Release gate for 0.1.0 (consent v2: protocol 2, notice v3). Needs two Mojang-authenticated accounts whose owners
agreed to take part, a server in **online mode** that only they can join (whitelist), and synthetic speech played
into the speaker's microphone. Never use a recording of anyone who didn't agree.

Use the release jars, never a devtools build; check that the server log has no `TEST BUILD` line.

## Setup

- [ ] Server: NeoForge 1.21.1 (then repeat on Forge 1.20.1) with Simple Voice Chat, Gemini Live Library and the
      candidate jar (record its SHA-256). `online-mode=true`, `white-list=true` with only accounts A and B.
- [ ] Server log on start: `[Consent] Speaker consent ready (protocol 2, notice v3)` and no `TEST BUILD`.
- [ ] Client L (listener, account A): candidate jar, own Gemini key, translation on, target language English.
- [ ] Client S (speaker, account B): same jar, a fresh config (no `live_voice_translate.properties`).
- [ ] A second installation for account B **without** this mod (Simple Voice Chat only).
- [ ] Synthetic German speech routed into S's microphone (virtual mic), voice activation, not muted.
- [ ] On L, watch the client log for `[Consent]`, `[Session …]` and `[WS]` lines, and its connections to
      `generativelanguage.googleapis.com`.

## Cases (expected result in brackets)

1. [ ] B joins **without the mod**, speaks. [L logs `Not translating <B>`, hears B unchanged, no Gemini session.]
2. [ ] B (no mod) types `/voicetranslate consent accept` and `... accept 2`. [Both refused in chat; server logs
       `Refused command opt-in`; L's list stays 0; speaking again opens no session.]
3. [ ] B leaves and joins **with the mod**, fresh config, skips setup. [`My voice` off; server logs nothing for B;
       L's list 0; not translated.]
4. [ ] On S, run setup: privacy page, My voice page, read the notice, switch on, finish. [Server logs
       `<B> switched My voice on (mod client, notice v3)`; L's list 1; S's Config shows "active on this server".]
5. [ ] B speaks. [L opens a session and hears the English translation from B's position; original ducked.]
6. [ ] B logs out. [Server logs `left; their consent ended with the connection`; L's list 0.]
7. [ ] B rejoins **without the mod** on the same account (previously opted in). [Not translated; `accept`
       refused, as in 1–2.]
8. [ ] B rejoins with the mod. [Switch still on locally, reported again: list 1; translated.]
9. [ ] While B speaks, B runs `/voicetranslate consent withdraw`. [L closes the session immediately; S's switch
       turns off and is saved; chat "Withdrawn".]
10. [ ] B rejoins with the mod. [Switch off; not translated.]
11. [ ] B switches My voice on in Config, then off again while speaking. [Translation starts, then stops at once.]
12. [ ] Server change: B (switch on) joins a second whitelisted online-mode server **without** this mod.
        [L, also there, translates nobody (`no consent list`).] Then back on the first server: [reported again].
13. [ ] Version mismatch: an older/newer candidate on S (different protocol or notice). [Server logs
        `Ignored My voice … protocol`; not translated.]
14. [ ] Listener L's own voice: with L's My voice off, S (translation on) never translates L.

## Afterwards

- [ ] Record jar hashes, server and client logs, and what was heard (pass/fail per case).
- [ ] Remove the virtual mic, return the keys, and delete recordings of the session.

## Verified locally without authenticated accounts (2026-12-03)

These are **not** online-mode evidence. Offline-mode dedicated servers with `trustOfflineIdentities` (a test hook
that now exists only in devtools builds, not in release jars) and two local clients on both targets,
plus single-player runs with the test speaker; synthetic audio only. Two-client cases 2 and 4–10 behaved as
expected on NeoForge 1.21.1 and Forge 1.20.1 (case 1 on NeoForge; on Forge the unmodded run came after an
opt-in, as case 7). Default off, the GUI switch, withdrawal and case 13 (protocol mismatch) were also checked in
single player on both. Not covered: Mojang authentication, real microphones and people, two machines over a real
network, case 3 without onboarding, case 11 while speaking, case 12 with a second server, case 14.

Release-jar checks (2026-12-03, final candidate, both targets, synthetic audio): an offline-mode server with the
old `trustOfflineIdentities` property set on the server and both clients logs "Offline-mode server … nobody",
listeners translate nobody and make no connection to Google, and the speaker is told why. Skipping setup on a
fresh config leaves translation and My voice off. The speaker-only path (Welcome, My voice, "Done for now") works
without the privacy checkbox or a key. Switching off in Settings or setup stops at once; with a devtools build
and the test speaker (single player) the live session closed immediately and no new one was opened.

Offline launcher run (2026-12-03, `scripts/offline-test.sh`, release jars from d204258, synthetic audio): on an
offline loopback server with the old trust property on server and clients, proximity voice reached the listener
unchanged (transcribed as the original German), the listener opened no Gemini session and made no Google
connection, with the speaker's My voice on and also with the speaker rejoining without the mod (command opt-in
refused). Both targets. The devtools build on the same launcher (test flag) translated, cut off on
`/voicetranslate consent withdraw`, and stayed off after reconnecting.

