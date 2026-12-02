@echo off
setlocal
pushd "%~dp0" || exit /b 1
set "story_compiler=javac"
set "story_runtime=java"
set "story_jdk=%JAVA_HOME%"
if not exist "%story_jdk%\bin\javac.exe" (
    set "story_jdk="
    for /d %%J in ("%ProgramFiles%\Java\jdk-*") do (
        if exist "%%~fJ\bin\javac.exe" set "story_jdk=%%~fJ"
    )
)
if defined story_jdk (
    set "story_compiler=%story_jdk%\bin\javac.exe"
    set "story_runtime=%story_jdk%\bin\java.exe"
)
"%story_compiler%" --release 17 -encoding UTF-8 -sourcepath src -d build src\storysprout\Main.java
if errorlevel 1 (
    popd
    exit /b 1
)
"%story_runtime%" -Dfile.encoding=UTF-8 -cp build storysprout.Main %*
set "story_exit=%errorlevel%"
popd
exit /b %story_exit%
