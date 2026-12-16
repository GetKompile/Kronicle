@echo off
setlocal
set SCRIPT_DIR=%~dp0
if "%KRONICLE_JAVA%"=="" (
  if not "%JAVA_HOME%"=="" (set KRONICLE_JAVA=%JAVA_HOME%\bin\java.exe) else (set KRONICLE_JAVA=java)
)
"%KRONICLE_JAVA%" -Dfile.encoding=UTF-8 -Djava.awt.headless=true -cp "%SCRIPT_DIR%..\lib\kronicle-mcp-server.jar;%SCRIPT_DIR%..\lib\deps\*" ai.kompile.kronicle.mcp.KronicleMcpServerApplication %*
