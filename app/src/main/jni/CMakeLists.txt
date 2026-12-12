# Questwave native libraries.
#
#   libndkqsp.so        QSP 5.9.5 engine + adapter   (qsp-5.9.5/)
#   libndkqsplegacy.so  QSP 5.7.0 engine + adapter   (qsp-5.7.0/)
#
# qsp-5.9.5 defines the static Oniguruma target "onig" that both libraries use,
# so it is added first.

cmake_minimum_required(VERSION 3.22.1)

project(questwave_native C)

add_subdirectory(qsp-5.9.5)
add_subdirectory(qsp-5.7.0)
