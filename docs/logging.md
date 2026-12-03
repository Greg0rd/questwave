# Diagnostic log (debug builds only)

`QuestLog` writes a detailed log of what happens inside the player. It exists only in
debug builds (`BuildConfig.DEBUG`); the release build does not start it. Nothing is
sent anywhere: the files stay on the device until you copy them yourself.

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
| logcat of the process (filtered) | original tags | `Log.*` calls of the app and the libraries, the native `QuestwaveQSP` messages, the WebView console, QSP errors; known vendor ROM noise (for example `Oplus*`) is filtered out on Android 9 and newer |
| uncaught exceptions | `Crash` | the stack of the failing thread and of the main thread, flushed before the process dies |
| main thread watchdog | `Watchdog` | main thread silent for 700 ms (warning) and 4 s (error) with the stack of the main thread and of the QSP thread `libQsp` |
| StrictMode (log only) | `StrictMode` | disk and network use on the main thread, leaked activities and closeables, cleartext traffic |
| lifecycle | `Life`, `Config`, `Memory` | create/start/resume/destroy of every activity (with `restored` and `changingConfigurations`), rotation, `onTrimMemory` |
| every 15 s while the app is shown | `Heartbeat` | Java heap, native heap, PSS, number of threads, number of open files (growth means a leak) |
| earlier exits | `PreviousExit` | why the previous process ended (killed for memory, ANR, native crash with a trace) |
| player events | `Game`, `Stock`, `WebView`, `Load`, `Save` | game start with the resolved folder and file, chosen or restored root folder, WebView renderer lost, every load and save (slot, bytes, time, how it was written, engine errors) |
| breadcrumbs | `Crash` | the last 200 events are printed before the stack of a crash |

## Limits

* An exception that the code swallows without calling `Log.*` is not visible. The code
  that is known to do this is covered by StrictMode or the watchdog where possible.
* A native crash kills the process at once; its trace appears in the next launch as
  `PreviousExit` (Android 12 and newer).
* The log contains game titles, folder names and the text the game prints. Look at it
  before you send it to somebody.
* The debug build is slightly heavier (a logcat reader, a main thread ticker every
  100 ms, StrictMode). The release build is not affected.
