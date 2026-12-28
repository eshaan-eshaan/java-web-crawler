@echo off
rem Double-click to run the JSP web interface: database, build (first time only), Tomcat, browser.
rem "run.bat rebuild" builds again after a code change. "run.bat test" does not open the browser.
setlocal
cd /d "%~dp0"
title JSP Web App - port 8095

set "PORT=8095"
set "OPEN=open"
set "REBUILD="
if /i "%~1"=="test" set "OPEN="
if /i "%~2"=="test" set "OPEN="
if /i "%~1"=="rebuild" set "REBUILD=1"
if /i "%~2"=="rebuild" set "REBUILD=1"

set "JDK=%ProgramFiles%\Eclipse Adoptium\jdk-21.0.12.101-hotspot"
set "JAVA=java"
if exist "%JDK%\bin\java.exe" set "JAVA=%JDK%\bin\java.exe"
if not defined JAVA_HOME if exist "%JDK%\bin\java.exe" set "JAVA_HOME=%JDK%"

rem Already running? Just open the browser.
curl -s -o nul http://localhost:%PORT%/crawler/login >nul 2>nul && goto :open

echo [1/3] Starting Docker and the database...
docker info >nul 2>nul && goto :db
start "" "%ProgramFiles%\Docker\Docker\Docker Desktop.exe"
set /a tries=0
:waitdocker
ping -n 3 127.0.0.1 >nul
docker info >nul 2>nul && goto :db
set /a tries+=1
if %tries% lss 60 goto :waitdocker
echo Docker did not start. If it shows an error box, press Quit and then run:
echo   powershell -ExecutionPolicy Bypass -File ..\scripts\fix-docker-startup.ps1 -StartDocker
goto :fail

:db
docker compose -f ..\docker-compose.yml up -d
if errorlevel 1 goto :fail
set /a tries=0
:waitdb
docker exec crawler-db pg_isready -U crawler >nul 2>nul && goto :build
ping -n 3 127.0.0.1 >nul
set /a tries+=1
if %tries% lss 30 goto :waitdb
echo The database did not become ready.
goto :fail

:build
if defined REBUILD goto :package
if exist target\tomcat-lib if exist target\crawler-jsp\WEB-INF\web.xml goto :start
:package
echo [2/3] Building the project (the first build takes a while)...
call ..\mvnw.cmd -q -B -f pom.xml clean package
if errorlevel 1 goto :fail

:start
echo [3/3] Tomcat: http://localhost:%PORT%/crawler/  (close this window to stop it)
"%JAVA%" -cp "target\classes;target\tomcat-lib\*" com.eshaan.crawler.jsp.Launcher %OPEN%
if errorlevel 1 goto :fail
exit /b 0

:open
if defined OPEN start "" http://localhost:%PORT%/crawler/
exit /b 0

:fail
if defined OPEN pause
exit /b 1
