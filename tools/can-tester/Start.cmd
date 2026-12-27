@echo off
cd /d "%~dp0"
python -m pip install python-can pyserial pyusb libusb-package gs-usb
if errorlevel 1 (
 pause
 exit /b 1
)
python tester.py
pause
