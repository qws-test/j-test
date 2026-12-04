@echo off
rem ============================================================
rem  XLSX Compare - сборка и запуск под Windows 10 (cmd.exe)
rem  Использование:
rem     run.cmd build                          - компиляция в out\
rem     run.cmd                                - GUI (сборка при необходимости)
rem     run.cmd compare A.xlsx B.xlsx [--key "Колонка" ...] [--html отчёт.html] [--no-gui]
rem     run.cmd A.xlsx B.xlsx                  - то же, что compare
rem  Требуется JDK 17+ (javac/java в PATH или JAVA_HOME).
rem ============================================================
setlocal EnableExtensions EnableDelayedExpansion
chcp 65001 >nul
cd /d "%~dp0"

set "CP=out;libs\*"

rem --- найти javac/java: сначала JAVA_HOME, потом PATH ---
set "JAVAC=javac"
set "JAVA=java"
if defined JAVA_HOME (
    if exist "%JAVA_HOME%\bin\javac.exe" (
        set "JAVAC=%JAVA_HOME%\bin\javac.exe"
        set "JAVA=%JAVA_HOME%\bin\java.exe"
    ) else (
        echo [ОШИБКА] В JAVA_HOME нет bin\javac.exe: "%JAVA_HOME%"
        exit /b 2
    )
) else (
    where javac >nul 2>nul || (
        echo [ОШИБКА] javac не найден. Установите JDK 17+ и добавьте его в PATH или задайте JAVA_HOME.
        exit /b 2
    )
)

if /i "%~1"=="build" goto :build

if not exist "out\" goto :build_auto

:dispatch
if /i "%~1"=="compare" (
    shift /1
    %JAVA% -cp "%CP%" ru.xlsxcompare.Main %*
    exit /b %ERRORLEVEL%
)
if "%~1"=="" (
    start "" %JAVA% -cp "%CP%" ru.xlsxcompare.Main
    exit /b 0
)
rem аргументы воспринимать как файлы: run.cmd A.xlsx B.xlsx ...
%JAVA% -cp "%CP%" ru.xlsxcompare.Main %*
exit /b %ERRORLEVEL%

:build_auto
call :build || exit /b 1
goto :dispatch

:build
echo Сборка проекта...
if not exist "out" mkdir out
dir /s /b src\main\java\*.java > "%TEMP%\xlsxcompare_sources.txt" 2>nul
if not exist "%TEMP%\xlsxcompare_sources.txt" (
    echo [ОШИБКА] Не найдены исходники в src\main\java
    exit /b 1
)
%JAVAC% -encoding UTF-8 --release 17 -cp "libs\*" -d out @"%TEMP%\xlsxcompare_sources.txt"
set "RC=%ERRORLEVEL%"
del "%TEMP%\xlsxcompare_sources.txt" >nul 2>nul
if not "%RC%"=="0" (
    echo [ОШИБКА] Компиляция завершилась с кодом %RC%
    exit /b %RC%
)
echo Сборка завершена: out\
exit /b 0
