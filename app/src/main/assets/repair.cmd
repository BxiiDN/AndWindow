@echo off
chcp 65001 >nul
rem Part of WinAdroid. For a new Windows whose first-time setup keeps restarting ("Why did my PC restart?"):
rem finishes that setup without its pages and starts Windows with the account the installation would have made.
if /i "%USERNAME%"=="{{USER}}" echo Windows is set up already. & exit /b 1
echo Repairing the Windows setup. This can take some minutes; Windows restarts by itself.
net user "{{USER}}" >nul 2>&1 || net user "{{USER}}" /add || goto failed
net user "{{USER}}" /active:yes >nul
powershell -NoProfile -Command "Add-LocalGroupMember -SID S-1-5-32-544 -Member '{{USER}}' -ErrorAction SilentlyContinue"
set L=HKLM\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Winlogon
reg add "%L%" /v AutoAdminLogon /t REG_SZ /d 1 /f >nul || goto failed
reg add "%L%" /v DefaultUserName /t REG_SZ /d "{{USER}}" /f >nul
reg add "%L%" /v DefaultPassword /t REG_SZ /d "" /f >nul
reg add "%L%" /v DefaultDomainName /t REG_SZ /d "." /f >nul
reg add "%L%" /v EnableFirstLogonAnimation /t REG_DWORD /d 0 /f >nul
set O=HKLM\SOFTWARE\Microsoft\Windows\CurrentVersion\OOBE
for %%v in (SkipMachineOOBE SkipUserOOBE PrivacyConsentStatus) do reg add "%O%" /v %%v /t REG_DWORD /d 1 /f >nul
reg delete "%O%" /v LaunchUserOOBE /f >nul 2>&1
reg add HKLM\SOFTWARE\Policies\Microsoft\Windows\OOBE /v DisablePrivacyExperience /t REG_DWORD /d 1 /f >nul
powercfg /change monitor-timeout-ac 0
pnputil /add-driver "%~dp0drivers\*.inf" /subdirs /install
powercfg /hibernate off
powercfg /change standby-timeout-ac 0
{{LOGON}}
rem Last of all, so that an interruption leaves the setup as it was.
set S=HKLM\SYSTEM\Setup
for %%v in (OOBEInProgress SystemSetupInProgress SetupPhase SetupType) do reg add %S% /v %%v /t REG_DWORD /d 0 /f >nul || goto failed
reg add %S% /v CmdLine /t REG_SZ /d "" /f >nul
echo Done. Restarting...
shutdown /r /f /t 3
exit
:failed
echo The repair did not work. Nothing was changed that stops the setup from going on.
