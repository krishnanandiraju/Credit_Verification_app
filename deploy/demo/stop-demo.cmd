@echo off
rem Stops the demo and deletes its made-up data.
setlocal
cd /d "%~dp0..\.."
docker compose -f deploy/local/docker-compose.yml -f deploy/demo/compose.yml down -v
pause
