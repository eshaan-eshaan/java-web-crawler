@echo off
rem One double-click demo: Docker + database + demo website + crawler + browser.
setlocal
cd /d "%~dp0"
title Web Crawler - Demo Starter

set "PORT=8090"
set "JAR=target\crawler-0.0.1-SNAPSHOT.jar"
set "JAVA=java"
if exist "%ProgramFiles%\Eclipse Adoptium\jdk-21.0.12.101-hotspot\bin\java.exe" set "JAVA=%ProgramFiles%\Eclipse Adoptium\jdk-21.0.12.101-hotspot\bin\java.exe"

if not exist "%JAR%" (
  echo JAR file nahi mili: %JAR%
  goto :fail
)

rem Already running? Just open the browser.
curl -s -f http://localhost:%PORT%/actuator/health >nul 2>nul && goto :open

echo [1/4] Docker check ho raha hai...
docker info >nul 2>nul && goto :db
start "" "%ProgramFiles%\Docker\Docker\Docker Desktop.exe"
set /a tries=0
:waitdocker
ping -n 3 127.0.0.1 >nul
docker info >nul 2>nul && goto :db
set /a tries+=1
if %tries% lss 60 goto :waitdocker
echo Docker start nahi hua. Error box dikhe to Quit dabao, phir ye chalao:
echo   powershell -ExecutionPolicy Bypass -File scripts\fix-docker-startup.ps1 -StartDocker
goto :fail

:db
echo [2/4] Database start ho raha hai...
docker compose up -d
if errorlevel 1 goto :fail
set /a tries=0
:waitdb
docker exec crawler-db pg_isready -U crawler >nul 2>nul && goto :site
ping -n 3 127.0.0.1 >nul
set /a tries+=1
if %tries% lss 30 goto :waitdb
echo Database ready nahi hua.
goto :fail

:site
echo [3/4] Demo website - port 8081
curl -s -f http://127.0.0.1:8081/ >nul 2>nul || start "Demo Website 8081" cmd /k call demo-site\run.bat

echo [4/4] Crawler - port %PORT%
start "Crawler %PORT%" cmd /k ""%JAVA%" -jar %JAR% --server.port=%PORT% --crawler.engine.allow-private-addresses=true"
set /a tries=0
:waitapp
ping -n 3 127.0.0.1 >nul
curl -s -f http://localhost:%PORT%/actuator/health >nul 2>nul && goto :open
set /a tries+=1
if %tries% lss 45 goto :waitapp
echo Crawler start nahi hua. "Crawler" wali window me error dekho.
goto :fail

:open
echo Ready: http://localhost:%PORT%
if /i not "%~1"=="test" start "" http://localhost:%PORT%
exit /b 0

:fail
if /i not "%~1"=="test" pause
exit /b 1
