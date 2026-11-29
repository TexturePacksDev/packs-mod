@rem Gradle 2.14.1 wrapper launcher for the 1.8.9 Forge build. ForgeGradle 2.1 needs JDK 8:
@rem set PACKS_JDK8_HOME, or the script falls back to the Eclipse Adoptium JDK 8 install.
@if "%DEBUG%"=="" @echo off
if "%OS%"=="Windows_NT" setlocal

set DIRNAME=%~dp0
if "%DIRNAME%"=="" set DIRNAME=.
set APP_HOME=%DIRNAME%
for %%i in ("%APP_HOME%") do set APP_HOME=%%~fi

if not defined PACKS_JDK8_HOME (
    for /d %%d in ("C:\Program Files\Eclipse Adoptium\jdk-8*") do set "PACKS_JDK8_HOME=%%d"
)
if not defined PACKS_JDK8_HOME (
    for /d %%d in ("C:\Program Files\Java\jdk1.8*") do set "PACKS_JDK8_HOME=%%d"
)
if defined PACKS_JDK8_HOME set "JAVA_HOME=%PACKS_JDK8_HOME%"
if not defined JAVA_HOME (
    echo ERROR: no JDK 8 found. Set PACKS_JDK8_HOME. 1>&2
    exit /b 1
)
set JAVA_EXE=%JAVA_HOME%\bin\java.exe

"%JAVA_EXE%" "-Xmx64m" "-Xms64m" "-Dorg.gradle.appname=gradlew" -classpath "%APP_HOME%\gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
exit /b %ERRORLEVEL%
