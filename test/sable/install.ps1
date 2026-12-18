$ErrorActionPreference = 'Stop'
$mods = Join-Path $PSScriptRoot '../../run/mods'
New-Item -ItemType Directory -Force -Path $mods | Out-Null
$name = 'sable-neoforge-1.21.1-2.0.6.jar'
$target = Join-Path $mods $name
$sha = '76D293CE751A01CB9C095A3659B0A41E03E005480BC9D76DFDC73EC7C2EABF7923740C7B077921D42616673C496CD5143569F2085DDCEBE174FD91D81E2A04B8'
$others = Get-ChildItem -LiteralPath $mods -File -Filter 'sable-neoforge-*.jar' | Where-Object Name -ne $name
if ($others) { throw "Another Sable version exists in $mods" }
if (!(Test-Path -LiteralPath $target)) {
    $temp = New-TemporaryFile
    try {
        Invoke-WebRequest -Uri "https://cdn.modrinth.com/data/T9PomCSv/versions/fg9dTRz9/$name" -OutFile $temp.FullName
        if ((Get-FileHash -LiteralPath $temp.FullName -Algorithm SHA512).Hash -ne $sha) { throw 'Sable checksum mismatch' }
        [IO.File]::Copy($temp.FullName, $target, $false)
    } finally {
        Remove-Item -LiteralPath $temp.FullName
    }
}
if ((Get-FileHash -LiteralPath $target -Algorithm SHA512).Hash -ne $sha) { throw "Unexpected file at $target" }
Write-Output "Verified $name"
