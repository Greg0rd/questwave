# Changelog

## 1.0.0

The first numbered release of Questwave: QSP 5.9.5 engine and a redesigned interface in
Material 3 Expressive. Games, saves and the way the game screen draws pages are unchanged.

### Interface

* Material 3 Expressive theme: light, dark and "follow the system" modes. Blue brand palette;
  optional dynamic colours on Android 12 and newer (Settings → Appearance).
* Edge-to-edge screens with a new top bar: round 40 dp buttons, a 24 sp title, 16 dp side
  margins, title and buttons centred on the same line. Lists scroll under the transparent
  navigation bar.
* Library: games are rounded cards; the "+" button opens a menu ("Add game", "Choose games
  folder") over a scrim and turns into "✕"; search appears once the library has games; an
  empty library shows a single "No games yet" card.
* Settings are grouped: Main (Appearance, Game), Display (Text, Images), System (Debug,
  About). Rows are rounded cards with tonal icon tiles, values are shown as pills, switches
  are Material 3 switches, dependent options dim when they do not apply.
* About: a card with the icon and version, licences and credits, a row that copies the
  version and engine information (for bug reports); the engine build date follows the
  language of the phone.
* New adaptive launcher icon with a monochrome layer for themed icons (Android 13+).
* Permission refusals are reported in the language of the app.

### Behaviour

* The game screen, game colours and fonts, and all dialogs are unchanged.
* The log is off by default in the release build; it is on from the first start in the
  debug (test) build. It is switched in Settings → Debug. See `docs/logging.md`.

### Under the hood

* Material Components 1.14.0, AGP 8.11.1, Gradle 8.13, Kotlin 2.1.20, compileSdk 35.
* CI (`Questwave CI`): lint errors fail the build, unit tests, debug APK artifact and an
  unsigned release build check.
