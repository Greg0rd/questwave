# Native QSP 5.7.0 ("qsp-legacy") for Questwave

The old QSP engine, kept for older games that do not run correctly on QSP 5.9.5. A game
is switched to it on the game page. Nothing here is fetched at configure time, so CI works
offline and builds are repeatable.

## Source

| Component | Version | Revision | License | Local path |
| --- | --- | --- | --- | --- |
| QSP legacy | 5.7.0 | `02136ee3512a2cf695a7ba044f4ba7cde8513ebe` | LGPL-2.1-or-later | `qsp/` |

Upstream: <https://github.com/QSPFoundation/qsp-legacy>.

The engine core (`qsp/*.c`, `qsp/*.h`) and the host-neutral binding
(`qsp/bindings/default`) are included as upstream has them, except `qsp/text.c` (see
"Changes to the upstream sources"). The Java binding and the
platform bindings of the upstream repository are not used. The source headers state
"GNU Lesser General Public License, version 2.1 or (at your option) any later version";
the upstream repository has no licence file, so the text of the LGPL-2.1 is kept here as
`LICENSE-LGPL-2.1` (and in `licenses/QSP-legacy-LGPL-2.1.txt`).

Oniguruma is not duplicated: the library links the static `onig` target built in
`../qsp-5.9.5/`.

## Changes to the upstream sources

* `qsp/text.c`: text buffers and the arrays of `qspSplitStr` grow by half of their size
  (`qspGrowGeometric`) instead of by a fixed step, so loading a big saved game takes
  seconds, not minutes. Above 2^29 items the growth falls back to the fixed extra, so the
  size cannot overflow `int`. The same change is made in `../qsp-5.9.5/qsp/text.c`.

## Layout

```
CMakeLists.txt             native build, target ndkqsplegacy (libndkqsplegacy.so)
androidqspwrapper_legacy.c Questwave JNI adapter (not part of QSP)
qsp_legacy_config.h.cmakein generated qsp_legacy_config.h template
qsp/                       QSP 5.7.0 sources (LGPL-2.1-or-later)
LICENSE-LGPL-2.1           licence text
```

## Build notes

* `QSP_CHAR` is a 16-bit character (`_UNICODE`), like in the 5.9.5 library.
* Two libraries need two JNI classes: `NativeMethods` (5.9.5) and `NativeMethodsLegacy`
  (5.7.0). Both implement the same Java interface, `QspNative`.
* The library exports only its JNI functions (hidden visibility, `--exclude-libs,ALL`),
  so it can be loaded next to `libndkqsp.so` without symbol clashes. The two engines are
  never used at the same time.
* As in the 5.9.5 directory, `qsp/` is deliberately **not** on the include path.
* Saves are UTF-16LE text that starts with `QSPSAVEDGAME`, a line break and the engine
  version. The two engines do not read each other's saves; Questwave reads the version
  from the save and refuses a save of the other engine.
* The adapter is Questwave's own file and is not distributed as part of QSP. To satisfy
  the LGPL, the complete source of the library is in this repository, and the library can
  be rebuilt with `docs/build.md`.
