# Lê ou muda a versão do app Android (usado pelo publicar-versao.bat).
#   sem parâmetro: mostra a versão atual
#   -Nova 3.2.1  : grava versionName 3.2.1 e soma 1 no versionCode
param([string]$Nova = "")
$path = Join-Path $PSScriptRoot "..\android\app\build.gradle.kts"
$text = [IO.File]::ReadAllText((Resolve-Path $path))
if (-not $Nova) {
    [regex]::Match($text, 'versionName = "([0-9.]+)').Groups[1].Value
    exit 0
}
if ($Nova -notmatch '^\d+\.\d+\.\d+$') { Write-Error "Use o formato 3.2.1"; exit 1 }
$code = [int][regex]::Match($text, 'versionCode = (\d+)').Groups[1].Value + 1
$text = $text -replace 'versionCode = \d+', "versionCode = $code"
$text = $text -replace 'versionName = "[^"]+"', "versionName = `"$Nova-android`""
[IO.File]::WriteAllText((Resolve-Path $path), $text)
Write-Output "versionName $Nova, versionCode $code"
