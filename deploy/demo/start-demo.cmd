@echo off
rem Double-click to start the demo. Needs Docker Desktop, running.
setlocal
cd /d "%~dp0..\.."
docker info >nul 2>&1
if errorlevel 1 (
  echo Docker Desktop is not running. Start it, wait until it says it is running, then try again.
  echo Get it from https://www.docker.com/products/docker-desktop/
  pause
  exit /b 1
)
echo Starting. The first time downloads and builds the app, which can take several minutes.
docker compose -f deploy/local/docker-compose.yml -f deploy/demo/compose.yml up --build -d
if errorlevel 1 (
  echo The demo did not start. Copy the lines above and send them to Claude.
  pause
  exit /b 1
)
start http://localhost:8090
echo The demo is open at http://localhost:8090. Double-click stop-demo.cmd when you are done.
pause
