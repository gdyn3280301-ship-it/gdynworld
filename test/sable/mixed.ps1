# Client-side dev profiles only. Third-party jars never enter the mod or release zip.
param([switch]$Install)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../..").Path
$cache = New-Item -ItemType Directory -Force -Path "$root/build/mixed"
$files = @(
    @{Key='sodium'; Path='AANobbMI/versions/uMOpc5uV/sodium-neoforge-0.8.13+mc1.21.1.jar'; Hash='575D187B15328D7BDDD8A9B1BEE64333C22C14735F5780EC49EAC0CD5503C08D'},
    @{Key='iris-flywheel-compat'; Path='ndHYMY2K/versions/6ZQz5Ow2/iris-flywheel-compat-NeoForge-2.4.0.jar'; Hash='F5351CF9A838AE1624FCDA78A8734B52CFDE20DE824DB30E3F00DD00B9128EC8'},
    @{Key='iris-neoforge'; Path='YL57xq9U/versions/KduFYu4t/iris-neoforge-1.8.14-beta.1+mc1.21.1.jar'; Hash='60D5F8BF52F25E9986440F4A4270A6BD986D9CFF994510E1108AC1547063B314'}
)
$profiles = @("$root/run/mods","$root/creation-expansion/run/client/mods")
# Upstream 2.4.0 declares the AT at jar root but ships it under META-INF.
# Edit only the verified, unsigned development copy. Keep the download intact.
function New-IrisFlywheelDevCopy($source, $name) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $dir = New-Item -ItemType Directory -Force -Path "$cache/dev"
    $copy = Join-Path $dir.FullName $name
    [IO.File]::Copy($source,$copy,$true)
    $zip = [IO.Compression.ZipFile]::Open($copy,[IO.Compression.ZipArchiveMode]::Update)
    try {
        if (!$zip.GetEntry('META-INF/accesstransformer.cfg')) { throw 'Missing Iris Flywheel AT' }
        $entry = $zip.GetEntry('META-INF/neoforge.mods.toml')
        $stream = $entry.Open()
        try {
            $reader = [IO.StreamReader]::new($stream,[Text.Encoding]::UTF8,$true,1024,$true)
            try { $toml = $reader.ReadToEnd() } finally { $reader.Dispose() }
            $new = $toml.Replace('file="accesstransformer.cfg"','file="META-INF/accesstransformer.cfg"')
            if ($new -eq $toml) { throw 'Unexpected Iris Flywheel metadata' }
            $bytes = [Text.Encoding]::UTF8.GetBytes($new)
            $stream.SetLength(0)
            $stream.Position = 0
            $stream.Write($bytes,0,$bytes.Length)
        } finally { $stream.Dispose() }
    } finally { $zip.Dispose() }
    return $copy
}
foreach ($file in $files) {
    $name = Split-Path $file.Path -Leaf
    $path = Join-Path $cache.FullName $name
    if (!(Test-Path -LiteralPath $path)) {
        $url = 'https://cdn.modrinth.com/data/' + $file.Path.Replace('+','%2B')
        $temp = New-TemporaryFile
        try {
            Invoke-WebRequest -Uri $url -OutFile $temp.FullName
            if ((Get-FileHash -LiteralPath $temp.FullName).Hash -ne $file.Hash) {throw "Invalid download: $name"}
            [IO.File]::Copy($temp.FullName,$path)
        } finally { Remove-Item -LiteralPath $temp.FullName }
    }
    if ((Get-FileHash -LiteralPath $path).Hash -ne $file.Hash) {throw "Invalid cache: $name"}
    if ($Install) {
        $file.Source = $path
        if ($file.Key -eq 'iris-flywheel-compat') {
            $file.Source = New-IrisFlywheelDevCopy $path $name
        }
        $file.DevHash = (Get-FileHash -LiteralPath $file.Source).Hash
        foreach ($profile in $profiles) {
            if (!(Test-Path -LiteralPath $profile)) {continue}
            foreach ($mod in Get-ChildItem -LiteralPath $profile -File -Filter "$($file.Key)-*.jar") {
                if ($mod.Name -ne $name -or (Get-FileHash -LiteralPath $mod.FullName).Hash -notin @($file.Hash,$file.DevHash)) {
                    throw "Conflicting mod: $($mod.FullName)"
                }
            }
        }
    }
}
if (!$Install) {return}
& "$PSScriptRoot/aeronautics.ps1" -Install
foreach ($profile in $profiles) {
    New-Item -ItemType Directory -Force -Path $profile | Out-Null
    $sources = @($files | ForEach-Object { Get-Item -LiteralPath $_.Source })
    $sources += @(Get-ChildItem -LiteralPath "$root/run/mods" -File | Where-Object Name -Match '^(create-\d|create-aeronautics-bundled-|sable-neoforge-).*\.jar$')
    foreach ($source in $sources) {
        $dest = Join-Path $profile $source.Name
        if ($source.Directory.Name -eq 'dev' -and (Test-Path -LiteralPath $dest) -and
            (Get-FileHash -LiteralPath $dest).Hash -eq ($files | Where-Object Key -eq 'iris-flywheel-compat').Hash) {
            [IO.File]::Copy($source.FullName,$dest,$true)
        }
        if (!(Test-Path -LiteralPath $dest)) { [IO.File]::Copy($source.FullName,$dest) }
        if ((Get-FileHash -LiteralPath $dest).Hash -ne (Get-FileHash -LiteralPath $source.FullName).Hash) {
            throw "Mod differs: $dest"
        }
        Write-Output "Verified $dest"
    }
}
