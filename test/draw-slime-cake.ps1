$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$pixels = @'
................
.......BB.......
......BHLB......
......BHGB......
....OOBGDBOO....
...OHHOOBHHPO...
..OHPLPHPPLGDO..
.OHPPPPPPPGGDDO.
.OHPGPPGLGGDDDO.
.OBGGGGGGDDDDOO.
.OTOTOGDOGODRRO.
.OTWTTRRORWRTRO.
.OTTTWRTTTRRRSO.
..ORTTRSRRSROO..
...OOSSSSOOO....
................
'@ -split '\r?\n'

$palette = @{
    '.' = '00000000'
    'O' = 'FF263523'
    'B' = 'FF2F603D'
    'H' = 'FFE9FFD1'
    'L' = 'FFB4F184'
    'P' = 'FF9DE267'
    'G' = 'FF6BB74C'
    'D' = 'FF438747'
    'W' = 'FFFFDEA0'
    'T' = 'FFDCA55E'
    'R' = 'FFAF7444'
    'S' = 'FF76513A'
}

if ($pixels.Count -ne 16 -or @($pixels | Where-Object Length -ne 16).Count -ne 0) {
    throw 'Slime cake must be exactly 16 by 16 pixels.'
}

$asset = 'crystal-mod/src/main/resources/assets/gdynworld_crystal_test/textures/item/slime_cake.png'
foreach ($output in @(@{ Path = $asset; Scale = 1 }, @{ Path = 'slime-cake-preview.png'; Scale = 8 })) {
    $scale = $output.Scale
    $size = 16 * $scale
    $path = Join-Path $PSScriptRoot $output.Path
    [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($path)) | Out-Null
    $bitmap = [System.Drawing.Bitmap]::new($size, $size, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    try {
        for ($y = 0; $y -lt $size; $y++) {
            for ($x = 0; $x -lt $size; $x++) {
                $symbol = [string]$pixels[[int][Math]::Floor($y / $scale)][[int][Math]::Floor($x / $scale)]
                if (!$palette.ContainsKey($symbol)) {
                    throw "Unknown pixel symbol $symbol"
                }
                $argb = [Convert]::ToInt32($palette[$symbol], 16)
                $bitmap.SetPixel($x, $y, [System.Drawing.Color]::FromArgb($argb))
            }
        }
        $bitmap.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    } finally {
        $bitmap.Dispose()
    }
}
