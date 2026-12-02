# Third-party notices

Live Voice Chat Translate is All Rights Reserved (see `LICENSE`), except for the third-party
material listed here, which stays under its own license.

## stonecutter-mod-template (MIT)

Source: https://github.com/rotgruengelb/stonecutter-mod-template

This project was set up from stonecutter-mod-template. The following material is derived from it
and is used under the MIT License below. That applies to the template's original contribution, and our
modifications of these files do not change its license.

Shipped in the mod JAR:

- `assets/icon.png` (the template icon, unmodified)
- `pack.mcmeta`
- The loader entrypoint glue in `me.sshcrack.live_voice_translate.platform.*` (Fabric, Forge, NeoForge
  entrypoints and client event subscribers) and the skeleton of
  `me.sshcrack.live_voice_translate.LiveVoiceTranslate`

Build tooling in the source repository (not shipped in the JAR):

- `build-logic/`, `build.*.gradle.kts`, `settings.gradle.kts`, `stonecutter.gradle.kts`,
  `stonecutter.properties.toml`, `gradle/libs.versions.toml`, `gradle.properties`
- `.github/workflows/`, `cliff.toml`, `renovate.json.example`, `.pre-commit-config.yaml`,
  `scripts/prevent-protected-files-change.sh`

```
The MIT License (MIT)

Copyright (c) 2025 murder_spagurder
Copyright (c) 2025 rotgruengelb, and stonecutter-mod-template contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
```

## Gradle wrapper (Apache License 2.0)

`gradlew`, `gradlew.bat` and `gradle/wrapper/gradle-wrapper.jar` are part of Gradle, licensed under
the Apache License 2.0 (https://www.apache.org/licenses/LICENSE-2.0). They are not shipped in the mod JAR.

## Runtime dependencies (not bundled)

The mod JAR bundles no third-party libraries. Players install these separately, each under its own license:
Simple Voice Chat (and its API), and Gemini Live Library (`gemini_live_lib`).
