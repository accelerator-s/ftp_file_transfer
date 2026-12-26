param(
    [string]$Arch = ""
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RootDir = Resolve-Path (Join-Path $ScriptDir "..")
Set-Location $RootDir

if (-not $Arch) {
    $procArch = $env:PROCESSOR_ARCHITECTURE.ToLowerInvariant()
    if ($procArch -eq "arm64") {
        $Arch = "arm64"
    } else {
        $Arch = "x64"
    }
}

[xml]$pom = Get-Content (Join-Path $RootDir "pom.xml") -Encoding UTF8
$AppVersion = $pom.project.version.Trim()
$Vendor = "accelerator-s"
$Modules = "java.base,java.desktop,java.logging,java.naming,java.prefs,java.sql,java.xml,jdk.charsets,jdk.crypto.ec,jdk.crypto.mscapi"

Write-Host "=== Building Maven project (version $AppVersion, arch $Arch) ==="
mvn -q -DskipTests package
if ($LASTEXITCODE -ne 0) { throw "mvn package failed" }

$BuildDir = Join-Path $RootDir "build"
$DistDir = Join-Path $BuildDir "dist"
$InputClient = Join-Path $BuildDir "input-client"
$InputServer = Join-Path $BuildDir "input-server"
$AppOut = Join-Path $BuildDir "app-image"
$ToolsDir = Join-Path $BuildDir "tools"

foreach ($d in @($InputClient, $InputServer, $AppOut)) {
    if (Test-Path $d) { Remove-Item -Recurse -Force $d }
}
New-Item -ItemType Directory -Force -Path $InputClient, $InputServer, $DistDir, $AppOut, $ToolsDir | Out-Null

Copy-Item "target\ftp_file_transfer.jar" $InputClient
Copy-Item "lib\*.jar" $InputClient

Copy-Item "target\ftp_file_transfer-server.jar" $InputServer
Copy-Item "lib\*.jar" $InputServer

# Locate 7z executable
$SevenZip = (Get-Command 7z.exe -ErrorAction SilentlyContinue).Source
if (-not $SevenZip -and (Test-Path "C:\Program Files\7-Zip\7z.exe")) {
    $SevenZip = "C:\Program Files\7-Zip\7z.exe"
}
if (-not $SevenZip) {
    throw "7z.exe not found. Please install 7-Zip."
}

# Fetch official 7-Zip LZMA SDK SFX module (7zSD.sfx) for single-file click-to-run portable exe
$SfxModule = Join-Path $ToolsDir "7zSD.sfx"
if (-not (Test-Path $SfxModule)) {
    $LzmaUrl = "https://github.com/ip7z/7zip/releases/download/26.06/lzma2606.7z"
    $LzmaArchive = Join-Path $ToolsDir "lzma2606.7z"
    $LzmaExtract = Join-Path $ToolsDir "lzma2606"
    Write-Host "=== Downloading 7-Zip LZMA SDK for 7zSD.sfx ==="
    Invoke-WebRequest -Uri $LzmaUrl -OutFile $LzmaArchive -UseBasicParsing
    if (Test-Path $LzmaExtract) { Remove-Item -Recurse -Force $LzmaExtract }
    & $SevenZip x $LzmaArchive "-o$LzmaExtract" -y | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Failed to extract LZMA SDK" }
    $FoundSfx = Get-ChildItem -Path $LzmaExtract -Recurse -Filter "7zSD.sfx" | Select-Object -First 1
    if (-not $FoundSfx) {
        $FoundSfx = Get-ChildItem -Path $LzmaExtract -Recurse -Filter "7zS2.sfx" | Select-Object -First 1
    }
    if (-not $FoundSfx) {
        throw "Could not locate 7zSD.sfx or 7zS2.sfx inside LZMA SDK"
    }
    Copy-Item $FoundSfx.FullName $SfxModule -Force
}

function Build-PortableExe {
    param(
        [string]$Role,
        [string]$InputDir,
        [string]$MainJar,
        [string]$MainClass,
        [string]$AppName,
        [string]$DisplayTitle,
        [string]$Description,
        [string]$IconPath,
        [string]$ArtifactName
    )

    Write-Host "=== Building Windows app-image for $Role ==="
    jpackage `
        --type app-image `
        --name $AppName `
        --app-version $AppVersion `
        --vendor $Vendor `
        --description $Description `
        --input $InputDir `
        --main-jar $MainJar `
        --main-class $MainClass `
        --icon $IconPath `
        --java-options "-Dftp.packaged=true" `
        --add-modules $Modules `
        --dest $AppOut
    if ($LASTEXITCODE -ne 0) { throw "jpackage failed for $Role" }

    $ImageDir = Join-Path $AppOut $AppName
    $ArchivePath = Join-Path $BuildDir "$AppName.7z"
    $CfgPath = Join-Path $BuildDir "$AppName-sfx.txt"
    $OutExe = Join-Path $DistDir $ArtifactName

    if (Test-Path $ArchivePath) { Remove-Item -Force $ArchivePath }
    if (Test-Path $OutExe) { Remove-Item -Force $OutExe }

    Write-Host "=== Compressing $Role app-image into portable SFX exe ==="
    & $SevenZip a -t7z -mx=5 -mmt=on $ArchivePath $ImageDir | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "7z compression failed for $Role" }

    $CfgContent = @(
        ";!@Install@!UTF-8!",
        "Title=`"$DisplayTitle`"",
        "Progress=`"yes`"",
        "RunProgram=`"$AppName\\$AppName.exe`"",
        ";!@InstallEnd@!"
    ) -join "`r`n"
    $CfgContent += "`r`n"
    [System.IO.File]::WriteAllBytes($CfgPath, [System.Text.UTF8Encoding]::new($false).GetBytes($CfgContent))

    # Concatenate 7zSD.sfx + UTF-8 config + .7z archive into a single click-to-run .exe
    $OutStream = [System.IO.File]::Create($OutExe)
    try {
        foreach ($part in @($SfxModule, $CfgPath, $ArchivePath)) {
            $InStream = [System.IO.File]::OpenRead($part)
            try {
                $InStream.CopyTo($OutStream)
            } finally {
                $InStream.Dispose()
            }
        }
    } finally {
        $OutStream.Dispose()
    }

    Write-Host "-> $OutExe"
}

Build-PortableExe `
    -Role "client" `
    -InputDir $InputClient `
    -MainJar "ftp_file_transfer.jar" `
    -MainClass "FTP.Client.ClientGUI" `
    -AppName "FTP-File-Transfer-Client" `
    -DisplayTitle "FTP File Transfer Client" `
    -Description "FTP/FTPS file transfer client with remote management and preview" `
    -IconPath (Join-Path $RootDir "packaging\icons\client.ico") `
    -ArtifactName "ftp-file-transfer-client-$AppVersion-windows-$Arch-portable.exe"

Build-PortableExe `
    -Role "server" `
    -InputDir $InputServer `
    -MainJar "ftp_file_transfer-server.jar" `
    -MainClass "FTP.Server.FtpServer" `
    -AppName "FTP-File-Transfer-Server" `
    -DisplayTitle "FTP File Transfer Server" `
    -Description "FTP/FTPS file transfer server with RBAC, TLS and security controls" `
    -IconPath (Join-Path $RootDir "packaging\icons\server.ico") `
    -ArtifactName "ftp-file-transfer-server-$AppVersion-windows-$Arch-portable.exe"

Write-Host "=== Done! Artifacts in $DistDir ==="
Get-ChildItem $DistDir | Format-Table Name, Length
