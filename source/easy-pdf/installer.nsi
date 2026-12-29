Unicode true
!include MUI2.nsh
!include x64.nsh
Name "Easy PDF"
OutFile "dist\Easy PDF Setup.exe"
InstallDir "$LOCALAPPDATA\Programs\Easy PDF"
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetCompressorDictSize 64
!define MUI_ICON "res\icon.ico"
!define MUI_UNICON "res\icon.ico"
!define MUI_FINISHPAGE_RUN "$INSTDIR\Easy PDF.exe"
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"
VIProductVersion "0.4.0.0"
VIAddVersionKey "ProductName" "Easy PDF"
VIAddVersionKey "FileDescription" "Easy PDF Setup"
VIAddVersionKey "FileVersion" "0.4.0"
VIAddVersionKey "LegalCopyright" "GNU AGPL 3"
!define UN "Software\Microsoft\Windows\CurrentVersion\Uninstall\EasyPDF"
Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_OK "Easy PDF needs 64-bit Windows."
    Abort
  ${EndIf}
FunctionEnd
Section
  nsExec::Exec 'taskkill /IM "Easy PDF.exe" /F'
  Sleep 600
  SetOutPath "$INSTDIR"
  File /r "dist\Easy PDF-win32-x64\*.*"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateShortcut "$SMPROGRAMS\Easy PDF.lnk" "$INSTDIR\Easy PDF.exe"
  CreateShortcut "$DESKTOP\Easy PDF.lnk" "$INSTDIR\Easy PDF.exe"
  WriteRegStr HKCU "Software\Classes\EasyPDF.File" "" "PDF"
  WriteRegStr HKCU "Software\Classes\EasyPDF.File\DefaultIcon" "" "$INSTDIR\Easy PDF.exe,0"
  WriteRegStr HKCU "Software\Classes\EasyPDF.File\shell\open\command" "" '"$INSTDIR\Easy PDF.exe" "%1"'
  WriteRegNone HKCU "Software\Classes\.pdf\OpenWithProgids" "EasyPDF.File"
  WriteRegStr HKCU "Software\Classes\Applications\Easy PDF.exe\shell\open\command" "" '"$INSTDIR\Easy PDF.exe" "%1"'
  WriteRegStr HKCU "Software\EasyPDF\Capabilities" "ApplicationName" "Easy PDF"
  WriteRegStr HKCU "Software\EasyPDF\Capabilities" "ApplicationDescription" "Easy PDF"
  WriteRegStr HKCU "Software\EasyPDF\Capabilities\FileAssociations" ".pdf" "EasyPDF.File"
  WriteRegStr HKCU "Software\RegisteredApplications" "Easy PDF" "Software\EasyPDF\Capabilities"
  WriteRegStr HKCU "${UN}" "DisplayName" "Easy PDF"
  WriteRegStr HKCU "${UN}" "DisplayVersion" "0.4.0"
  WriteRegStr HKCU "${UN}" "DisplayIcon" "$INSTDIR\Easy PDF.exe"
  WriteRegStr HKCU "${UN}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  System::Call 'shell32::SHChangeNotify(i 0x08000000, i 0, i 0, i 0)'
SectionEnd
Section Uninstall
  nsExec::Exec 'taskkill /IM "Easy PDF.exe" /F'
  Sleep 600
  RMDir /r "$INSTDIR"
  Delete "$SMPROGRAMS\Easy PDF.lnk"
  Delete "$DESKTOP\Easy PDF.lnk"
  DeleteRegKey HKCU "Software\Classes\EasyPDF.File"
  DeleteRegKey HKCU "Software\Classes\Applications\Easy PDF.exe"
  DeleteRegValue HKCU "Software\Classes\.pdf\OpenWithProgids" "EasyPDF.File"
  DeleteRegKey HKCU "Software\EasyPDF"
  DeleteRegValue HKCU "Software\RegisteredApplications" "Easy PDF"
  DeleteRegKey HKCU "${UN}"
SectionEnd
