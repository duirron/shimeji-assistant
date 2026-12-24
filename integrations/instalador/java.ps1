# The Java runtime of the installer: Eclipse Temurin 21 JRE for 64-bit Windows, from Adoptium,
# checked against its SHA-256 and kept in %LOCALAPPDATA%\Shimeji-ee-build with that number next
# to it. When Adoptium does not answer, the newest copy kept there is used, checked the same way.
# Used by build.cmd: java.ps1 FOLDER
param( [Parameter( Mandatory )] [string] $Target )
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$cache = Join-Path $env:LOCALAPPDATA 'Shimeji-ee-build'
New-Item -ItemType Directory -Force $cache | Out-Null

function Test-Copy( $zip, $sum ) { (Get-FileHash $zip -Algorithm SHA256).Hash -eq $sum.Trim( ) }

$zip = $null
try {
    $info = (Invoke-RestMethod 'https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=x64&image_type=jre&os=windows&vendor=eclipse' -TimeoutSec 30)[0].binary.package
    $new = Join-Path $cache $info.name
    if (-not (Test-Path $new)) {
        Write-Host "Downloading $($info.name)"
        Invoke-WebRequest $info.link -OutFile "$new.part" -UseBasicParsing
        Move-Item "$new.part" $new
    }
    if (-not (Test-Copy $new $info.checksum)) {
        Remove-Item $new
        throw 'Java download does not match its SHA-256'
    }
    Set-Content "$new.sha256" $info.checksum -Encoding ASCII
    $zip = $new
} catch {
    Write-Host "Adoptium: $($_.Exception.Message)"
    $zip = Get-ChildItem $cache -Filter '*.zip' | Sort-Object LastWriteTime -Descending |
        Where-Object { (Test-Path "$($_.FullName).sha256") -and (Test-Copy $_.FullName (Get-Content "$($_.FullName).sha256" -Raw)) } |
        Select-Object -First 1 -ExpandProperty FullName
    if (-not $zip) { throw 'No checked copy of Java kept here either.' }
    Write-Host "Using the copy kept here: $(Split-Path $zip -Leaf)"
}

$tmp = Join-Path $cache 'unzip'
if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }
Expand-Archive $zip $tmp
Move-Item (Get-ChildItem $tmp -Directory | Select-Object -First 1).FullName $Target
Remove-Item -Recurse -Force $tmp
