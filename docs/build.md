# Building and verifying Questwave

Questwave is open source (Apache License 2.0, see `LICENSE` and `NOTICE`). The debug APK is
signed with the local Android debug key, so it can be installed next to Questopia/QuestPlayer (the
application ID is `com.questwave.player`).

## Requirements

* JDK 17
* Android SDK Platform 36 (`compileSdk`), Build-Tools 35+ (CI installs build-tools 35 for the zipalign check)
* Android NDK `27.3.13750724`
* CMake `3.22.1` (installed through the SDK manager)
* Windows/Linux/macOS with Gradle wrapper 8.13, Android Gradle Plugin 8.11.1 and Kotlin 2.1.20

`local.properties` must point to the SDK, e.g.:

```properties
sdk.dir=C:\\Users\\<you>\\AppData\\Local\\Android\\Sdk
```

## Local command line (Windows PowerShell)

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-17'
$env:ANDROID_HOME = 'C:\Users\<you>\AppData\Local\Android\Sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

cd D:\QSP\Questopia-3.19.4
.\gradlew.bat :app:assembleDebug --no-daemon --console=plain
```

Output:

```
app\build\outputs\apk\debug\app-debug.apk
```

Install with:

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

If several devices are attached, add `-s <serial>`. Uninstalling is not needed
before installing another Questwave debug build; `-r` replaces it.

## Android Studio

1. Open the `Questopia-3.19.4` folder (project name: Questwave).
2. Use the bundled JDK 17.
3. Make sure SDK Platform 34 and NDK 27.3.13750724 are installed.
4. Build → Build Bundle(s)/APK(s) → Build APK(s).

The native build is CMake-based (`app/src/main/jni/CMakeLists.txt`, which adds
`qsp-5.9.5/` and `qsp-5.7.0/`) and builds both engines for all four ABIs. Do not add `qsp/` to the include path: it contains a
`time.h`, which would shadow the system header.

## GitHub Actions

`.github/workflows/questwave-debug.yml` (name "Questwave CI") runs on Ubuntu:

* validates the Gradle wrapper, sets up JDK 17, the Android SDK, NDK
  `27.3.13750724`, CMake `3.22.1` and build-tools 35;
* `:app:testDebugUnitTest`, then `:app:assembleDebug` (uploads `questwave-debug-apk`);
* `:app:assembleDebugAndroidTest` (compiles the instrumented tests; no device is used);
* `:app:lintDebug` (uploads `questwave-lint-report`, prints a summary; lint errors fail the build);
* `:app:assembleRelease` (R8, unsigned) as a check only: the APK is not uploaded and
  cannot be installed;
* `.github/scripts/verify-apk.sh` and `zipalign -c -P 16` check that `libndkqsp.so` and
  `libndkqsplegacy.so` are
  present for all four ABIs and aligned to 16 KB.

`.github/workflows/questwave-codeql.yml` (name "Questwave CodeQL") scans the Java and
Kotlin code on every push to `main`, on pull requests and once a week. It only reports
findings (Security → Code scanning) and does not fail the build.

Trigger "Questwave CI" with **Run workflow**, a pull request or a push to
`main` or `claude/**`. No secrets or release keystore are
needed; Questwave has no release signing configuration, so a signed release needs
your own keystore (never commit it).

## What the build produces

* `libndkqsp.so` (QSP 5.9.5) and `libndkqsplegacy.so` (QSP 5.7.0) per ABI (`armeabi-v7a`,
  `arm64-v8a`, `x86`, `x86_64`).
* QSP version reported by `QSPGetVersion()`: `5.9.5` (default engine); the old engine
  reports `5.7.0`.
* Package `com.questwave.player`, label `Questwave`.

Quick checks:

```powershell
# package, label, ABIs
& "$env:ANDROID_HOME\build-tools\36.0.0\aapt.exe" dump badging `
  app\build\outputs\apk\debug\app-debug.apk |
  Select-String 'package:|application-label:|native-code'

# JNI symbols (42 NativeMethods methods)
& "$env:ANDROID_HOME\ndk\27.3.13750724\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-nm.exe" `
  -D --defined-only app\build\intermediates\stripped_native_libs\debug\out\lib\arm64-v8a\libndkqsp.so |
  Select-String 'Java_com_questwave_player_model_libQP_NativeMethods_'
```

## 16 KB page alignment

The linker is called with `-Wl,-z,max-page-size=16384`, and all four ELF libraries
report 16384-byte alignment on every `LOAD` segment. With AGP 8.1.2 the APK stored
the libraries at 4 KB offsets (`zipalign -P 16` reported BAD); AGP 8.5.2 and later (the
project uses 8.11.1) align them to 16 KB, and CI checks both on every build. CI also checks
that both libraries export the JNI functions and nothing of the engine internals
(`.github/scripts/verify-apk.sh`). `common-page-size`, the NDK and the linker
flags were deliberately not changed.
