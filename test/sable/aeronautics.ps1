# Development only. Stage first for the isolated smoke tests, then opt in with -Install.
param([switch]$Install)
$ErrorActionPreference = 'Stop'
$cache = Join-Path $PSScriptRoot '../../build/aero-check'
$mods = Join-Path $PSScriptRoot '../../run/mods'
New-Item -ItemType Directory -Force -Path $cache | Out-Null
$releases = @(
    @{
        Path = 'LNytGWDc/versions/UjX6dr61/create-1.21.1-6.0.10.jar'
        Pattern = '^create-\d.*\.jar$'
        Hash = '11cc8fc049d2f67f6548c7abfada6b82a3adb5c7ca410a742de04bbca76e03862c518721b88d806f6e6d768a4d68531fdb903a85859b25d1484d550cc7bafd4b'
    }
    @{
        Path = 'oWaK0Q19/versions/demX2roU/create-aeronautics-bundled-1.21.1-1.3.3.jar'
        Pattern = '^(create-aeronautics|aeronautics|simulated|offroad)-.*\.jar$'
        Hash = 'e28026fd6447b997f2c9b81c1d939094cf26c5c8572c6194b65282106f17257729efaecec670d0f2c84c6d7b2160102b08abb4e5822cf0fc01a4f4c74e5640a8'
    }
)
foreach ($release in $releases) {
    $name = Split-Path $release.Path -Leaf
    $file = Join-Path $cache $name
    if (!(Test-Path -LiteralPath $file)) {
        $temp = New-TemporaryFile
        try {
            Invoke-WebRequest -Uri "https://cdn.modrinth.com/data/$($release.Path)" -OutFile $temp.FullName
            if ((Get-FileHash $temp.FullName -Algorithm SHA512).Hash -ne $release.Hash) { throw "Checksum mismatch $name" }
            [IO.File]::Copy($temp.FullName,$file,$false)
        } finally { Remove-Item -LiteralPath $temp.FullName }
    }
    if ((Get-FileHash $file -Algorithm SHA512).Hash -ne $release.Hash) { throw "Unexpected $file" }
    Write-Output "Verified $name"
    if ($Install -and (Test-Path $mods)) {
        foreach ($existing in Get-ChildItem -LiteralPath $mods -File) {
            if ($existing.Name -notmatch $release.Pattern) { continue }
            if ($existing.Name -ne $name -or (Get-FileHash $existing.FullName -Algorithm SHA512).Hash -ne $release.Hash) {
                throw "Conflicting mod $($existing.Name)"
            }
        }
    }
}
if ($Install) {
    & "$PSScriptRoot/install.ps1"
    foreach ($release in $releases) {
        $name = Split-Path $release.Path -Leaf
        $target = Join-Path $mods $name
        if (!(Test-Path $target)) { [IO.File]::Copy((Join-Path $cache $name),$target,$false) }
        if ((Get-FileHash $target -Algorithm SHA512).Hash -ne $release.Hash) { throw "Unexpected $target" }
        Write-Output "Installed $name"
    }
}
