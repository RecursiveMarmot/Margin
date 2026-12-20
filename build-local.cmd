@echo off
setlocal
set "ORG_GRADLE_PROJECT_personalRelease=true"
cd /d "%~dp0"
set "BASE=D:\applicationData\Margin"
set "GRADLE_USER_HOME=%BASE%\Gradle\cache"
set "ANDROID_HOME=%BASE%\Android\Sdk"
set "ANDROID_USER_HOME=%BASE%\Android\user"
set "ANDROID_SDK_HOME="
set "TEMP=%BASE%\temp"
set "TMP=%TEMP%"
set "ORG_GRADLE_PROJECT_marginBuildDir=%BASE%\output\app"
set "JAVA_TOOL_OPTIONS=%JAVA_TOOL_OPTIONS% -Djava.io.tmpdir=%TEMP% -Duser.home=%BASE%\home"
if not exist "%TEMP%" mkdir "%TEMP%"
if not exist "%BASE%\home" mkdir "%BASE%\home"
if exist "%BASE%\Gradle\gradle-8.9\bin\gradle.bat" (
  call "%BASE%\Gradle\gradle-8.9\bin\gradle.bat" %*
) else (
  call gradlew.bat %*
)
exit /b %errorlevel%
