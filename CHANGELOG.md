# Changelog

## 1.1.5

* **Saves.** A save that a game writes into a subfolder stays there, so it can be loaded
  again. A broken save file is refused instead of crashing the app. If the restored autosave
  is an old one, the app says so.
* **Dialogs no longer get lost.** A message, input or menu that a game asks for while the app
  is in the background is shown again, and closing a game menu with Back no longer leaves the
  game hanging.
* **Game pages look as their authors made them.** The game's own style of images and videos
  is kept, and scripts and styles written on several lines work.
* **Pictures and videos load faster** without "all files access": a file is opened directly
  instead of being searched for from the root of the storage (on the test phone a typical
  picture took about 65 ms before and 37 ms now). The list of games is read with fewer
  requests to the system.
* With the debug log on, Android no longer closes the app for using the processor in the
  background.
* No more crash at start on a phone without the "all files access" settings screen.
* Deleting a game now warns that its saves are deleted too. Three error messages are
  translated into Russian.

## 1.1.4

* **No network access at all.** The `INTERNET` permission is removed and the game pages are
  not allowed to load anything from the network (a game with a picture from `https://`
  shows no picture). Links in a game still open in your browser.
* A long text with many angle brackets can no longer crash the app while it looks for
  HTML tags in item names.
* The log no longer shows the harmless "Invalid resource ID 0x00000000" line of OnePlus phones
  (it comes from the phone's own system code, not from the player).
* The QSP 5.9.5 library no longer exports the internals of the engine and Oniguruma
  (like the 5.7.0 library), and CI checks it. The JNI layer of both engines checks the size
  of the data it is given from Java, clears a failed JNI call (out of memory) instead of
  going on, and reports a failed engine start in the log.
* The log says what keeps a closed screen alive ("Leak ... is kept by: ..."), and a closed
  game screen is no longer held by its model.
* Release build: resources nothing refers to are removed (`shrinkResources`) and stack traces
  keep line numbers. The documentation (build requirements, engine sources) is up to date.
* Release build: the workflows use actions pinned to a commit, and the signing secrets
  are only available to the build job, which cannot write to the repository.
* Closing a game while its script fails or asks something can no longer crash the app:
  the engine's reports to a closed game screen are skipped.
* A game resource that is not found at the first try is looked up by the checked path only.
* A file that a game includes (INCLUDE, OPENQST) is read through the game folder you chose
  when the system refuses to open it by its path. Without "all files access" a game such as
  Maestat no longer fails to start. If the file still cannot be read, the error says that the
  player needs "All files access" and has a button that opens that setting. The settings
  screen is opened at the start of the app while the access is not given, as before.
* The same goes for the pictures, gifs and videos that a game shows in a dialog or in the
  lists of actions and objects, and for a save a game opens by name: without "all files
  access" they are read through the game folder instead of failing as damaged.
* A save the game makes itself by name no longer fails without "all files access": the
  player kept replacing the chosen game folder with a plain path after every load. If such
  a save still cannot be created, the player is told.
* Without "all files access" an existing save is replaced through a temporary file and a
  backup, like before with the access, instead of being overwritten in place.
* The release workflow stops when the tag does not match the version in the sources.
* QSP 5.7.0: a saved state bigger than a Java array can hold is refused instead of
  overflowing the size.
* The text of a GitHub Release made by the workflow is the CHANGELOG section of its version.

## 1.1.3

* **Loading big saved games is much faster.** The QSP engines (5.9.5 and 5.7.0)
  grew their arrays and text buffers in small fixed steps and copied everything again at
  every step. A save of 7.7 MB took 64 seconds to load on a Pixel 6a; it takes 0.3 seconds
  now. Small saves are not affected.
* The debug log has a summary line at the end of a session (saves, loads, long scripts,
  errors, peak memory), shows the CPU use of the engine during long scripts and loads, cuts
  more of the system's video-decoder noise, and tells the engine version in game errors.
  The log is still off by default.
* Unused code and resources are removed; the loading of pictures and the list of
  inventory objects look up the game folder once, not for every file.
* Known limit: a game folder with file names in a wrong encoding (for example names
  unpacked from an old archive without UTF-8) may not be deletable on some phones; the
  system refuses it, not the app.

## 1.1.2

* Fixes a regression of 1.1.1: games whose `gameStockInfo` file starts with an element
  other than `<game>` lost their title, author and engine choice. The name of the root
  element is not checked again, as before 1.1.1.

## 1.1.1

* **Delete a save from the game.** The game menu has "Delete save…" next to Load and
  Save. It lists only the saves that exist (and the autosave), asks once, and tells the
  result. It is absent when there is nothing to delete.
* The Simple XML library (no longer maintained) is replaced by the platform XML parser
  for the `gameStockInfo` file; files written by earlier versions are read as before.
  The app is one dependency lighter.
* The README files, the About text and the compatibility notes describe both engines,
  the autosave and the engine choice on the game page.

## 1.1.0

### Safety and libraries

* If a game does not open on QSP 5.9.5, the error dialog has a button "Try on QSP 5.7.0":
  the game is started again on the old engine and the choice is remembered for this game.
  The header version of the game file is written to the log.
* Info files of games (`gameStockInfo`) with a DOCTYPE or ENTITY declaration are refused
  before they reach the XML library (it is not maintained and is known for XXE).
* jsoup 1.16.1 → 1.24.1, Storage 1.5.5 → 1.5.6.
* The library of the old engine is loaded on the engine thread, not on the main thread.
* New workflow `Questwave CodeQL` (code scanning of the Java and Kotlin code).

### Engines and saves

* Second engine, **QSP 5.7.0**, for older games that do not run correctly on QSP 5.9.5.
  The engine is chosen per game on the game page, below the Edit and Play buttons; the default stays QSP 5.9.5. The old engine
  is a separate library (`libndkqsplegacy.so`, LGPL-2.1-or-later), see
  `app/src/main/jni/qsp-5.7.0/README.md`.
* Saves keep the standard QSP format and slots. A QSP save carries the version of the
  engine that wrote it; a save of the other engine is recognised before loading and
  Questwave says which engine it belongs to instead of reporting a damaged file.
* **Autosave**: when the game screen leaves the foreground, the game is written to
  `saves/autosave.sav`. It appears in the Load menu as "Autosave" (it is never a target for
  Save). If Android ends the app in the background, the game starts again from the
  autosave when you return to it.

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
