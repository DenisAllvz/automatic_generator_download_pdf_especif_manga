@echo off
setlocal EnableExtensions
title Manga Manager - publicar nova versao do app Android
rem Gera o APK, publica no GitHub Releases e os apps dos amigos avisam da atualizacao.
rem Precisa do GitHub CLI (gh) com login feito uma vez: gh auth login
cd /d "%~dp0"

where gh >nul 2>&1 || (echo Instale o GitHub CLI: https://cli.github.com & pause & exit /b 1)
gh auth status >nul 2>&1
if errorlevel 1 (
  echo Primeiro login no GitHub.
  echo 1. Copie o codigo de 8 letras que aparece abaixo [ex.: ABCD-1234].
  echo 2. Aperte Enter: o navegador abre em github.com/login/device.
  echo 3. Cole o codigo, clique em Continue e depois em Authorize github.
  echo.
  gh auth login --web --hostname github.com --git-protocol https --skip-ssh-key
  if errorlevel 1 (echo Login nao concluido. & pause & exit /b 1)
)

set "GRADLE=android\app\build.gradle.kts"
for /f "delims=" %%V in ('powershell -NoProfile -ExecutionPolicy Bypass -File tools\android-versao.ps1') do set "ATUAL=%%V"
echo Versao atual: %ATUAL%
set /p "NOVA=Numero da nova versao (ex.: 3.2.1): "
if "%NOVA%"=="" (echo Nenhuma versao informada. & pause & exit /b 1)
set /p "NOTAS=O que mudou (uma frase, aparece para os amigos): "
if "%NOTAS%"=="" set "NOTAS=Melhorias e correcoes."

rem Atualiza versionName e soma 1 no versionCode
powershell -NoProfile -ExecutionPolicy Bypass -File tools\android-versao.ps1 -Nova "%NOVA%"
if errorlevel 1 (echo Nao consegui mudar a versao. & pause & exit /b 1)

echo.
echo Gerando o APK (leva uns minutos)...
pushd android
call gradlew.bat :app:assembleRelease -q
if errorlevel 1 (popd & echo O APK nao foi gerado. Veja o erro acima. & pause & exit /b 1)
popd
set "APK=dist\MangaManager-Android-%NOVA%.apk"
copy /y "android\app\build\outputs\apk\release\app-release.apk" "%APK%" >nul

echo Salvando a versao no Git...
for /f "delims=" %%B in ('git rev-parse --abbrev-ref HEAD') do set "BRANCH=%%B"
git add "%GRADLE%" CHANGELOG.md
git commit -q -m "chore(android): versao %NOVA%"
git push -q origin "%BRANCH%"

echo Publicando no GitHub...
gh release create "android-v%NOVA%" "%APK%" --target "%BRANCH%" --title "Manga Manager Android %NOVA%" --notes "%NOTAS%"
if errorlevel 1 (echo A publicacao falhou. Veja o erro acima. & pause & exit /b 1)

echo.
echo Pronto: versao %NOVA% publicada. Os apps dos amigos vao avisar ao abrir
echo (ou na hora, em Ajustes ^> Procurar atualizacao).
pause
