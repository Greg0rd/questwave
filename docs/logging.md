# Diagnostic log

`QuestLog` writes a detailed log of what happens inside the player. It is **off by
default in the release build**. The test (debug) build writes it from the very first
start (`debug_log_default` in `app/src/debug/res/values/bools.xml`), so a crash during the
first run is caught too; it can be switched off there. Turn it on or off in
**Settings → Debug → Write a log** and restart the app (the log starts together with the
app). Nothing is sent anywhere: the files stay on the device until you copy them
yourself.

## Where the files are

* Android 10 and newer: the **Downloads** folder, subfolder **Questwave-logs**
  (`Download/Questwave-logs/`). The log is written through MediaStore, so no permission
  is needed and any file manager (or the system "Files" app) shows it.
* Android 8 and 9: the same folder, if the storage permission is granted.
* If Downloads cannot be used: `Android/data/com.questwave.player/files/logs/` (many
  file managers cannot open `Android/data` on new Android versions). The first line of
  the file then says that the fallback was used.

Files: one file per launch, `questwave-log-<date>-<time>-<part>.txt`; a new part starts at
5 MB. The newest 12 files are kept, older ones are deleted by the app. On the fallback
path the file is `questwave-log.txt` with `.1` ... `.3` as older parts.

## What is recorded

| Source | Tag in the file | What it catches |
|---|---|---|
| logcat of the process (filtered) | original tags | `Log.*` calls of the app and the libraries, the native `QuestwaveQSP` messages, the WebView console, QSP errors. System plumbing that never helps (vendor `Oplus*`, autofill, buffer queues, render pipeline, "Access denied finding property", see `LogcatNoise`) is cut; warnings and errors of unknown tags always stay. About 60 % of the raw lines are dropped |
| uncaught exceptions | `Crash` | the stack of the failing thread and of the main thread, flushed before the process dies |
| main thread watchdog | `Watchdog` | main thread silent for 700 ms (warning) and 4 s (error) with the stack of the main thread and of the QSP thread `libQsp` |
| StrictMode (log only) | `StrictMode` | disk and network use on the main thread, leaked activities and closeables, cleartext traffic |
| lifecycle | `Life`, `Config`, `Memory` | create/start/resume/destroy of every activity (with `restored` and `changingConfigurations`), rotation, `onTrimMemory` |
| every 15 s while the app is shown | `Heartbeat` | Java heap, native heap, PSS, number of threads, number of open files (growth means a leak) |
| earlier exits | `PreviousExit` | why the previous process ended (killed for memory, ANR, native crash with a trace) |
| long scripts of the engine | `Engine` | a script (action, command, `WAIT`, loop) that runs longer than 5 s: how long it has run, how much of it was `WAIT`, the command, and the stack of the thread `libQsp` (twice); the same line every 5 s up to a minute; `WAIT` of 1 s or more; closing the game while the engine is still busy; a line when the script finally ends. This is the place to look for a game that "hangs" (the engine thread handles one thing at a time) |
| choice of the engine and autosave | `Engine`, `Autosave`, `Load` | the engine of a game set on its page, the engine thread, the engine used for the game (`QSP engine for this game: 5.7.0`), the size and header version of the game file, the retry on QSP 5.7.0 after an error, writing the autosave, restoring from it after the process was ended |
| installing a game | `Install` | start (source folder, title, prepared folder, whether it existed), size, where the copy landed compared to the prepared folder (an extra empty folder or a name like `Game (1)` is reported), validation, total time, failure reason |
| player events | `Game`, `Stock`, `WebView`, `Load`, `Save`, `Audio`, `Leak` | game start with the resolved folder and file, chosen or restored root folder, WebView renderer lost, every load and save (slot, bytes, time, how it was written, engine errors) |
| game pages in the WebView (debug only) | `WebRes`, `WebJS`, `Media` | `WebRes`: every file request of the page (a short line for an ordinary answer: path, MIME type, size, time; a full line with the open method, headers and `Range` when something is unusual), one line per page (`page shown`, load and first-frame time), load errors, the picture dialog, and `NETWORK:` when the WebView is asked to load anything that is not a game file (for example `http(s)`). `WebJS`: what happens inside the page, reported by a script: `<video>`, `<audio>` and `<img>` events (loadedmetadata, error with the `MediaError` code, play, stalled...), JS errors, `console.error/warn`, and a summary of all media elements right after the load, after 2.5 s and after 8 s. `Media`: the WebView version and the video decoders of the phone (VP8, VP9, AV1, H.264, H.265, hardware or software, maximum size). Lines start with `[main]` (the main description tab) or `[vars]` (the additional description tab) |
| taps on links of the game text | `Exec` | every tap on an `exec:` link: the link as the WebView gave it, the command that was decoded from it (compare it with the command written in the game), how long the engine took, and the engine error (location, line, number, description) when the command failed. A link that could not be decoded is logged as `INVALID, ignored` |
| breadcrumbs | `Crash` | the last 200 events are printed before the stack of a crash |

## Limits

* An exception that the code swallows without calling `Log.*` is not visible. The code
  that is known to do this is covered by StrictMode or the watchdog where possible.
* A native crash kills the process at once; its trace appears in the next launch as
  `PreviousExit` (Android 12 and newer).
* The log contains game titles, folder names and the text the game prints. Look at it
  before you send it to somebody.
* With the log switched on the app is slightly heavier (a logcat reader, a main thread
  ticker every 100 ms, StrictMode). With the switch off nothing of this runs.
