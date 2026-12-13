# RBI Archive installer for Windows (PowerShell 5.1+).
#   irm https://rbi.etworks.xyz/install.ps1 | iex
# Installs the latest rbi.jar and the rbi.cmd launcher into %LOCALAPPDATA%\RBI\bin, checking every download
# against the release's SHA256SUMS, adds that folder to your user PATH, and registers the .rbicrate file type
# for your account (crate icon; double-click shows what's inside and asks before unpacking). No admin needed.
# Set $env:RBI_INSTALL to use another folder, or $env:RBI_NO_FILE_TYPE = '1' to skip the file type.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$repo = 'Edx-X11/rbi'
$dest = if ($env:RBI_INSTALL) { $env:RBI_INSTALL } else { Join-Path $env:LOCALAPPDATA 'RBI\bin' }
$base = if ($env:RBI_DOWNLOAD_BASE) { $env:RBI_DOWNLOAD_BASE } else { "https://github.com/$repo/releases/latest/download" }

Write-Host 'RBINDUSTRIES  ·  installing RBI Archive into ' -ForegroundColor DarkYellow -NoNewline
Write-Host $dest
$tmp = Join-Path ([IO.Path]::GetTempPath()) ("rbi-" + [Guid]::NewGuid())
New-Item -ItemType Directory -Path $tmp | Out-Null
try {
    Invoke-WebRequest "$base/SHA256SUMS" -OutFile "$tmp\SHA256SUMS" -UseBasicParsing
    $sums = @{}
    foreach ($line in Get-Content "$tmp\SHA256SUMS") {
        $parts = $line.Trim() -split '\s+', 2
        if ($parts.Count -eq 2) { $sums[$parts[1].TrimStart('*')] = $parts[0].ToLowerInvariant() }
    }
    function Get-Checked([string]$name) {
        Invoke-WebRequest "$base/$name" -OutFile "$tmp\$name" -UseBasicParsing
        if (-not $sums.ContainsKey($name)) { throw "$name isn't listed in SHA256SUMS. Nothing was installed." }
        $actual = (Get-FileHash "$tmp\$name" -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actual -ne $sums[$name]) { throw "Checksum mismatch for ${name}: the download was damaged or changed. Nothing was installed." }
    }
    Get-Checked 'rbi.jar'
    Get-Checked 'rbi.cmd'
    Get-Checked 'crate.ico'

    New-Item -ItemType Directory -Force -Path $dest | Out-Null
    foreach ($f in 'rbi.jar', 'rbi.cmd', 'crate.ico') { Move-Item -Force "$tmp\$f" (Join-Path $dest $f) }
} finally {
    Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue
}
Write-Host 'Installed rbi. Checksums OK.'

# ---------------------------------------------------------------- .rbicrate file type (this user only)
if (-not $env:RBI_NO_FILE_TYPE) {
    $classes = 'HKCU:\Software\Classes'
    $launcher = Join-Path $dest 'rbi.cmd'
    $icon = Join-Path $dest 'crate.ico'
    function Set-Default([string]$path, [string]$value) {
        New-Item -Path $path -Force | Out-Null
        Set-ItemProperty -Path $path -Name '(default)' -Value $value
    }
    # rbi is offered in "Open with"; it only becomes the default when nothing else is (the RBI Crate app keeps
    # double-clicks if it's installed)
    $current = (Get-Item -Path "$classes\.rbicrate" -ErrorAction SilentlyContinue)
    if (-not $current -or -not $current.GetValue('')) { Set-Default "$classes\.rbicrate" 'RBI.Crate' }
    New-Item -Path "$classes\.rbicrate\OpenWithProgids" -Force | Out-Null
    Set-ItemProperty -Path "$classes\.rbicrate\OpenWithProgids" -Name 'RBI.Crate' -Value ''
    Set-ItemProperty -Path "$classes\.rbicrate" -Name 'Content Type' -Value 'application/x-rbicrate'
    Set-ItemProperty -Path "$classes\.rbicrate" -Name 'PerceivedType' -Value 'compressed'
    Set-Default "$classes\RBI.Crate" 'RBI crate'
    Set-Default "$classes\RBI.Crate\DefaultIcon" "`"$icon`""
    Set-Default "$classes\RBI.Crate\shell" 'open'
    Set-Default "$classes\RBI.Crate\shell\open" 'Open with RBI'
    Set-Default "$classes\RBI.Crate\shell\open\command" "`"$launcher`" crate open `"%1`" --pause"
    Set-Default "$classes\RBI.Crate\shell\unpack" 'Unpack here'
    Set-Default "$classes\RBI.Crate\shell\unpack\command" "`"$launcher`" crate open `"%1`" --yes --pause"
    # Tell Explorer, so the crate icon shows up without signing out.
    Add-Type -Namespace RBI -Name Shell -MemberDefinition '[DllImport("shell32.dll")] public static extern void SHChangeNotify(int e, uint f, IntPtr a, IntPtr b);'
    [RBI.Shell]::SHChangeNotify(0x08000000, 0, [IntPtr]::Zero, [IntPtr]::Zero)
    Write-Host 'Registered .rbicrate files: double-click one to look inside and unpack it.'
}

$userPath = [Environment]::GetEnvironmentVariable('Path', 'User')
if (-not (($userPath -split ';') -contains $dest)) {
    [Environment]::SetEnvironmentVariable('Path', ($userPath.TrimEnd(';') + ';' + $dest).TrimStart(';'), 'User')
    Write-Host "Added $dest to your PATH. Open a new terminal, then run: rbi help"
} else {
    Write-Host 'Run: rbi help'
}
if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
    Write-Host 'Next: install Java 21 or newer:  winget install EclipseAdoptium.Temurin.21.JDK'
}
