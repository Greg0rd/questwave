# Questwave native QSP 5.7.0 ("qsp-legacy") adapter.
#
# The QSP 5.7.0 engine is vendored under qsp/ at a pinned revision (see
# README.md next to the sources). It is built as its own shared library,
# libndkqsplegacy.so, next to the QSP 5.9.5 one, and shares the Oniguruma
# build of the 5.9.5 directory. The library contains:
#   * the QSP 5.7.0 engine (LGPL-2.1-or-later),
#   * the default (host-neutral) QSP binding,
#   * Oniguruma (BSD-2-Clause, linked statically),
#   * androidqspwrapper_legacy.c -- the JNI adapter implementing the
#     "NativeMethods" surface of Questwave on top of the 5.7.0 API.
#
# The two engines never run at the same time, and the libraries do not export
# any engine symbol, so both can be loaded in one process.

cmake_minimum_required(VERSION 3.22.1)

project(questwave_qsp_legacy C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

include(GenerateExportHeader)

set(qsp-legacy_VERSION "5.7.0")
set(QSP_LEGACY_GAMEMIN_VER "5.7.0")
configure_file(
    "${CMAKE_CURRENT_SOURCE_DIR}/qsp_legacy_config.h.cmakein"
    "${CMAKE_CURRENT_BINARY_DIR}/qsp_legacy_config.h"
    @ONLY
)

set(QSP_LEGACY_SOURCES
    qsp/actions.c
    qsp/callbacks.c
    qsp/codetools.c
    qsp/coding.c
    qsp/common.c
    qsp/errors.c
    qsp/game.c
    qsp/locations.c
    qsp/mathops.c
    qsp/memwatch.c
    qsp/menu.c
    qsp/objects.c
    qsp/playlist.c
    qsp/statements.c
    qsp/text.c
    qsp/time.c
    qsp/towlower.c
    qsp/towupper.c
    qsp/variables.c
    qsp/variant.c
    qsp/bindings/default/default_callbacks.c
    qsp/bindings/default/default_coding.c
    qsp/bindings/default/default_control.c
    androidqspwrapper_legacy.c
)

add_library(ndkqsplegacy SHARED ${QSP_LEGACY_SOURCES})

set_target_properties(ndkqsplegacy PROPERTIES
    C_STANDARD 11
    C_STANDARD_REQUIRED ON
    C_VISIBILITY_PRESET hidden
)

# _UNICODE makes QSP_CHAR a 16-bit code unit, i.e. exactly a Java char, so the
# adapter copies strings without any transcoding. _POSIX_C_SOURCE and
# _DEFAULT_SOURCE match the upstream build.
target_compile_definitions(ndkqsplegacy PRIVATE
    _UNICODE
    _POSIX_C_SOURCE=200809L
    _DEFAULT_SOURCE
)

target_compile_options(ndkqsplegacy PRIVATE
    -O3
    -ffunction-sections
    -fdata-sections
    -Wall
    -Wno-char-subscripts
    -Wno-unused-variable
    -Wno-unused-but-set-variable
    -Wno-unused-function
    -Wno-parentheses
    -Werror=incompatible-pointer-types
    -Werror=implicit-function-declaration
    -Werror=int-conversion
)

# The qsp/ directory is *not* an include directory: it holds headers named like
# system headers (time.h). The engine includes its own headers relative to the
# source files; the adapter uses the qsp/ prefix.
target_include_directories(ndkqsplegacy PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${CMAKE_CURRENT_BINARY_DIR}"
)

# "onig" is the static Oniguruma target defined in ../qsp-5.9.5.
target_link_libraries(ndkqsplegacy PRIVATE onig log)

# 16 KB page size support (Android 15+). Oniguruma and the engine stay private
# to this library.
target_link_options(ndkqsplegacy PRIVATE
    -Wl,--gc-sections
    -Wl,--exclude-libs,ALL
    -Wl,-z,max-page-size=16384
)

# qsp_legacy_export.h is included by qsp/bindings/qsp.h.
generate_export_header(ndkqsplegacy
    BASE_NAME Qsp_Legacy
    EXPORT_MACRO_NAME QSP_LEGACY_EXTERN
    EXPORT_FILE_NAME "${CMAKE_CURRENT_BINARY_DIR}/qsp_legacy_export.h"
)
