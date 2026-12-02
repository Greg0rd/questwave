# Diagnostic log (debug builds only)

`QuestLog` writes a detailed log of what happens inside the player. It exists only in
debug builds (`BuildConfig.DEBUG`); the release build does not start it. Nothing is
sent anywhere: the files stay on the device until you copy them yourself.

## Where the files are

* With "access to all files" granted: `Download/Questwave-logs/` (any file manager shows it).
* Otherwise: `Android/data/com.questwave.player/files/logs/` (some file managers cannot
  open `Android/data` on new Android versions), and as a last resort the private
  `files/logs/` folder of the app.

Files: `questwave-log.txt` (current) and `questwave-log.1.txt` ... `.3.txt` (older). A file is
rotated at 5 MB, so the log never takes more than about 20 MB. The log is appended
across launches; each launch starts with a `=== Session start ===` line.

## What is recorded

| Source | Tag in the file | What it catches |
|---|---|---|
| logcat of the whole process | original tags | every `Log.*` call of the app and the libraries, the native `QuestwaveQSP` messages, the WebView console, QSP errors |
| uncaught exceptions | `Crash` | the stack of the failing thread and of the main thread, flushed before the process dies |
| main thread watchdog | `Watchdog` | main thread silent for 700 ms (warning) and 4 s (error) with the stack of the main thread and of the QSP thread `libQsp` |
| StrictMode (log only) | `StrictMode` | disk and network use on the main thread, leaked activities and closeables, cleartext traffic |
| lifecycle | `Life`, `Config`, `Memory` | create/start/resume/destroy of every activity (with `restored` and `changingConfigurations`), rotation, `onTrimMemory` |
| every 15 s while the app is shown | `Heartbeat` | Java heap, native heap, PSS, number of threads, number of open files (growth means a leak) |
| earlier exits | `PreviousExit` | why the previous process ended (killed for memory, ANR, native crash with a trace) |
| player events | `Game`, `Stock`, `WebView` | game start with the resolved folder and file, chosen root folder, WebView renderer lost |

## Limits

* An exception that the code swallows without calling `Log.*` is not visible. The code
  that is known to do this is covered by StrictMode or the watchdog where possible.
* A native crash kills the process at once; its trace appears in the next launch as
  `PreviousExit` (Android 12 and newer).
* The log contains game titles, folder names and the text the game prints. Look at it
  before you send it to somebody.
* The debug build is slightly heavier (a logcat reader, a main thread ticker every
  100 ms, StrictMode). The release build is not affected.
