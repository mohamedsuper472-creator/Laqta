; Installs Laqta for one person; no administrator password needed.
Unicode true
ManifestDPIAware true
SetCompressor /SOLID lzma
SetCompressorDictSize 64
!include "MUI2.nsh"
!include "FileFunc.nsh"

Name "Laqta"
OutFile "${OUT}"
RequestExecutionLevel user
InstallDir "$LOCALAPPDATA\Programs\Laqta"
!define KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\Laqta"

!define MUI_ICON "${WORK}/laqta.ico"
!define MUI_UNICON "${WORK}/laqta.ico"
!define MUI_FINISHPAGE_RUN "$INSTDIR\Laqta.exe"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"
!insertmacro MUI_LANGUAGE "Arabic"

VIProductVersion "${VERSION}.0"
VIAddVersionKey /LANG=1033 "ProductName" "Laqta"
VIAddVersionKey /LANG=1033 "FileDescription" "Laqta Setup"
VIAddVersionKey /LANG=1033 "FileVersion" "${VERSION}"
VIAddVersionKey /LANG=1033 "LegalCopyright" "GPL-3.0-or-later"

!macro CloseRunning
  IfFileExists "$INSTDIR\Laqta.exe" 0 +3
  ExecWait '"$INSTDIR\Laqta.exe" --quit'
  Sleep 1000
!macroend

!macro RemoveProgram
  Delete "$INSTDIR\Laqta.exe"
  RMDir /r "$INSTDIR\java"
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\ffmpeg"
  RMDir /r "$INSTDIR\licenses"
!macroend

Section
!ifdef SMALL
  ; Brings only what changes between versions; Java and FFmpeg stay as they are.
  IfFileExists "$INSTDIR\java\bin\java.exe" +3
  SetErrorLevel 3
  Abort
  !insertmacro CloseRunning
  Delete "$INSTDIR\Laqta.exe"
  RMDir /r "$INSTDIR\app"
  SetOutPath "$INSTDIR\app"
  File /r "${WORK}/Laqta/app/*.*"
  SetOutPath "$INSTDIR"
  File "${WORK}/Laqta/Laqta.exe"
!else
  !insertmacro CloseRunning
  !insertmacro RemoveProgram
  SetOutPath "$INSTDIR"
  File /r "${WORK}/Laqta/*.*"
!endif
  ; Lets the program open faster. It works without this too.
  nsExec::Exec '"$INSTDIR\java\bin\java.exe" -Xshare:dump'
  Pop $0
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateShortcut "$SMPROGRAMS\Laqta.lnk" "$INSTDIR\Laqta.exe"
  CreateShortcut "$DESKTOP\Laqta.lnk" "$INSTDIR\Laqta.exe"
  WriteRegStr HKCU "${KEY}" "DisplayName" "Laqta"
  WriteRegStr HKCU "${KEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${KEY}" "DisplayIcon" "$INSTDIR\Laqta.exe"
  WriteRegStr HKCU "${KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegDWORD HKCU "${KEY}" "NoModify" 1
  WriteRegDWORD HKCU "${KEY}" "NoRepair" 1
  ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
  IntFmt $0 "0x%08X" $0
  WriteRegDWORD HKCU "${KEY}" "EstimatedSize" "$0"
SectionEnd

; "/S /restart" is how Laqta updates itself: no window, and it opens again at the end.
Function .onInstSuccess
  ${GetParameters} $0
  ClearErrors
  ${GetOptions} $0 "/restart" $1
  IfErrors +2
  Exec '"$INSTDIR\Laqta.exe" --updated'
FunctionEnd

; Videos, projects and settings stay.
Section "Uninstall"
  !insertmacro CloseRunning
  !insertmacro RemoveProgram
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\Laqta.lnk"
  Delete "$DESKTOP\Laqta.lnk"
  Delete "$LOCALAPPDATA\Laqta\start.jsa"
  DeleteRegKey HKCU "${KEY}"
SectionEnd
