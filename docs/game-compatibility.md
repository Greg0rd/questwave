# Known game-compatibility notes (QSP 5.9.5 and 5.7.0)

This document describes what is expected to work, what is known to fail, and
what still has to be checked on a real device. Questwave keeps Questopia's
rendering, media and file-picking code; only the engine and its JNI adapter
changed.

## Two engines

Questwave has two QSP engines. QSP 5.9.5 is the default; QSP 5.7.0 is for older games
that do not run correctly on it. The engine is chosen per game, on the game page below the
Edit and Play buttons, and is stored in the game's `gameStockInfo` file
(`questwave_engine`; a missing value means 5.9.5). The notes below were written for 5.9.5;
a game on 5.7.0 behaves as in Questopia 3.19.4.

* A game written for 5.9.5 fails on 5.7.0, usually at once (for example error 119,
  "Unknown action!", in the start location), and the other way round. Switch the engine
  back; nothing is damaged.
* The two engines do not read each other's saves. The save header carries the version of
  the engine that wrote it; Questwave reads it and says which engine the save belongs to.
  Change the engine before a new playthrough, not in the middle of one.
* The version written into a game file (the "header version" in the log) is the version of
  the tool that built the game (`4.0.0 beta 1`, `QGen 4.3.0-b1`, a converter's name), not
  the engine the game needs, so Questwave cannot choose the engine by itself.
* If a game does not open on 5.9.5, the error dialog offers "Try on QSP 5.7.0".
* Autosave: `saves/autosave.sav` is written when the game screen leaves the foreground
  (not when the game is closed, and not on rotation) and is offered in the Load menu. If
  Android ended the app in the background, the game starts again from it.

## What should work unchanged

* `.qsp` / `.gam` game files produced for QSP 5.7.x. `QSP_GAMEMIN_VER` (5.9.4)
  is checked only when loading **saves**, not game worlds.
* INCLUDE/OPENQST of files stored next to the main `.qsp`: the adapter resolves
  each request relative to the main game file and reads it through
  `LibQpCallbacks.GetFileContents` (SAF-aware).
* Music, sound, images and GIF playback use Questopia's media layer. QSP 5.9.5
  reports paths relative to the game, so the JNI adapter resolves them to full
  paths (sounds, pictures, menu/action/object images, named saves) as the old
  engine did. Needs confirmation on a device.
* Timers, input, menus, windows, `#` counters and user input.
* Saves made by QSP 5.9.4+/5.9.5 (the new format), including saves copied into
  the game folder.
* Installing next to Questopia: different `applicationId`, provider authority
  and preferences file.

## Known incompatibilities

1. **Old save files are not migrated.** A `.sav` written by QSP 5.7.x /
   Questopia 3.19.4 has an older game-version marker and is rejected by
   5.9.5. Questwave catches the failure, writes the technical reason to
   logcat, and shows a localized "incompatible or corrupted save" dialog
   instead of crashing. Creating new saves works. On QSP 5.7.0 such old saves load.
2. **Foreign/corrupted saves** fail the same way: a clear dialog, no crash.
3. **Plugins are not supported.** The plugin system of Questopia (the AIDL
   interfaces, the plugin screen and the plugin discovery action) was removed
   from Questwave.
4. **Object groups.** QSP 5.9.5 adds object groups. Questwave shows the
   group-updated `Title` and `Image`, same as the old `ObjectData.name`/
   `image`. A game that deliberately relies on 5.9.5 group semantics in the
   object list may look different from a 5.9.5 desktop player.
5. **`SETINPUTSTRTEXT` host callback** is not registered (Questopia 3.19.4 did
   not have it either). Java calls `QSPSetInputStrText` before executing user
   input, so the normal flow is unaffected; a game that expected the engine to
   push text into an already open input box will not see it.
6. **No filesystem in the engine.** QSP 5.9.5 removed its file layer. Includes
   are resolved relative to the main `.qsp` only. A game that hard-codes an
   absolute device path for an include will not find it unless that path is
   readable through the normal Java file API.
7. **16 KB page alignment (debug APK).** All four ELF libraries have
   `p_align = 0x4000`. In the packaged APK, the arm64 entry is 16 KB aligned;
   the 32-bit and x86 ZIP entries are 4 KB aligned because AGP 8.1.2 writes
   them that way. This does not affect the ELF load segments, but on a strict
   16 KB-only device the APK should be re-aligned with
   `zipalign -P 16` **and re-signed** (see below).
8. **Game HTML and JavaScript are limited to the game folder.** WebView `file:`
   requests that leave it, and `content:` URLs, are refused.
9. **Game code is limited to the game folder too.** `PLAY`, `VIEW`, `INCLIB`,
   `OPENQST`, `OPENGAME` and action/object images may only reach files under the
   folder the game was started from. A game that keeps shared files next to its
   folder (`..\common\...`) is refused, with a message naming the path. A path
   with a leading separator (`/img/a.png`) means a file of the game, as in 5.7.
10. **No game has been executed on a device in this workspace.** There are no
   `.qsp`/`.sav` files under `D:\QSP`, so the manual compatibility matrix is
   still open. Use the checklist below on your own device.

11. **`VIEW` media support is platform-dependent.** Still images continue through
    Picasso. GIF files use Android's legacy `Movie` decoder and are decoded off the UI
    thread. `webm`, `mp4` and `3gp` files use Android `VideoView`. A readable error
    is shown when GIF decoding or video playback fails. Actual codec support still
    depends on the Android device; this does not guarantee every encoding or container.
12. **`SAVEGAME` with a nested path is not verified.** `OpenGame` uses the full path
    of the file, `SaveGame` creates the file by its name in the game folder
    (`saves/x.sav` would become `x.sav`). Games that save through slots or with a plain
    file name are not affected; no case with a nested path has been found, so the code
    was left unchanged.
13. **A script that never ends blocks the engine thread.** QSP runs on one thread; a
    long `WAIT` or an endless loop delays every later command, including closing the game.
    A known limit of the current design; it needs a separate study before any change.
14. **File access.** The player needs "access to all files" because the engine and the
    game resources use plain paths. A move to the Storage Access Framework is not planned.

15. **Game images are opened by the full path, on purpose.** `shouldInterceptRequest` in
    `GameViewModel` finds a requested file with one lookup of its full path. Questopia 3.20
    and later walk the path one folder at a time with `findFile()`; that lists the folder
    through the content resolver at every level, and pages with many images show their
    pictures noticeably late (a regression seen in players built on those versions). When
    code is taken over from newer Questopia versions, keep this lookup as it is here. The
    log of a full-log session (`WebRes` lines) shows the time of every image; here it is a
    few milliseconds.

## Manual test checklist

Install the debug APK (it can coexist with Questopia) and test at least:

- [ ] Several old QSP 5.7 games: first location, ~50 actions, save, close,
      reopen the save.
- [ ] A heavy game (many objects/actions, HTML tags, large images).
- [ ] Open animated GIFs and `webm` / `mp4` / `3gp` files in the `VIEW` dialog;
      verify loading feedback, playback, error feedback and rotation during video.
- [ ] Compare GIF animation and video playback smoothness versus Questopia 3.19.4.
- [ ] Music/sound start, stop (including `CLOSEFILE` with no argument).
- [ ] Audio/video does not stutter while the main text is refreshing.
- [ ] Menu with images and many items; cancel the menu.
- [ ] Input box with a default value, cancel.
- [ ] Message dialog, timer, `WAIT`, counter.
- [ ] Save from the game menu, load from the game menu and from
      "Load save" (file picker).
- [ ] Old `.sav` from Questopia: expect the clear dialog, no crash.
- [ ] Old `.sav` that actually uses the 5.9.5 format: loads.
- [ ] A game switched to QSP 5.7.0: starts, a save of that engine loads, a 5.9.5 save gives
      the clear message naming the engine.
- [ ] A game that does not open on 5.9.5: "Try on QSP 5.7.0" restarts it and the choice
      stays on the game page.
- [ ] Autosave: leave the game with the Home button, check "Autosave" in the Load menu;
      then set the developer option "Background process limit" to "No background
      processes", leave the game, return, and check that the game is restored (log:
      `Autosave: Restoring the game from the autosave`). Swiping the app away from the
      recent apps list removes the task and does not restore anything.
- [ ] Delete a save from the game menu ("Delete save…"): a slot and the autosave; the
      menu item is absent when there are no saves; Cancel and Back delete nothing.
- [ ] A page with many images (a location with a character and icons): the pictures appear
      together with the text; in a full log the `WebRes` lines show single-digit milliseconds.
- [ ] Rotate/resume during a long action.
- [ ] Start a game, close it and start another at once (repeat several times).
- [ ] Close the game while a message or menu is open, then start another.
- [ ] Sound plays right after the first launch; `ISPLAY` after a track ends.
- [ ] Relative, Cyrillic and nested image/video paths, SVG, in text and vars.
- [ ] "Save to...": rotate while the system picker is open.
- [ ] "Don't keep activities" / process killed in background: return to the game.
- [ ] Overwrite a long save with a shorter one and load it.
- [ ] Compare turn time (action → UI refresh) on the same game/device against
      Questopia 3.19.4. Record the difference in the stage report.

If a game fails, capture `adb logcat -s LibQpProxyImpl` around the failure and
the game name; the technical QSP error is logged there.
