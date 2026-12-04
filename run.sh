#!/usr/bin/env bash
# Сборка и запуск XLSX Compare.
#   ./run.sh build                 — компиляция
#   ./run.sh                       — GUI
#   ./run.sh compare A.xlsx B.xlsx [--key "Колонка" ...] [--html отчёт.html] [--no-gui]
set -euo pipefail
cd "$(dirname "$0")"

CP="libs/*:out"

build() {
  mkdir -p out
  javac -encoding UTF-8 --release 17 -cp "libs/*" -d out $(find src/main/java -name '*.java')
  echo "Сборка завершена: out/"
}

case "${1:-gui}" in
  build)
    build
    ;;
  compare)
    shift
    [[ -d out ]] || build
    java -cp "$CP" ru.xlsxcompare.Main "$@"
    ;;
  gui)
    [[ -d out ]] || build
    java -cp "$CP" ru.xlsxcompare.Main
    ;;
  *)
    # аргументы воспринимать как файлы: ./run.sh a.xlsx b.xlsx
    [[ -d out ]] || build
    java -cp "$CP" ru.xlsxcompare.Main "$@"
    ;;
esac
