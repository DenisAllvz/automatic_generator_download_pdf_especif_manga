@echo off
setlocal EnableDelayedExpansion
title Manga Manager - testar no emulador
rem Liga o tablet virtual (MM_Tablet), instala o APK mais novo da pasta dist e abre o app.
rem Para usar: dois cliques neste arquivo.

set "SDK=%LOCALAPPDATA%\Android\Sdk"
if defined ANDROID_HOME set "SDK=%ANDROID_HOME%"
set "ADB=%SDK%\platform-tools\adb.exe"
set "EMU=%SDK%\emulator\emulator.exe"
set "AVD=MM_Tablet"
set "PKG=com.denisallvz.mangamanager"

if not exist "%ADB%" (
  echo Nao achei o Android SDK em "%SDK%".
  echo Instale o Android Studio ou defina a variavel ANDROID_HOME.
  pause & exit /b 1
)

rem APK mais novo da pasta dist (pela data do arquivo)
set "APK="
for /f "delims=" %%F in ('dir /b /o:-d "%~dp0dist\MangaManager-Android-*.apk" 2^>nul') do if not defined APK set "APK=%~dp0dist\%%F"
if not defined APK (
  echo Nenhum APK encontrado em "%~dp0dist".
  pause & exit /b 1
)
echo APK: %APK%

rem Liga o emulador se nenhum aparelho estiver conectado
"%ADB%" start-server >nul 2>&1
set "RUNNING="
for /f "skip=1 tokens=1,2" %%A in ('"%ADB%" devices') do if "%%B"=="device" set "RUNNING=1"
if not defined RUNNING (
  echo Ligando o tablet virtual %AVD%...
  start "" "%EMU%" -avd %AVD% -no-snapshot-save
)

echo Esperando o Android terminar de ligar (pode levar 1 ou 2 minutos)...
"%ADB%" wait-for-device
:boot
set "BOOT="
for /f "delims=" %%B in ('"%ADB%" shell getprop sys.boot_completed 2^>nul') do set "BOOT=%%B"
if not "%BOOT%"=="1" (
  timeout /t 3 /nobreak >nul
  goto boot
)

echo Instalando (por cima da versao anterior, sem apagar a biblioteca)...
"%ADB%" install -r "%APK%"
if errorlevel 1 (
  echo A instalacao falhou. Veja a mensagem acima.
  pause & exit /b 1
)

"%ADB%" shell monkey -p %PKG% -c android.intent.category.LAUNCHER 1 >nul 2>&1
echo.
echo Pronto: o Manga Manager esta aberto no emulador.
echo Dica: para o zoom de pinca, segure Ctrl e arraste com o mouse.
timeout /t 8 >nul
