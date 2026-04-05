@echo off
echo ================================
echo  Build do DualcamAndroid APK
echo ================================
echo.

cd /d "%~dp0"

REM Remove o arquivo de daemon JVM gerado pelo Android Studio (causa o erro --jvm-vendor)
if exist "gradle\gradle-daemon-jvm.properties" (
    del /f /q "gradle\gradle-daemon-jvm.properties"
    echo Arquivo de daemon JVM removido.
)

REM Tenta encontrar o Java do Android Studio automaticamente
if not defined JAVA_HOME (
    for %%d in (
        "%PROGRAMFILES%\Android\Android Studio\jbr"
        "%PROGRAMFILES%\Android\Android Studio\jre"
        "%LOCALAPPDATA%\Programs\Android Studio\jbr"
        "%LOCALAPPDATA%\Programs\Android Studio\jre"
        "%PROGRAMFILES(X86)%\Android\Android Studio\jbr"
        "%PROGRAMFILES(X86)%\Android\Android Studio\jre"
    ) do (
        if exist "%%~d\bin\java.exe" (
            set "JAVA_HOME=%%~d"
            echo Java encontrado em: %%~d
            goto :java_found
        )
    )
    REM Tenta encontrar pelo registro do Windows
    for /f "tokens=2*" %%a in ('reg query "HKLM\SOFTWARE\Android Studio" /v Jdk 2^>nul') do (
        if exist "%%b\bin\java.exe" (
            set "JAVA_HOME=%%b"
            echo Java encontrado via registro: %%b
            goto :java_found
        )
    )
    echo ERRO: Java nao encontrado. Instale o Android Studio em:
    echo https://developer.android.com/studio
    pause
    exit /b 1
)

:java_found
set "PATH=%JAVA_HOME%\bin;%PATH%"
echo JAVA_HOME = %JAVA_HOME%
echo.

REM Configura o ANDROID_HOME se nao estiver definido
if not defined ANDROID_HOME (
    if exist "%LOCALAPPDATA%\Android\Sdk" (
        set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
        echo ANDROID_HOME = %LOCALAPPDATA%\Android\Sdk
    )
)

echo Gerando APK debug...
echo.
call gradlew.bat assembleDebug --no-daemon

if %ERRORLEVEL% == 0 (
    echo.
    echo APK gerado com sucesso!
    echo Caminho: app\build\outputs\apk\debug\app-debug.apk
    echo.
    start "" "app\build\outputs\apk\debug"
) else (
    echo.
    echo Falha ao gerar o APK. Veja o log acima para detalhes.
)

pause
