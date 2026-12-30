Unicode true
!include MUI2.nsh
!include x64.nsh
Name "Easy Print"
OutFile "dist\Easy Print Setup.exe"
InstallDir "$LOCALAPPDATA\Programs\Easy Print"
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetCompressorDictSize 64
!define MUI_ICON "res\icon.ico"
!define MUI_UNICON "res\icon.ico"
!define MUI_FINISHPAGE_RUN "$INSTDIR\Easy Print.exe"
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"
VIProductVersion "2.0.2.0"
VIAddVersionKey "ProductName" "Easy Print"
VIAddVersionKey "FileDescription" "Easy Print Setup"
VIAddVersionKey "FileVersion" "2.0.2"
VIAddVersionKey "LegalCopyright" "GNU AGPL 3"
!define UN "Software\Microsoft\Windows\CurrentVersion\Uninstall\EasyPDF"
Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_OK "Easy Print needs 64-bit Windows."
    Abort
  ${EndIf}
FunctionEnd
Section
  nsExec::Exec 'taskkill /IM "Easy Print.exe" /F'
  nsExec::Exec 'taskkill /IM "Easy PDF.exe" /F'
  Sleep 800
  ; the app was called Easy PDF before: take the old copy away, keep its settings
  SetOutPath "$TEMP"
  RMDir /r "$LOCALAPPDATA\Programs\Easy PDF"
  Delete "$SMPROGRAMS\Easy PDF.lnk"
  Delete "$DESKTOP\Easy PDF.lnk"
  DeleteRegKey HKCU "Software\Classes\Applications\Easy PDF.exe"
  DeleteRegValue HKCU "Software\RegisteredApplications" "Easy PDF"
  SetOutPath "$INSTDIR"
  File /r "dist\Easy Print-win32-x64\*.*"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateShortcut "$SMPROGRAMS\Easy Print.lnk" "$INSTDIR\Easy Print.exe"
  CreateShortcut "$DESKTOP\Easy Print.lnk" "$INSTDIR\Easy Print.exe"
  WriteRegStr HKCU "Software\Classes\EasyPDF.File" "" "PDF"
  WriteRegStr HKCU "Software\Classes\EasyPDF.File\DefaultIcon" "" "$INSTDIR\resources\pdf.ico"
  WriteRegStr HKCU "Software\Classes\Applications\Easy Print.exe\DefaultIcon" "" "$INSTDIR\resources\pdf.ico"
  WriteRegStr HKCU "Software\Classes\EasyPDF.File\shell\open\command" "" '"$INSTDIR\Easy Print.exe" "%1"'
  WriteRegNone HKCU "Software\Classes\.pdf\OpenWithProgids" "EasyPDF.File"
  WriteRegStr HKCU "Software\Classes\Applications\Easy Print.exe\shell\open\command" "" '"$INSTDIR\Easy Print.exe" "%1"'
  WriteRegStr HKCU "Software\EasyPDF\Capabilities" "ApplicationName" "Easy Print"
  WriteRegStr HKCU "Software\EasyPDF\Capabilities" "ApplicationDescription" "Easy Print"
  WriteRegStr HKCU "Software\EasyPDF\Capabilities\FileAssociations" ".pdf" "EasyPDF.File"
  WriteRegStr HKCU "Software\RegisteredApplications" "Easy Print" "Software\EasyPDF\Capabilities"
  WriteRegStr HKCU "${UN}" "DisplayName" "Easy Print"
  WriteRegStr HKCU "${UN}" "DisplayVersion" "2.0.2"
  WriteRegStr HKCU "${UN}" "DisplayIcon" "$INSTDIR\Easy Print.exe"
  WriteRegStr HKCU "${UN}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  System::Call 'shell32::SHChangeNotify(i 0x08000000, i 0, i 0, i 0)'
SectionEnd
Section Uninstall
  nsExec::Exec 'taskkill /IM "Easy Print.exe" /F'
  Sleep 600
  RMDir /r "$INSTDIR"
  Delete "$SMPROGRAMS\Easy Print.lnk"
  Delete "$DESKTOP\Easy Print.lnk"
  DeleteRegKey HKCU "Software\Classes\EasyPDF.File"
  DeleteRegKey HKCU "Software\Classes\Applications\Easy Print.exe"
  DeleteRegValue HKCU "Software\Classes\.pdf\OpenWithProgids" "EasyPDF.File"
  DeleteRegKey HKCU "Software\EasyPDF"
  DeleteRegValue HKCU "Software\RegisteredApplications" "Easy Print"
  DeleteRegKey HKCU "${UN}"
SectionEnd
