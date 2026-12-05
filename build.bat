@echo off
rem Gera o APK do Phonon PT para Android.
rem Tudo o que acontece fica gravado em build.log (e os erros em build-erros.txt).
rem Requisitos (todos gratuitos):
rem   - Android Studio (com NDK e CMake pelo SDK Manager)
rem   - Git para Windows
rem   - Rust (rustup)
rem   - Visual Studio Build Tools com C++ (opcional: sem ele usa o Rust GNU)
setlocal
cd /d "%~dp0"
rem Se foi aberto por um programa de 32 bits, reabre no Prompt de 64 bits
if defined PROCESSOR_ARCHITEW6432 if exist "%SystemRoot%\Sysnative\cmd.exe" (
	"%SystemRoot%\Sysnative\cmd.exe" /c ""%~f0" %*"
	exit /b
)
if not exist "%~dp0app\build.gradle.kts" (
	echo.
	echo ERRO: este build.bat esta fora da pasta do projeto:
	echo   %~dp0
	echo Ele precisa ficar dentro da pasta PhononPT-Android, junto com a pasta app
	echo e o arquivo build_native.sh. Mova-o para la e rode de novo.
	pause
	exit /b 1
)
if /i "%~1"=="__log" goto :principal

rem ================================================================
rem  Parte visivel: roda o build gravando tudo no relatorio
rem ================================================================
echo ===========================================================
echo  Phonon PT para Android - gerando o APK
echo  A primeira vez pode levar de 10 a 40 minutos.
echo  Tudo sera gravado no relatorio build.log, nesta pasta.
echo ===========================================================
echo.
call "%~f0" __log > build.log 2>&1
set "RC=%errorlevel%"
echo.
if "%RC%"=="0" (
	echo ===========================================================
	echo  SUCESSO! APKs gerados na pasta "saida":
	dir /b saida\*.apk
	echo  Use o arquivo "universal" se nao souber qual escolher.
	echo ===========================================================
	if exist build-erros.txt del build-erros.txt
	pause
	exit /b 0
)

rem Junta as linhas de erro num arquivo curto, facil de mandar
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
	"$m = Select-String -Path 'build.log' -Pattern '(^|\s)error(\[|:)|ERRO|FAILURE|What went wrong|failed to|not found|nao encontrad' -Context 0,4 | Select-Object -First 25;" ^
	"$out = @('Relatorio de erros do build - ' + (Get-Date)); $out += '';" ^
	"foreach ($x in $m) { $out += ('Linha ' + $x.LineNumber + ': ' + $x.Line); $out += $x.Context.PostContext; $out += '' };" ^
	"$out += '--- Ultimas 40 linhas do build.log ---'; $out += (Get-Content 'build.log' -Tail 40);" ^
	"$out | Set-Content -Encoding UTF8 'build-erros.txt'"
echo ===========================================================
echo  O BUILD FALHOU.
echo.
echo  Relatorio completo:  build.log
echo  Resumo dos erros:    build-erros.txt
echo.
echo  Mande o arquivo build-erros.txt (ou o build.log) no chat.
echo ===========================================================
echo.
echo Primeiras linhas de erro encontradas:
echo.
powershell -NoProfile -Command "Get-Content 'build-erros.txt' -TotalCount 30"
echo.
pause
exit /b 1


rem ================================================================
rem  Parte gravada no relatorio
rem ================================================================
:principal
set "CARGO_TERM_COLOR=never"
set "CARGO_TERM_PROGRESS_WHEN=never"
set "TERM=dumb"

call :etapa "[1/6] Verificando o ambiente"
echo Data: %date% %time%
ver
echo Arquitetura: %PROCESSOR_ARCHITECTURE%
echo Pasta: %CD%
echo Usuario: %USERNAME%

rem Rust instalado pelo winget pode nao estar no PATH desta janela ainda
if exist "%USERPROFILE%\.cargo\bin\rustup.exe" set "PATH=%USERPROFILE%\.cargo\bin;%PATH%"
if defined CARGO_HOME if exist "%CARGO_HOME%\bin\rustup.exe" set "PATH=%CARGO_HOME%\bin;%PATH%"

echo.
echo --- Programas encontrados no PATH ---
for %%T in (git bash cargo rustup rustc link cl java) do (
	echo [%%T]
	where %%T 2>&1
)
echo.
echo --- Rust ---
rustup --version 2>&1
rustup show 2>&1
rustc -vV 2>&1
echo.
echo --- Visual Studio (parte de C++ usada pelo Rust) ---
set "VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe"
set "VSPATH="
if exist "%VSWHERE%" for /f "usebackq delims=" %%I in (`"%VSWHERE%" -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath`) do set "VSPATH=%%I"
if exist "%VSWHERE%" "%VSWHERE%" -products * -format text 2>&1 | findstr /i "displayName installationPath installationVersion"
echo vswhere: %VSWHERE%
if not exist "%VSWHERE%" echo vswhere NAO existe: o Visual Studio Installer nao esta instalado.
if exist "%VSWHERE%" "%VSWHERE%" -all -products * -format text 2>&1 | findstr /i "displayName installationPath isComplete state"
if not defined VSPATH goto :rustgnu
set "VCVARS=%VSPATH%\VC\Auxiliary\Build\vcvars64.bat"
if not exist "%VCVARS%" goto :rustgnu
echo C++ do Visual Studio encontrado. Ativando: %VCVARS%
call "%VCVARS%"
set "MSVCLINK="
for /f "delims=" %%L in ('where link.exe 2^>nul ^| findstr /i /l /c:"MSVC"') do if not defined MSVCLINK set "MSVCLINK=%%L"
if not defined MSVCLINK goto :rustgnu
set "CARGO_TARGET_X86_64_PC_WINDOWS_MSVC_LINKER=%MSVCLINK%"
echo Linker da Microsoft: %MSVCLINK%
goto :vs_ok

:rustgnu
rem Sem o C++ do Visual Studio: usa a versao "GNU" do Rust, que traz o proprio
rem linker e nao precisa do Visual Studio. Vale so para este build.
call :aviso "C++ do Visual Studio nao encontrado: usando o Rust GNU, que nao precisa dele."
rustup toolchain install stable-x86_64-pc-windows-gnu --profile minimal
if errorlevel 1 (
	call :aviso "ERRO: nao consegui instalar o Rust GNU. Verifique a internet."
	goto :erro
)
set "RUSTUP_TOOLCHAIN=stable-x86_64-pc-windows-gnu"
rustc -vV
:vs_ok

call :etapa "[2/6] Procurando o Android SDK e o NDK"
set "SDK="
if exist local.properties for /f "usebackq tokens=1,* delims==" %%A in ("local.properties") do if /i "%%A"=="sdk.dir" set "SDK=%%B"
if defined SDK set "SDK=%SDK:/=\%"
if defined SDK call :ehsdk "%SDK%" || set "SDK="
if not defined SDK if defined ANDROID_HOME call :ehsdk "%ANDROID_HOME%" && set "SDK=%ANDROID_HOME%"
if not defined SDK if defined ANDROID_SDK_ROOT call :ehsdk "%ANDROID_SDK_ROOT%" && set "SDK=%ANDROID_SDK_ROOT%"
for %%P in ("%LOCALAPPDATA%\Android\Sdk" "%USERPROFILE%\AppData\Local\Android\Sdk" "C:\Android\Sdk" "D:\Android\Sdk" "%ProgramFiles%\Android\Sdk") do (
	if not defined SDK call :ehsdk "%%~P" && set "SDK=%%~P"
)
if not defined SDK (
	echo. >con
	echo Nao encontrei o Android SDK automaticamente. >con
	echo No Android Studio, abra More Actions, SDK Manager e copie o caminho >con
	echo do campo "Android SDK Location", no topo da janela. >con
	echo. >con
	<con set /p "SDK=Cole aqui o caminho do SDK e tecle Enter: " >con
)
if defined SDK set "SDK=%SDK:"=%"
if not defined SDK goto :semsdk
call :ehsdk "%SDK%" || goto :semsdk
set "ANDROID_HOME=%SDK%"

if defined ANDROID_NDK_HOME if not exist "%ANDROID_NDK_HOME%\build" set "ANDROID_NDK_HOME="
if not defined ANDROID_NDK_HOME (
	for /d %%D in ("%ANDROID_HOME%\ndk\*") do if exist "%%D\build" set "ANDROID_NDK_HOME=%%D"
)
if not defined ANDROID_NDK_HOME if exist "%ANDROID_HOME%\ndk-bundle\build" set "ANDROID_NDK_HOME=%ANDROID_HOME%\ndk-bundle"
echo SDK: %ANDROID_HOME%
echo Pastas do SDK:
dir /b "%ANDROID_HOME%"
echo Versoes de NDK instaladas:
dir /b "%ANDROID_HOME%\ndk" 2>&1
if not defined ANDROID_NDK_HOME (
	call :aviso "ERRO: SDK encontrado em %ANDROID_HOME%, mas falta o NDK."
	call :aviso "Instale o NDK pelo SDK Manager ou coloque o NDK r27c em %ANDROID_HOME%\ndk\27.2.12479018"
	goto :erro
)
echo NDK: %ANDROID_NDK_HOME%
echo sdk.dir=%ANDROID_HOME:\=/%> local.properties

if not defined JAVA_HOME if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
if not defined JAVA_HOME if exist "%ProgramW6432%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramW6432%\Android\Android Studio\jbr"
echo JAVA_HOME: %JAVA_HOME%
if defined JAVA_HOME "%JAVA_HOME%\bin\java.exe" -version 2>&1

call :etapa "[3/6] Procurando o Git Bash e o Rust"
set "BASH="
for %%P in ("%ProgramFiles%\Git" "%ProgramW6432%\Git" "%LOCALAPPDATA%\Programs\Git" "%USERPROFILE%\scoop\apps\git\current" "C:\Git") do (
	if not defined BASH if exist "%%~P\bin\bash.exe" set "BASH=%%~P\bin\bash.exe"
)
if not defined BASH for /f "delims=" %%G in ('where git.exe 2^>nul') do (
	if not defined BASH if exist "%%~dpG..\bin\bash.exe" set "BASH=%%~dpG..\bin\bash.exe"
	if not defined BASH if exist "%%~dpG..\..\bin\bash.exe" set "BASH=%%~dpG..\..\bin\bash.exe"
)
if not defined BASH (
	call :aviso "ERRO: Git para Windows nao encontrado. Instale com: winget install --id Git.Git -e"
	goto :erro
)
echo Git Bash: %BASH%
where rustup >nul 2>nul || (
	call :aviso "ERRO: rustup nao encontrado. Instale com: winget install Rustlang.Rustup"
	goto :erro
)
echo Rust OK.

call :etapa "[4/6] Compilando a biblioteca do Phonon (a parte mais demorada)"
if exist "app\src\main\jniLibs\arm64-v8a\libptts_ffi.so" if exist "app\src\main\cpp\ptts.h" (
	echo Bibliotecas do Phonon ja compiladas. Apague app\src\main\jniLibs para recompilar.
	goto :libs_ok
)
"%BASH%" -lc "export ANDROID_NDK_HOME='%ANDROID_NDK_HOME:\=/%'; export CARGO_TERM_COLOR=never CARGO_TERM_PROGRESS_WHEN=never TERM=dumb; ./build_native.sh"
if errorlevel 1 (
	call :aviso "ERRO na compilacao da biblioteca do Phonon. Veja as linhas com error acima, no build.log."
	goto :erro
)
:libs_ok

call :etapa "[5/6] Copiando o modelo em portugues"
set "ASSETS=app\src\main\assets\model"
if exist "%ASSETS%\config.json" (
	echo Modelo ja esta no projeto.
	goto :modelo_ok
)
set "MODELO="
if exist "..\phononPT\addon\synthDrivers\phononPT\model\config.json" set "MODELO=..\phononPT\addon\synthDrivers\phononPT\model"
if not defined MODELO if exist "%APPDATA%\nvda\addons\phononPT\synthDrivers\phononPT\model\config.json" set "MODELO=%APPDATA%\nvda\addons\phononPT\synthDrivers\phononPT\model"
if not defined MODELO (
	call :aviso "ERRO: nao encontrei o modelo do Phonon. Copie a pasta model do add-on do NVDA para %ASSETS%"
	goto :erro
)
echo Copiando de %MODELO%
robocopy "%MODELO%" "%ASSETS%" /E /XD .cache __pycache__ /NFL /NDL /NJH /NJS
if not exist "%ASSETS%\config.json" (
	call :aviso "ERRO: a copia do modelo falhou."
	goto :erro
)
dir "%ASSETS%"
:modelo_ok
rem Arquivos do modelo que o Android nao usa (deixam o APK menor)
for %%F in (model.q4k.gguf tokenizer.5.0.0.json chat_template.jinja .gitattributes README.md) do if exist "%ASSETS%\%%F" del /q "%ASSETS%\%%F"

rem Nomes de emojis em portugues da versao mais recente do Unicode (CLDR).
rem Se nao houver internet, o app usa a lista que ja vem no codigo.
set "UNI=app\src\main\assets\unicode"
if not exist "%UNI%" mkdir "%UNI%"
echo Baixando os nomes de emojis do Unicode CLDR...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $b='https://raw.githubusercontent.com/unicode-org/cldr/main/common'; foreach($p in @(@('annotations','annotations-pt.xml'),@('annotationsDerived','annotationsDerived-pt.xml'))){ try { $t=Join-Path '%UNI%' ($p[1]+'.new'); Invoke-WebRequest -UseBasicParsing -Uri ($b+'/'+$p[0]+'/pt.xml') -OutFile $t -TimeoutSec 60; if((Get-Item $t).Length -gt 20000 -and (Select-String -Path $t -Pattern 'type=.tts.' -Quiet)){ Move-Item -Force $t (Join-Path '%UNI%' $p[1]); Write-Host ('OK: '+$p[1]) } else { Remove-Item $t -Force; Write-Host ('arquivo invalido: '+$p[1]) } } catch { Write-Host ('sem internet para '+$p[1]+', usando a lista interna') } }"
if exist "%UNI%\*.new" del /q "%UNI%\*.new"

call :etapa "[6/6] Gerando o APK (Gradle)"
rem O Gradle deste projeto precisa do Java 17 ou 21 (o Java 25 do Android Studio
rem ainda nao e aceito). Procura um; se nao houver, instala o Java 21 pelo winget.
call :acharjdk
if not defined JDK (
	call :aviso "Java 21 nao encontrado. Instalando pelo winget (pode pedir permissao de administrador)..."
	winget install --id Microsoft.OpenJDK.21 -e --silent --accept-package-agreements --accept-source-agreements
	call :acharjdk
)
if not defined JDK (
	call :aviso "ERRO: nao consegui instalar o Java 21. Rode: winget install Microsoft.OpenJDK.21 e tente de novo."
	goto :erro
)
set "JAVA_HOME=%JDK%"
set "PATH=%JDK%\bin;%PATH%"
echo Java usado pelo Gradle: %JAVA_HOME%
"%JAVA_HOME%\bin\java.exe" -version 2>&1

rem Versao do NDK instalado (o projeto usa a que voce tiver)
set "NDKVER="
for /f "tokens=2 delims==" %%R in ('findstr /b /c:"Pkg.Revision" "%ANDROID_NDK_HOME%\source.properties"') do set "NDKVER=%%R"
if defined NDKVER set "NDKVER=%NDKVER: =%"
echo Versao do NDK: %NDKVER%

rem CMake do SDK (usado para compilar a parte em C do app)
set "SDKMANAGER="
for /d %%D in ("%ANDROID_HOME%\cmdline-tools\*") do if exist "%%~D\bin\sdkmanager.bat" set "SDKMANAGER=%%~D\bin\sdkmanager.bat"
if exist "%ANDROID_HOME%\cmdline-tools\latest\bin\sdkmanager.bat" set "SDKMANAGER=%ANDROID_HOME%\cmdline-tools\latest\bin\sdkmanager.bat"
if not exist "%ANDROID_HOME%\cmake\3.22.1\bin\cmake.exe" (
	call :aviso "Instalando o CMake 3.22.1 do Android SDK..."
	if defined SDKMANAGER (
		echo y| call "%SDKMANAGER%" --install "cmake;3.22.1"
	) else (
		echo sdkmanager nao encontrado; o Gradle vai tentar baixar o CMake sozinho.
	)
)

call gradlew.bat assembleRelease --console=plain "-Pphonon.ndk=%NDKVER%"
if errorlevel 1 (
	call :aviso "ERRO no Gradle. Procure por What went wrong no build.log."
	goto :erro
)
rem Limpa a pasta de saida (evita misturar APK novo com antigo)
if exist saida rmdir /s /q saida
mkdir saida
copy /y app\build\outputs\apk\release\*.apk saida\
call :verificarapk
echo BUILD CONCLUIDO COM SUCESSO.
exit /b 0

:semsdk
call :aviso "ERRO: a pasta informada nao e um Android SDK: %SDK%"
goto :erro

:erro
echo.
echo ===== BUILD FALHOU =====
exit /b 1

rem ---- sub-rotinas ----

rem Confere cada APK: tamanho, assinatura e alinhamento (motivos de "App nao instalado")
:verificarapk
echo.
echo ===== VERIFICACAO DOS APKs =====
set "BT="
for /d %%D in ("%ANDROID_HOME%\build-tools\*") do if exist "%%~D\apksigner.bat" set "BT=%%~D"
echo build-tools: %BT%
for %%A in (saida\*.apk) do (
	echo.
	echo --- %%~nxA  tamanho: %%~zA bytes
	if defined BT (
		call "%BT%\apksigner.bat" verify --print-certs "%%A"
		if errorlevel 1 echo PROBLEMA: assinatura invalida em %%~nxA
		"%BT%\zipalign.exe" -c -P 16 4 "%%A" >nul 2>&1 && echo alinhamento OK || echo PROBLEMA: alinhamento invalido em %%~nxA
		"%BT%\aapt.exe" dump badging "%%A" 2>&1 | findstr /b /c:"package:" /c:"native-code" /c:"sdkVersion" /c:"targetSdkVersion"
	)
)
echo ===== FIM DA VERIFICACAO =====
exit /b 0

rem Mostra a etapa na tela e grava no relatorio
:etapa
echo.
echo ============================================================
echo %~1
echo ============================================================
echo %~1 >con
exit /b 0

rem Mensagem importante: vai para a tela e para o relatorio
:aviso
echo %~1
echo %~1 >con
exit /b 0

rem Procura um Java 21 ou 17 instalado
:acharjdk
set "JDK="
for %%V in (21 17) do for /d %%D in ("%ProgramW6432%\Microsoft\jdk-%%V*" "%ProgramW6432%\Eclipse Adoptium\jdk-%%V*" "%ProgramW6432%\Zulu\zulu-%%V*" "%ProgramW6432%\Java\jdk-%%V*" "%ProgramW6432%\Amazon Corretto\jdk%%V*") do if not defined JDK if exist "%%~D\bin\java.exe" set "JDK=%%~D"
exit /b 0

rem Verifica se a pasta parece um Android SDK
:ehsdk
if exist "%~1\platform-tools" exit /b 0
if exist "%~1\platforms" exit /b 0
if exist "%~1\build-tools" exit /b 0
exit /b 1
