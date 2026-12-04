$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$grid = @'
................
........O....H..
.......OHO..HWH.
......OHMMO..H..
.....OWHMMVO....
....OMWHMVDO....
...OMMHMMVDO....
...OMHMVVDDO..O.
.H.OMHMVVDVO.OHO
HWHOVMVVDDOOHMO.
.H.OVMVDDVOHVDO.
...OVDVDDOMVDO..
....OVDODOODO...
.....ODOODOO....
......OOOO......
................
'@ -split '\r?\n'

$palette = @{
    '.' = [System.Drawing.Color]::FromArgb(0, 0, 0, 0)
    'O' = [System.Drawing.Color]::FromArgb(255, 35, 23, 61)
    'D' = [System.Drawing.Color]::FromArgb(255, 65, 44, 113)
    'V' = [System.Drawing.Color]::FromArgb(255, 105, 69, 180)
    'M' = [System.Drawing.Color]::FromArgb(255, 155, 106, 235)
    'H' = [System.Drawing.Color]::FromArgb(255, 224, 168, 255)
    'W' = [System.Drawing.Color]::FromArgb(255, 255, 239, 255)
}

$size = 16
if ($grid.Count -ne $size) {
    throw 'Expected 16 rows.'
}

foreach ($scale in @(1, 8)) {
    $extent = $size * $scale
    $filename = if ($scale -eq 1) { 'crystal.png' } else { 'crystal-preview.png' }
    $path = Join-Path $PSScriptRoot $filename
    $bitmap = [System.Drawing.Bitmap]::new($extent, $extent, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    try {
        for ($y = 0; $y -lt $size; $y++) {
            if ($grid[$y].Length -ne $size) {
                throw "Row $y must be 16 pixels wide."
            }
            for ($x = 0; $x -lt $size; $x++) {
                $color = $palette[[string]$grid[$y][$x]]
                if ($null -eq $color) {
                    throw "Unknown palette character at ($x, $y)."
                }
                for ($dy = 0; $dy -lt $scale; $dy++) {
                    for ($dx = 0; $dx -lt $scale; $dx++) {
                        $bitmap.SetPixel($x * $scale + $dx, $y * $scale + $dy, $color)
                    }
                }
            }
        }
        $bitmap.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    } finally {
        $bitmap.Dispose()
    }

    $saved = [System.Drawing.Bitmap]::new($path)
    try {
        if ($saved.Width -ne $extent -or $saved.Height -ne $extent) {
            throw "Unexpected PNG dimensions in $filename."
        }
        for ($y = 0; $y -lt $extent; $y++) {
            $row = [int][Math]::Floor($y / $scale)
            for ($x = 0; $x -lt $extent; $x++) {
                $column = [int][Math]::Floor($x / $scale)
                $expected = $palette[[string]$grid[$row][$column]]
                if ($saved.GetPixel($x, $y).ToArgb() -ne $expected.ToArgb()) {
                    throw "Unexpected pixel at ($x, $y) in $filename."
                }
            }
        }
    } finally {
        $saved.Dispose()
    }
    Write-Output "Verified $filename ($extent x $extent)."
}
