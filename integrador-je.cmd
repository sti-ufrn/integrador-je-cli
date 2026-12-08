@echo off
setlocal EnableExtensions DisableDelayedExpansion
pushd "%~dp0" || exit /b 2
set "JAR="
set "AMBIGUOUS="
if exist "integrador-je-cli.jar" set "JAR=integrador-je-cli.jar"
for %%J in ("integrador-je-cli\target\integrador-je-cli-*.jar") do if exist "%%~J" call :candidate "%%~J"
if not defined JAR goto :jarError
if defined AMBIGUOUS goto :jarError
set "JAVA="
call :checkJava "%CD%\jre-25\bin\java.exe"
if defined JAVA goto :launch
if defined JAVA_HOME call :checkJava "%JAVA_HOME%\bin\java.exe"
if defined JAVA goto :launch
for %%J in (java.exe) do if not "%%~$PATH:J"=="" call :checkJava "%%~$PATH:J"
if not defined JAVA (
  echo Instale o Java 25 LTS, configure JAVA_HOME ou baixe o ZIP com JRE. 1>&2
  popd
  exit /b 4
)
:launch
"%JAVA%" -jar "%JAR%" %*
set "CLI_CODE=%errorlevel%"
popd
exit /b %CLI_CODE%

:checkJava
if not exist "%~1" exit /b
rem java.specification.version contém apenas o número principal desde o Java 9.
"%~1" -XshowSettings:properties -version 2>&1 | "%SystemRoot%\System32\findstr.exe" /r /c:"java.specification.version = 2[5-9]$" /c:"java.specification.version = [3-9][0-9]$" /c:"java.specification.version = [1-9][0-9][0-9][0-9]*$" >nul
if not errorlevel 1 set "JAVA=%~1"
exit /b

:candidate
set "NAME=%~n1"
if /i "%NAME:~-8%"=="-sources" exit /b
if /i "%NAME:~-8%"=="-javadoc" exit /b
if /i "%NAME:~-6%"=="-tests" exit /b
if defined JAR set "AMBIGUOUS=1"
set "JAR=%~1"
exit /b

:jarError
echo Esperado um unico JAR executavel. Extraia o ZIP em uma pasta vazia. 1>&2
popd
exit /b 2
