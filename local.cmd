@echo off
REM Biaojing local entry point.
REM   local.cmd                 build and start Docker deployment
REM   local.cmd dev             start backend + frontend from source (hot reload)
REM   local.cmd backend         start backend from source only
REM   local.cmd status          show container status
REM   local.cmd logs            follow logs
REM   local.cmd down            stop containers, keep data and database
REM   local.cmd clean           remove local app images and build outputs
REM   local.cmd infra           check host MySQL only
REM All arguments are passed through to scripts\local.ps1.
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\local.ps1" %*
exit /b %ERRORLEVEL%
