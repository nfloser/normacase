@echo off
rem double click starts the normacase demo, parameters are passed on like demo.cmd -Reset
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0demo.ps1" %*
if errorlevel 1 pause
