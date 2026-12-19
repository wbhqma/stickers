@echo off
setlocal
cd /d "%~dp0"
if not defined REVIEW_PYTHON set "REVIEW_PYTHON=python"
if exist ".venv\Scripts\python.exe" set "REVIEW_PYTHON=%CD%\.venv\Scripts\python.exe"
if not exist "target\stickers-0.0.1-SNAPSHOT.jar" (
  call mvnw.cmd package
  if errorlevel 1 goto fail
)
"%REVIEW_PYTHON%" -c "import PIL,onnxruntime,numpy" || goto fail
"%REVIEW_PYTHON%" moderate.py --setup || goto fail
java -jar target\stickers-0.0.1-SNAPSHOT.jar
if errorlevel 1 goto fail
exit /b
:fail
echo Check the setup instructions in README.md.
pause
exit /b 1
