# Live Voice Chat Translate

Hear other players' Simple Voice Chat voices translated into your language, using the Gemini Live API
(`gemini-4-live-translate` by default). Only you hear the translation, nothing changes for others.

**Only players who use this mod themselves and switched on "My voice" are ever translated.** The server must
run this mod too: each speaker's own mod client tells it, on their current connection, and the server tells
listeners who that is. Players without the mod, with "My voice" off, and everyone on servers without the mod or
in offline mode, are never sent to Google. See [Speaker consent](#speaker-consent).

Design notes for future server-side and per-player modes (not implemented):
[docs/translation-modes-design.md](docs/translation-modes-design.md).

## License

All Rights Reserved, see [LICENSE](LICENSE). Portions derived from
[stonecutter-mod-template](https://github.com/rotgruengelb/stonecutter-mod-template) stay under the MIT License;
see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Supported versions (0.2.0)

Only these combinations are tested and released:

| Minecraft | Loader | Simple Voice Chat | Gemini Live Library |
|---|---|---|---|
| 1.21.1 | NeoForge 21.1.x (tested 21.1.233) | 1.21.1-2.6.x (tested 2.6.18) | 2.6.0 |
| 1.20.1 | Forge 47.x (tested 47.4.20) | 1.20.1-2.6.x (tested 2.6.18) | 2.6.0 |

The other Stonecutter targets compile, but are not released: Gemini Live Library is only built for these two,
and the setup screens exist only for 1.20.1-1.21.1 (Fabric would also need Mod Menu for the settings entry).

## Using it

1. Install Simple Voice Chat, Gemini Live Library and this mod, start the game. The server needs the same three
   mods (see [For server owners](#for-server-owners)).
2. The setup opens on the title screen (Skip lets you finish it later from Mods > Live Voice Chat Translate >
   Config). It explains what happens, offers the optional "My voice" switch (no key or notice needed for
   that; "Done for now" stops there), asks you to confirm the privacy notice for translating others, helps you create and test a
   Gemini API key (optional: on servers that provide translation you don't need one), and picks the language
   (your game language by default).
3. Translation stays **off** until you switch it on at the end of setup or in the settings. Nothing is sent to
   Google before that, except the optional "Test key" check, which sends no audio.
4. Join a server running this mod where Simple Voice Chat is connected (finish Simple Voice Chat's own setup
   with V first). When a player who switched on "My voice" talks, their voice gets quieter and you hear the translation ~2 s
   later from where they stand. Up to 3 speakers are translated at once (Advanced settings); others sound normal
   until a slot frees. Everyone else always sounds normal.

**Privacy:** while translation is on, the voice audio of players who are connected with this mod and have
switched on "My voice" themselves is sent to Google's Gemini API with your key, or with the server's on servers
that provide translation; Google's terms for that key apply (on the free tier Google may use it to improve its
products). Nobody else's audio is sent, buffered or stored.
Your own voice is only translated by others if you switch on "My voice" yourself (optional, off by default).

## Speaker consent

- "My voice" is a switch in the speaker's own mod: an optional page in the first-run setup and a button in
  Config. It is **off by default** and not needed to translate others. Turning it on shows what is sent, to whom
  and how to stop it. Checking the privacy box as a listener never turns it on.
- It counts only while the speaker is connected **with this mod**: their client reports the switch to the server
  over the mod's own channel on that connection, and the server lists them for listeners. Nothing is stored on
  the server; logging out, changing server, or rejoining without the mod ends it, and on every new connection
  only the client's own report counts again.
- Commands can't switch it on. `/voicetranslate consent` explains and shows the status,
  `/voicetranslate consent withdraw` revokes (and switches the speaker's own client off).
  `/voicetranslate consent accept` from any client, with or without the mod, is refused and logged.
- Withdrawing (in Config or by command) takes effect at once: the server sends the new list to everyone,
  listeners close that speaker's Gemini session and drop their unsent and untranslated audio. Audio already sent
  can't be recalled.
- The notice is versioned (currently v4) and the protocol too (2). A switch turned on for an older notice, or a
  client or server of a different version, counts as off until the speaker turns it on again with matching
  versions.
- Fail closed: no list from the server (server without the mod, or a different protocol or notice version),
  offline-mode servers (identities not verified), not connected, or a speaker not in the current list all mean
  that speaker is not translated. A speaker's audio is checked against the list before it is buffered or sent.
- Trust: the server is the authority on who is who (Mojang-authenticated in online mode). This protects players
  from honest listeners and servers; it can't stop a modified client or a malicious server, which can already
  record voice chat without this mod.

## For server owners

Install Simple Voice Chat, Gemini Live Library and this mod on the server (online mode). By default the server
makes no Gemini calls, needs no API key and stores nothing about consent: it only keeps, in memory, which
connected players' mod clients have "My voice" switched on. On offline-mode servers, and behind a proxy that runs
backends in offline mode, nobody is translated.

### Providing translation (optional)

Players normally use their own Gemini API key. A server can pay for translation instead, so players need no key:
put a key in `config/live_voice_translate-server.properties` (created on first start, owner-only permissions; or
set `LIVE_VOICE_TRANSLATE_SERVER_API_KEY`) and run `/voicetranslate serverkey reload` (or restart).

```properties
apiKey=
# most tokens one player can get per hour; each speech burst a player hears needs one
tokensPerPlayerPerHour=200
```

- Players never receive the key. For each translation session the player's mod asks the server for an
  [ephemeral token](https://ai.google.dev/gemini-api/docs/ephemeral-tokens): single use, has to be used within a
  minute, expires after 30 minutes, and is locked to translating into that player's language with a Live
  Translate model, so it can't be used for anything else.
- Only players whose identity the server verified get tokens (online mode; never offline LAN guests). Speaker
  consent applies exactly as before: a token doesn't let anyone translate a player who didn't switch on "My voice".
- Usage is billed to the server's key (paid tier about $0.04 per minute of translated speech, per listener).
- `/voicetranslate serverkey` (permission level 3) shows the status and how many tokens were handed out.
- Players who prefer their own key can switch off "Use the server's key when it provides one" in Advanced
  settings.

Status and errors (bad key, quota, network, unsupported language) show in the settings screen and in chat.
After a key, model or language error, translation pauses until you change the setting.

## Config

Settings are edited in game. They are stored in `config/live_voice_translate.properties` (owner-only file
permissions where supported). The `GEMINI_API_KEY` environment variable overrides the stored key.

```properties
# off until switched on in game
enabled=false
privacyAccepted=false
apiKey=
# or gemini-3.5-live-translate-preview
model=gemini-4-live-translate
# empty: follow the game language; otherwise a BCP-47 code such as de or pt-BR
targetLanguage=
# 1-3 speakers translated at once
maxWebSockets=3
# original voice volume while translating, 0-1
originalAudioVolume=0.25
# also repeat speech that is already in your language
repeatSameLanguage=true
# use the server's key on servers that provide translation
useServerKey=true
```

## Development

- Gemini Live Library is only built for 1.20.1-forge and 1.21.1-neoforge. Other targets compile against
  the 1.20.1-forge jar (it is plain Java) and declare `gemini_live_lib` as a required mod.
- To build against an unreleased library version, point `GEMINI_LIVE_LIBRARY_DIR` at a checkout
  (default `../gemini-live-library`); Gradle includes it as a composite build.
- Unit tests: `./gradlew :1.21.1-neoforge:test :1.20.1-forge:test`. Live smoke test (opt-in, real API calls):
  `LIVE_TRANSLATE_SMOKE_KEY_FILE=<file with geminiApiKey: "...">  LIVE_TRANSLATE_SMOKE_WAV=<48 kHz mono speech.wav>
  ./gradlew :1.21.1-neoforge:test --tests '*LiveTranslateSmokeTest*'`; optional `LIVE_TRANSLATE_SMOKE_MODEL=3.5`,
  `LIVE_TRANSLATE_SMOKE_OUT=<dir>`, `LIVE_TRANSLATE_SMOKE_RESUMPTION=true`.
- Test hooks exist only in devtools builds (`-Plive_voice_translate.devtools=true`; never released). Release
  builds contain none of them: no property, environment variable or config makes an offline-mode server's players
  count as verified.
- In-game test without a second player (devtools build): start the client with `-Dlive_voice_translate.testSpeaker=<48 kHz mono
  wav>` (or env `LIVE_VOICE_TRANSLATE_TEST_SPEAKER`); the integrated server plays it to you ~5 s after voice chat
  connects, like another player talking. It is never translated unless you add
  `-Dlive_voice_translate.testSpeaker.as=self` (sent under your own player id) and switch on "My voice" in your
  own Config. Use only synthetic speech or recordings of people who agreed.
- Devtools-only switches: `-Dlive_voice_translate.test.trustOfflineIdentities=true` on a dedicated server treats
  offline-mode identities as verified, for local multi-client tests (positive results there are not online-mode
  evidence); `-Dlive_voice_translate.test.consentProtocol=<n>` makes a client report a different protocol, to test
  the mismatch path.
  `scripts/test-translate.sh` sets this up for the dev client.
- Local offline server with two offline clients (no accounts, nothing reachable from outside: the game and voice
  ports bind to 127.0.0.1): `scripts/offline-test.sh neo setup --accept-eula` once (downloads with pinned
  checksums into `~/.local/share/lvt-offline-test`), build with `./gradlew buildReleaseTargets`, then
  `scripts/offline-test.sh neo start` (or `forge`; `--speaker-without-mod` for an unmodded speaker) and
  `scripts/offline-test.sh neo stop`. Needs Java 21. Expected with release jars: voice chat works, nobody is
  translated. `LVT_MOD_JAR=<devtools jar> LVT_SERVER_JVM_ARGS=-Dlive_voice_translate.test.trustOfflineIdentities=true`
  turns it into a positive test of a devtools build; that is never online-mode evidence.

---

# Stonecutter Mod Template

> The rest of this README is the original stonecutter-mod-template documentation, kept for reference.
> The template itself is MIT-licensed; this mod is not (see License above).

A multi-platform Minecraft mod template for **Fabric**, **NeoForge**, and **Forge**,
using [Stonecutter](https://stonecutter.kikugie.dev/) for
multiversion and multiloader code.
This is the Java-only version adapted from KikuGie's Elytra Trims
rewrite following major Stonecutter feature updates.

This template is as "batteries included" as possible.
If you don't like this, it's not the right template for
you ([Alternative Templates](https://stonecutter.kikugie.dev/wiki/tips/multiloader)).

## Features

* Single codebase for Fabric, NeoForge, and Forge
* Single codebase for multiple Minecraft versions
* CI/CD with GitHub Actions for automated builds and releases
* Separate build scripts for each platform

## Getting Started

### Prerequisites

* Knowledge of Fabric, NeoForge, and/or Forge
* Suitable IDE
* Java 25 or higher
* Git

### Initial Setup

#### 1. **Clone or use this template**

```bash
git clone https://github.com/rotgruengelb/stonecutter-mod-template.git
cd stonecutter-mod-template
```

#### 2. **Open in your IDE**

Import the project as a Gradle project
in your preferred IDE (e.g., IntelliJ IDEA, Eclipse).

#### 3. **Stonecutter IntelliJ plugin**

The IntelliJ plugin adds comment syntax highlighting and completion,
a button to switch the active version, alongside other utilities.

#### 4. **Configure your mod**

Edit `stonecutter.properties.toml` to set your mod's metadata:

| Property           | Description                                  | Example                                                           |
|--------------------|----------------------------------------------|-------------------------------------------------------------------|
| `mod.id`           | Your mod's identifier (lowercase, no spaces) | `modtemplate`                                                     |
| `mod.name`         | Display name of your mod                     | `Mod Template`                                                    |
| `mod.group`        | Java package group                           | `com.example`                                                     |
| `mod.version`      | Mod version number                           | `0.1.0`                                                           |
| `mod.channel_tag`  | Optional release channel tag                 | `-alpha.0`                                                        |
| `mod.authors`      | Name of the author(s), as a TOML array       | `["AuthorName"]`                                                  |
| `mod.contributors` | Contributor names, as a TOML array           | `["ContributorName", "AnotherContributorName"]`                   |
| `mod.license.name` | License type                                 | `MIT`                                                             |
| `mod.description`  | Short mod description                        | `Example Description`                                             |
| `mod.sources_url`  | Link to your source code repository          | `https://github.com/rotgruengelb/stonecutter-mod-template`        |
| `mod.homepage_url` | Mod homepage or info page                    | `https://github.com/rotgruengelb/stonecutter-mod-template`        |
| `mod.issues_url`   | Link to issue tracker                        | `https://github.com/rotgruengelb/stonecutter-mod-template/issues` |
| `mod.discord_url`  | Link to a Discord invite                     | `https://discord.gg/aunYJB4wz9`                                   |

Dependencies and properties that are specific to a version/loader
are defined in `stonecutter.properties.toml` under their respective `[loader."version"]` table,
e.g. `[fabric."1.21.7"]`.

#### 5. **Rename package structure**

Rename the `com.example.modtemplate` package in
`src/main/java/` to match your `mod.group` and `mod.id`.

#### 6. **Update resource files**

Rename these files to match your `mod.id`:

Replace `src/main/resources/assets/icon.png` and `.idea/icon.png` with your mod's icon.

## Development

### Stonecutter

[Stonecutter](https://stonecutter.kikugie.dev/) allows multiple Minecraft versions and loaders in a single codebase.
Configure Stonecutter in `stonecutter.gradle.kts` and `settings.gradle.kts`.

Example of platform-specific code using Stonecutter comments:

```java
//? fabric {
fabricOnlyCode();
//?} else {
/*neoforgeOnlyCode();*/
//?}
```

Version-specific code works similarly:

```java
//? 1.21.7 {
LOGGER.info("hello 1.21.7!");
//?} else {
/*LOGGER.info("hello from any other version!");
 *///?}
```

For more details, read the [Stonecutter documentation](https://stonecutter.kikugie.dev/wiki/).

### Running in Development

The Gradle plugins of the respective platform should provide run configurations.
If not, you can run the server and client with the respective Gradle tasks.
Be careful to run the correct task for the selected Stonecutter platform and Minecraft version.

### Platform Abstraction

The template uses a platform abstraction pattern to keep shared code loader-agnostic:

* **Shared code** goes in `com.example.modtemplate` (no platform dependencies)
* **Platform-specific code** goes in `com.example.modtemplate.platform.{fabric|neoforge|forge}`
* The `Platform` interface provides loader-specific functionality to shared code

### Adding Dependencies

To add dependencies for a specific platform, modify the `platform` block in the respective `build.gradle.kts` file.
The declared dependencies are automatically added to the metadata file for the loader and when publishing the mod to
mod hosting platforms.
**Important:** This does not replace the `dependencies` block!

```kotlin
platform {
  loader = "fabric-m" // or "neoforge" / "forge" / "fabric-o" for old minecraft versions that require loom-remap 
  dependencies {
    required("my-lib") {
      slug("my-lib") // Mod hosting platform slug (here the slug is the same on both Modrinth and CurseForge)
      versionRange = ">=${prop("deps.my-lib")}" // version range (for fabric.mod.json)
      forgeVersionRange =
        "[${prop("deps.my-lib")},)" // version range (for neoforge mods.toml), uses Maven version range syntax
    }
  }
}
```

### Data Generation

Run Fabric data generation to create recipes, tags, and other data:

```bash
./gradlew :1.21.7-fabric:runDatagen
```

Generated files appear in `versions/datagen/{mc_version}/src/main/generated/`.
The current setup uses Fabric data generation for all platforms to keep everything consistent.

### Environment Variables

Copy `.env.template` to `.env` and fill in the values for local publishing. The `.env` file is loaded automatically by
the `dotenv-gradle` plugin. When using the CI, set the corresponding repository secrets and variables instead
(see [Using the CI](#using-the-ci)).

Note: When using the CI `MOD_IS_RELEASE` is managed automatically, it is set by the CI based on the workflow trigger and
does not need to be set manually.

| Variable                      | Description                                                                | CI type  |
|-------------------------------|----------------------------------------------------------------------------|----------|
| `PUB_DRY_RUN`                 | Set to `true` to simulate publishing without actually uploading            | Variable |
| `PUB_MODS_ENABLE`             | Set to `true` to enable publishing to Modrinth and CurseForge              | Variable |
| `PUB_MAVEN_ENABLE`            | Set to `true` to enable Maven publishing                                   | Variable |
| `PUB_MAVEN_CENTRAL_ENABLE`    | Set to `true` to publish to Maven Central                                  | Variable |
| `PUB_MAVEN_CENTRAL_SNAPSHOTS` | Set to `true` to also publish snapshot versions to Maven Central           | Variable |
| `PUB_MODRINTH_STAGING`        | Set to `true` to publish to the Modrinth staging API instead of production | Variable |
| `PUB_MODRINTH_PROJECT_ID`     | Your Modrinth project ID                                                   | Variable |
| `PUB_CURSEFORGE_PROJECT_ID`   | Your CurseForge project ID                                                 | Variable |
| `PUB_GITHUB_RELEASES`         | Set to `true` to publish GitHub releases on tag push (CI only!)            | Variable |
| `PUB_MODRINTH_TOKEN`          | Your Modrinth personal access token                                        | Secret   |
| `PUB_CURSEFORGE_TOKEN`        | Your CurseForge API token                                                  | Secret   |
| `PUB_MAVEN_CENTRAL_USERNAME`  | Your Maven Central (Sonatype) username                                     | Secret   |
| `PUB_MAVEN_CENTRAL_PASSWORD`  | Your Maven Central (Sonatype) password                                     | Secret   |
| `PUB_SIGNING_KEY`             | ASCII-armored PGP private key for artifact signing                         | Secret   |
| `PUB_SIGNING_ID`              | PGP key ID                                                                 | Secret   |
| `PUB_SIGNING_PASSWORD`        | Passphrase for the PGP signing key                                         | Secret   |

### Using the CI

The template includes two GitHub Actions workflows.

**`build.yml`** runs on every push and pull request. It builds all versions and uploads the jars as artifacts. No
configuration needed beyond having a working build.

**`release.yml`** runs when a tag is pushed. It validates that the tag matches `mod.version` + `mod.channel_tag` in
`stonecutter.properties.toml`, builds all versions, generates a changelog via [`git-cliff`](https://git-cliff.org/), and
then publishes to
whichever platforms you have enabled.

To set up the CI for publishing:

1. Go to your repository on GitHub and open **Settings > Secrets and variables > Actions**.
2. Under **Secrets**, add any credentials you need (tokens, signing key, Maven credentials).
3. Under **Variables**, add the toggles and IDs for your platforms. At minimum, you likely want:
   <br/>`PUB_MODS_ENABLE = true`
   <br/>`PUB_GITHUB_RELEASES = true`
   <br/>`PUB_MODRINTH_PROJECT_ID = <your id>`
   <br/>`PUB_CURSEFORGE_PROJECT_ID = <your id>`

4. To trigger a release, make sure `mod.version` and `mod.channel_tag` in `stonecutter.properties.toml` reflect the
   version you want to release, then push a tag that matches the combined value:
   ```bash
   git tag 0.1.0-alpha.2
   git push origin 0.1.0-alpha.2
   ```
   If the tag does not match the version in the properties file the workflow will delete the tag and fail early without
   building.

## Dependency Updates with Renovate

The file `renovate.json.example` contains a minimal [Renovate](https://docs.renovatebot.com/) configuration.
If you want automated dependency update PRs, rename it to `renovate.json` and enable the Renovate GitHub App on your
repository. The default config (`config:recommended`) is enough to get started.

## Resources and Links

- [Stonecutter Documentation](https://stonecutter.kikugie.dev/wiki/)
- [NeoForge Documentation](https://docs.neoforged.net/docs/gettingstarted/)
- [Fabric Documentation](https://docs.fabricmc.net/develop/)
- [Pre-commit](https://pre-commit.com/)
- [Git Source Control](https://git-scm.com/doc)
- [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/)
- [Semantic Versioning](https://semver.org/)
  - [How to denote a pre-release version](https://semver.org/#spec-item-9)
- [Your Modrinth PAT](https://modrinth.com/settings/pats)
- [Your CurseForge API Tokens](https://legacy.curseforge.com/account/api-tokens)
- [GitHub Actions Documentation](https://docs.github.com/en/actions)
- [Gradle Documentation](https://docs.gradle.org/current/userguide/userguide.html)
- [Git Cliff (Automatic Changelogs)](https://git-cliff.org/)

### Help and Support

For help and support, consider the following places:

- ["Kiku's Realm" Discord Server](https://discord.kikugie.dev/) for Stonecutter-related questions.
- ["Cascading Colors" (My) Discord Server](https://discord.gg/aunYJB4wz9) for questions about this template and its
  setup.
- ["The NeoForge Project" Discord Server](https://github.com/neoforged) for NeoForge-related questions.
- ["The Fabric Project" Discord Server](https://discord.gg/v6v4pMv) for Fabric-related questions.

## License/Credits

This template is provided under the MIT License.
Check `LICENSE` for details.

* Based on [murderspagurder/mod-template-java](https://github.com/murderspagurder/mod-template-java)
  * Adapted from [KikuGie's Elytra Trims](https://github.com/kikugie/elytra-trims) setup
* Uses [Stonecutter](https://stonecutter.kikugie.dev/) by KikuGie
