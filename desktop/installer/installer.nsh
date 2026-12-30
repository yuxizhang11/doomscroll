; Firefox dauerhaft: Liegt die von Mozilla signierte Erweiterung bei (resources\firefox\doomscroll-blocker.xpi, siehe README),
; trägt der Installer sie in die Firefox-Richtlinie "Extensions\Install" ein (Werte 1, 2, ...; bestehende Einträge bleiben,
; der erste freie Name wird genommen). Installation für alle Benutzer schreibt nach HKLM, sonst nach HKCU. Schlüssel und Dateiname
; müssen zu POLICY_KEY und XPI_NAME in src/core/firefox-policy.js passen (Test). Beim Deinstallieren (nicht bei einem Update)
; verschwindet genau dieser Eintrag wieder.
!macro doomscrollPolicyAdd ROOT XPI
  Push $R0
  Push $R1
  StrCpy $R0 1
  ${DoWhile} $R0 < 50
    ClearErrors
    ReadRegStr $R1 ${ROOT} "SOFTWARE\Policies\Mozilla\Firefox\Extensions\Install" "$R0"
    ${If} $R1 == "${XPI}"
      ${Break}
    ${ElseIf} ${Errors}
      WriteRegStr ${ROOT} "SOFTWARE\Policies\Mozilla\Firefox\Extensions\Install" "$R0" "${XPI}"
      ${Break}
    ${EndIf}
    IntOp $R0 $R0 + 1
  ${Loop}
  Pop $R1
  Pop $R0
!macroend

!macro doomscrollPolicyRemove ROOT XPI
  Push $R0
  Push $R1
  StrCpy $R0 1
  ${DoWhile} $R0 < 50
    ClearErrors
    ReadRegStr $R1 ${ROOT} "SOFTWARE\Policies\Mozilla\Firefox\Extensions\Install" "$R0"
    ${If} $R1 == "${XPI}"
      DeleteRegValue ${ROOT} "SOFTWARE\Policies\Mozilla\Firefox\Extensions\Install" "$R0"
    ${EndIf}
    IntOp $R0 $R0 + 1
  ${Loop}
  Pop $R1
  Pop $R0
!macroend

; Private Fenster in Firefox: Die Richtlinie ExtensionSettings\<Gecko-ID>\private_browsing erlaubt die Erweiterung dort in jedem
; Profil, auch in neuen. Als Unterschlüssel bleiben Einträge für andere Erweiterungen stehen. Nichts wird geschrieben, wenn es
; ExtensionSettings schon in einer Form gibt, die unser Eintrag verdrängen würde:
; - Wert "ExtensionSettings" (JSON): Firefox vor 155 führt ihn nicht mit Unterschlüsseln zusammen.
; - HKLM ersetzt ExtensionSettings aus HKCU als Ganzes, die Registry ebenso die aus distribution\policies.json.
; shortcut: policies.json wird nur im Standardordner gesucht und sperrt auch ohne ExtensionSettings; bei Bedarf Inhalt und
; weitere Installationsorte prüfen.
!define DOOMSCROLL_FIREFOX "SOFTWARE\Policies\Mozilla\Firefox"
!define DOOMSCROLL_PRIVATE "${DOOMSCROLL_FIREFOX}\ExtensionSettings\doomscroll-blocker@doomscroll.local"

!macro doomscrollPrivateAdd ROOT
  Push $R0
  Push $R1
  Push $R2
  StrCpy $R2 0
  ; EnumRegValue statt ReadRegStr: Der Wert ist meist REG_MULTI_SZ, den ReadRegStr nicht liest.
  ${For} $R0 0 99
    EnumRegValue $R1 ${ROOT} "${DOOMSCROLL_FIREFOX}" $R0
    ${If} $R1 == "ExtensionSettings"
      StrCpy $R2 1
    ${EndIf}
    !if "${ROOT}" == "HKLM"
      EnumRegValue $R1 HKCU "${DOOMSCROLL_FIREFOX}" $R0
      ${If} $R1 == "ExtensionSettings"
        StrCpy $R2 1
      ${EndIf}
      EnumRegKey $R1 HKCU "${DOOMSCROLL_FIREFOX}" $R0
      ${If} $R1 == "ExtensionSettings"
        StrCpy $R2 1
      ${EndIf}
    !endif
  ${Next}
  ${If} ${FileExists} "$PROGRAMFILES64\Mozilla Firefox\distribution\policies.json"
    StrCpy $R2 1
  ${EndIf}
  ${If} $R2 == 0
    ; Einen vorhandenen Wert (z. B. vom Administrator auf 0 gesetzt) nicht überschreiben.
    ClearErrors
    ReadRegDWORD $R1 ${ROOT} "${DOOMSCROLL_PRIVATE}" "private_browsing"
    ${If} ${Errors}
      WriteRegDWORD ${ROOT} "${DOOMSCROLL_PRIVATE}" "private_browsing" 1
    ${EndIf}
  ${Else}
    ; Kam die fremde Richtlinie erst später dazu, weicht unser früherer Eintrag beim nächsten Setup.
    !insertmacro doomscrollPrivateRemove ${ROOT}
  ${EndIf}
  Pop $R2
  Pop $R1
  Pop $R0
!macroend

; Nur den eigenen Wert entfernen; die Schlüssel verschwinden nur, wenn sie danach leer sind.
!macro doomscrollPrivateRemove ROOT
  Push $R1
  ReadRegDWORD $R1 ${ROOT} "${DOOMSCROLL_PRIVATE}" "private_browsing"
  ${If} $R1 == 1
    DeleteRegValue ${ROOT} "${DOOMSCROLL_PRIVATE}" "private_browsing"
    ; /ifempty prüft nur auf Unterschlüssel, deshalb vorher auf fremde Werte prüfen.
    EnumRegValue $R1 ${ROOT} "${DOOMSCROLL_PRIVATE}" 0
    ${If} $R1 == ""
      DeleteRegKey /ifempty ${ROOT} "${DOOMSCROLL_PRIVATE}"
      EnumRegValue $R1 ${ROOT} "${DOOMSCROLL_FIREFOX}\ExtensionSettings" 0
      ${If} $R1 == ""
        DeleteRegKey /ifempty ${ROOT} "${DOOMSCROLL_FIREFOX}\ExtensionSettings"
      ${EndIf}
    ${EndIf}
  ${EndIf}
  Pop $R1
!macroend

!macro customInstall
  ${If} ${FileExists} "$INSTDIR\resources\firefox\doomscroll-blocker.xpi"
    SetRegView 64
    ${If} $installMode == "all"
      !insertmacro doomscrollPolicyAdd HKLM "$INSTDIR\resources\firefox\doomscroll-blocker.xpi"
      !insertmacro doomscrollPrivateAdd HKLM
    ${Else}
      !insertmacro doomscrollPolicyAdd HKCU "$INSTDIR\resources\firefox\doomscroll-blocker.xpi"
      !insertmacro doomscrollPrivateAdd HKCU
    ${EndIf}
  ${EndIf}
!macroend

; Beim Deinstallieren die Einträge der App unter HKCU entfernen: den Autostart (Name ist die AppUserModelID aus main.js,
; die Electron für den Run-Eintrag nutzt) und die Native-Messaging-Einträge der automatischen Kopplung (Host-Name wie
; HOST_NAME in src/core/native-messaging.js; andere Hosts unter denselben Schlüsseln bleiben stehen), dazu die Firefox-Richtlinien-Einträge.
; Bei einem Update (alte Fassung wird vor der neuen entfernt) bleiben alle stehen.
!macro customUnInstall
  ${ifNot} ${isUpdated}
    DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "com.yuxizhang.doomscroll.desktop"
    DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run" "com.yuxizhang.doomscroll.desktop"
    DeleteRegKey HKCU "Software\Google\Chrome\NativeMessagingHosts\de.doomscroll.desktop"
    DeleteRegKey HKCU "Software\Microsoft\Edge\NativeMessagingHosts\de.doomscroll.desktop"
    DeleteRegKey HKCU "Software\BraveSoftware\Brave-Browser\NativeMessagingHosts\de.doomscroll.desktop"
    DeleteRegKey HKCU "Software\Chromium\NativeMessagingHosts\de.doomscroll.desktop"
    DeleteRegKey HKCU "Software\Mozilla\NativeMessagingHosts\de.doomscroll.desktop"
    SetRegView 64
    !insertmacro doomscrollPolicyRemove HKLM "$INSTDIR\resources\firefox\doomscroll-blocker.xpi"
    !insertmacro doomscrollPolicyRemove HKCU "$INSTDIR\resources\firefox\doomscroll-blocker.xpi"
    !insertmacro doomscrollPrivateRemove HKLM
    !insertmacro doomscrollPrivateRemove HKCU
  ${endIf}
!macroend
