@echo off
setlocal EnableExtensions
pushd "%~dp0" || exit /b 1

rem Keep the running instance's mod files untouched.
powershell.exe -NoProfile -NonInteractive -Command "$client = Get-CimInstance Win32_Process -Filter 'Name=''java.exe'' OR Name=''javaw.exe''' | Where-Object { $_.CommandLine -match 'forgeclientdev|combinedClient' } | Select-Object -First 1; if ($client) { exit 1 }"
if errorlevel 1 (
    echo Close the Minecraft development client before starting this build.
    goto failed
)

set "CoreVersion="
for /f "tokens=1,* delims==" %%A in ('findstr /b /c:"mod_version=" gradle.properties') do set "CoreVersion=%%B"
if not defined CoreVersion (
    echo Missing mod_version in gradle.properties.
    goto failed
)

call "%~dp0gradlew.bat" jar --console=plain
if errorlevel 1 goto failed

set "CoreJar=%~dp0build\libs\gdynworld-%CoreVersion%.jar"
if not exist "%CoreJar%" (
    echo Core JAR not found: "%CoreJar%"
    goto failed
)

call "%~dp0gradlew.bat" -p combat-expansion stageCombinedMod --console=plain
if errorlevel 1 goto failed

call "%~dp0gradlew.bat" -p vanilla-expansion "-PcoreJar=%CoreJar%" runCombinedClient --console=plain
if errorlevel 1 goto failed
popd
exit /b 0

:failed
echo.
echo The combined client did not start. See the message above.
pause
popd
exit /b 1
