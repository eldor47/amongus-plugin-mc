@echo off
rem Same as start-server.bat, but deletes the world first so you get a new seed.
call "%~dp0start-server.bat" fresh %*
