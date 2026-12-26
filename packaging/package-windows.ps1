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
$Modules = "java.base,java.desktop,java.logging,java.naming,java.prefs,java.sql,java.sql.rowset,java.xml,jdk.charsets,jdk.crypto.ec,jdk.crypto.mscapi"

Write-Host "=== Building Maven project (version $AppVersion, arch $Arch) ==="
mvn -q -DskipTests package
if ($LASTEXITCODE -ne 0) { throw "mvn package failed" }

$BuildDir = Join-Path $RootDir "build"
$DistDir = Join-Path $BuildDir "dist"
$InputClient = Join-Path $BuildDir "input-client"
$InputServer = Join-Path $BuildDir "input-server"
$AppOut = Join-Path $BuildDir "app-image"

foreach ($d in @($InputClient, $InputServer, $AppOut)) {
    if (Test-Path $d) { Remove-Item -Recurse -Force $d }
}
New-Item -ItemType Directory -Force -Path $InputClient, $InputServer, $DistDir, $AppOut | Out-Null

Copy-Item "target\ftp_file_transfer.jar" $InputClient
Copy-Item "lib\*.jar" $InputClient

Copy-Item "target\ftp_file_transfer-server.jar" $InputServer
Copy-Item "lib\*.jar" $InputServer

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

function ConvertTo-JavaUnicodeEscape {
    param([string]$Text)
    $sb = New-Object System.Text.StringBuilder
    foreach ($ch in $Text.ToCharArray()) {
        $code = [int]$ch
        if ($code -gt 127) {
            [void]$sb.Append(('\u{0:x4}' -f $code))
        } elseif ($ch -eq '\') {
            [void]$sb.Append('\\')
        } else {
            [void]$sb.Append($ch)
        }
    }
    return $sb.ToString()
}

function Build-PortableZip {
    param(
        [string]$Role,
        [string]$InputDir,
        [string]$MainJar,
        [string]$MainClass,
        [string]$AppName,
        [string]$Description,
        [string]$IconPath,
        [string]$ArtifactName
    )

    # Override WinLauncher.template with ASCII \uXXXX escapes so Chinese
    # FileDescription stays intact even on CP1252/English Windows CI runners.
    $ResDir = Join-Path $BuildDir "res-$Role"
    if (Test-Path $ResDir) { Remove-Item -Recurse -Force $ResDir }
    New-Item -ItemType Directory -Force -Path $ResDir | Out-Null
    $escapedDesc = ConvertTo-JavaUnicodeEscape $Description
    $launcherProps = @"
FIXEDFILEINFO_FileVersion=FIXEDFILEINFO_FILE_VERSION
FIXEDFILEINFO_ProductVersion=FIXEDFILEINFO_FILE_VERSION
CompanyName=COMPANY_NAME
FileDescription=$escapedDesc
FileVersion=FILE_VERSION
InternalName=INTERNAL_NAME
LegalCopyright=LEGAL_COPYRIGHT
OriginalFilename=ORIGINAL_FILENAME
ProductName=PRODUCT_NAME
ProductVersion=FILE_VERSION
"@
    [System.IO.File]::WriteAllText(
        (Join-Path $ResDir "$AppName.properties"),
        $launcherProps,
        (New-Object System.Text.UTF8Encoding($false))
    )

    Write-Host "=== Building Windows app-image for $Role ==="
    jpackage `
        --type app-image `
        --name $AppName `
        --app-version $AppVersion `
        --vendor $Vendor `
        --description $AppName `
        --resource-dir $ResDir `
        --input $InputDir `
        --main-jar $MainJar `
        --main-class $MainClass `
        --icon $IconPath `
        --java-options "-Dftp.packaged=true" `
        --add-modules $Modules `
        --dest $AppOut
    if ($LASTEXITCODE -ne 0) { throw "jpackage failed for $Role" }

    $ImageDir = Join-Path $AppOut $AppName
    $OutZip = Join-Path $DistDir $ArtifactName

    if (Test-Path $OutZip) { Remove-Item -Force $OutZip }

    Write-Host "=== Archiving $Role app-image into portable ZIP ==="
    [System.IO.Compression.ZipFile]::CreateFromDirectory(
        $ImageDir,
        $OutZip,
        [System.IO.Compression.CompressionLevel]::Optimal,
        $true
    )

    Write-Host "-> $OutZip"
}

Build-PortableZip `
    -Role "client" `
    -InputDir $InputClient `
    -MainJar "ftp_file_transfer.jar" `
    -MainClass "FTP.Client.ClientGUI" `
    -AppName "FTPClient" `
    -Description "用于浏览、上传和下载文件的 FTP/FTPS 客户端" `
    -IconPath (Join-Path $RootDir "packaging\icons\client.ico") `
    -ArtifactName "ftp-file-transfer-client-$AppVersion-windows-$Arch-portable.zip"

Build-PortableZip `
    -Role "server" `
    -InputDir $InputServer `
    -MainJar "ftp_file_transfer-server.jar" `
    -MainClass "FTP.Server.FtpServer" `
    -AppName "FTPServer" `
    -Description "支持权限控制与 FTPS 加密的 FTP 服务端" `
    -IconPath (Join-Path $RootDir "packaging\icons\server.ico") `
    -ArtifactName "ftp-file-transfer-server-$AppVersion-windows-$Arch-portable.zip"

Write-Host "=== Done! Artifacts in $DistDir ==="
Get-ChildItem $DistDir | Format-Table Name, Length
