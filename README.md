<div align="center">

<img src="docs/img/icon.png" width="128" alt="Questwave icon">

# Questwave

**A modern player for interactive text quests in the QSP format, for Android.**

Version 1.1.5 · QSP 5.9.5 and 5.7.0 engines · Material 3 Expressive · Android 16+

English · [Русский](README.ru.md)

</div>

Questwave plays text quests made for [QSP](https://qsp.org/) (Quest Soft Player), the
engine behind a large library of interactive fiction. It is built on
[Questopia](https://github.com/Pixel-Narrative-Punks/Questopia) 3.19.4 and runs the games
on the **QSP 5.9.5** engine, or on **QSP 5.7.0** for older games, with a completely
redesigned interface.

> **Requirements:** developed and tested on Android 16 and 17. The app is built to install from
> Android 8.0 (API 26), but older versions are not tested.

## Highlights

* **Fresh look.** Material 3 Expressive: light, dark and system themes, optional dynamic
  colours on Android 12+, rounded cards, a menu that opens from one big "+" button, a
  themed adaptive launcher icon.
* **Tidy settings.** Grouped into Appearance, Game, Text, Images, Debug and About, with the
  current values shown right in the rows and dependent options dimmed when they do not
  apply.
* **Your library.** Add a single game or point the app at a folder of games; search
  appears as soon as there is something to search.
* **Games look as their authors intended.** Game pages, colours, fonts, images, sound and
  video are drawn exactly as the game defines them, in every time of day the game uses.
* **Two QSP engines.** QSP 5.9.5 is the default; a game that does not run correctly on it
  can be switched to QSP 5.7.0 on its page, and a game that does not open gets a "Try on
  QSP 5.7.0" button in the error dialog. The choice is remembered per game.
* **Sensible saves.** Standard QSP slots, plus an autosave that is written when the game
  leaves the foreground and brings the game back if Android ended the app. Saves made by
  the other engine, incompatible or damaged saves show a clear message instead of a
  technical dialog or a crash.
* **Easy bug reports.** The log is off in the release build and one switch away in
  Settings → Debug; the version and engine details can be copied in one tap from
  Settings → About.
* **Private by design.** No ads, no news, no update checks, no accounts. The app only
  reads the games you give it and has no network access at all: it does not even hold the
  Android `INTERNET` permission, and game pages cannot load anything from the internet.

## Under the hood

* Package / application ID: `com.questwave.player`; installs next to Questopia,
  QuestPlayer and Quest Soft Player with its own preferences and save pickers.
* Engines: QSP 5.9.5 (default) and QSP 5.7.0 for older games, plus Oniguruma, vendored at
  pinned revisions and built with CMake for armeabi-v7a, arm64-v8a, x86 and x86_64
  (16 KB ELF page alignment). The engine is chosen per game on the game page, below the buttons.
* Saves stay in the standard QSP format (`saves/1.sav` … `6.sav`). A save carries the
  version of the engine that wrote it, so a save of the other engine is recognised and
  refused with a clear message.
* Autosave: when the game screen leaves the foreground Questwave writes `saves/autosave.sav`
  (shown in the Load menu). If Android ends the app in the background, the game comes back
  from it when you return.
* A thin C adapter keeps the Questopia JNI surface and the rendering, media and
  file-picking architecture intact.
* The plugin system of Questopia is not supported.

## Documentation

| Document | Content |
| --- | --- |
| [`CHANGELOG.md`](CHANGELOG.md) | what is new in 1.1.2 |
| [`docs/redesign.md`](docs/redesign.md) | how the Material 3 Expressive interface is built |
| [`docs/logging.md`](docs/logging.md) | the log: where it goes, what it contains, how to switch it |
| [`docs/release.md`](docs/release.md) | signed release build and publishing |
| [`docs/build.md`](docs/build.md) | requirements, Gradle, Android Studio, GitHub Actions, verification |
| [`docs/qsp-5.9.5-api-mapping.md`](docs/qsp-5.9.5-api-mapping.md) | old JNI surface → QSP 5.9.5 API/callbacks mapping |
| [`docs/renamed-places.md`](docs/renamed-places.md) | every package ID/action/authority rename |
| [`docs/game-compatibility.md`](docs/game-compatibility.md) | expected behaviour, known incompatible saves, manual checklist |
| [`app/src/main/jni/qsp-5.9.5/README.md`](app/src/main/jni/qsp-5.9.5/README.md) | pinned engine/Oniguruma revisions and licenses |
| [`app/src/main/jni/qsp-5.7.0/README.md`](app/src/main/jni/qsp-5.7.0/README.md) | the old engine: pinned revision and license (LGPL-2.1-or-later) |

## Build

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-17'
$env:ANDROID_HOME = 'C:\Users\<you>\AppData\Local\Android\Sdk'
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

Output: `app/build/outputs/apk/debug/app-debug.apk`.

CI (`.github/workflows/questwave-debug.yml`) runs lint, unit tests and the release check on
pushes and pull requests, and uploads the debug APK. See [`docs/build.md`](docs/build.md).

## Credits

Questwave would not exist without the work of others:

* **QuestPlayer / QuestPlayer Android** — seedhartha and contributors
  (original Android port).
* **Questopia 3.19.4** — l3ger0j (WhoYouAndM3), Pixel Narrative Punks and contributors
  (the base of this build).
* **QSP 5.9.5** — QSP Foundation / Val Argunov, licensed under MPL-2.0.
* **QSP 5.7.0 (qsp-legacy)** — QSP Foundation / Val Argunov, licensed under LGPL-2.1-or-later.
* **Oniguruma** — K. Kosako and contributors, BSD-2-Clause.
* **Quest Soft Player** — the original QSP player.

## License

Questwave is released under the [Apache License 2.0](LICENSE), copyright 2026 Greg0rd.
It is built on other open-source work and keeps the rights and licenses of its authors:
QSP (MPL-2.0), Oniguruma (BSD-2-Clause) and Questopia (Apache-2.0). The repository of
QuestPlayer, from which Questopia was forked, has no license file; the rights to the code
that originates from it remain with its authors. Details are in [`NOTICE`](NOTICE) and
[`licenses/`](licenses/).
