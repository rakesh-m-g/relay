param([string]$OutPng, [string]$OutIco)
# Draws Relay's logo with GDI+ on a 108-unit grid, matching the Android icon:
# a Relay-green circle with a black play button and a curved line beside it.
Add-Type -AssemblyName System.Drawing

function Draw-Logo([int]$size) {
    $bmp = New-Object System.Drawing.Bitmap $size, $size
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = 'AntiAlias'
    $g.PixelOffsetMode = 'HighQuality'
    $g.Clear([System.Drawing.Color]::Transparent)
    $k = $size / 108.0
    $g.ScaleTransform($k, $k)

    $green = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(255, 0x1E, 0xD7, 0x60))
    $g.FillEllipse($green, 3, 3, 102, 102)

    $black = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::Black)
    $g.FillPolygon($black, @((New-Object System.Drawing.PointF 41.3, 30.4), (New-Object System.Drawing.PointF 80.2, 54), (New-Object System.Drawing.PointF 41.3, 77.6)))

    # The curved line: a quadratic curve, drawn as the equivalent cubic for GDI+.
    $pen = New-Object System.Drawing.Pen ([System.Drawing.Color]::Black), 3.8
    $pen.StartCap = 'Round'; $pen.EndCap = 'Round'
    $p0 = New-Object System.Drawing.PointF 19.4, 36.3
    $p2 = New-Object System.Drawing.PointF 19.4, 72.6
    $c = New-Object System.Drawing.PointF 12.6, 54.5
    $c1 = New-Object System.Drawing.PointF ($p0.X + 2 / 3 * ($c.X - $p0.X)), ($p0.Y + 2 / 3 * ($c.Y - $p0.Y))
    $c2 = New-Object System.Drawing.PointF ($p2.X + 2 / 3 * ($c.X - $p2.X)), ($p2.Y + 2 / 3 * ($c.Y - $p2.Y))
    $g.DrawBezier($pen, $p0, $c1, $c2, $p2)

    $g.Dispose()
    return $bmp
}

$big = Draw-Logo 512
$big.Save($OutPng, [System.Drawing.Imaging.ImageFormat]::Png)

# A Windows .ico holding PNG images at the standard sizes.
$sizes = 16, 24, 32, 48, 64, 128, 256
$images = foreach ($s in $sizes) {
    $b = Draw-Logo $s
    $ms = New-Object System.IO.MemoryStream
    $b.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
    , $ms.ToArray()
}
$out = New-Object System.IO.MemoryStream
$w = New-Object System.IO.BinaryWriter $out
$w.Write([UInt16]0); $w.Write([UInt16]1); $w.Write([UInt16]$sizes.Count)
$offset = 6 + 16 * $sizes.Count
for ($i = 0; $i -lt $sizes.Count; $i++) {
    $s = $sizes[$i]; $data = $images[$i]
    $w.Write([byte]($(if ($s -ge 256) { 0 } else { $s }))); $w.Write([byte]($(if ($s -ge 256) { 0 } else { $s })))
    $w.Write([byte]0); $w.Write([byte]0); $w.Write([UInt16]1); $w.Write([UInt16]32)
    $w.Write([UInt32]$data.Length); $w.Write([UInt32]$offset)
    $offset += $data.Length
}
foreach ($data in $images) { $w.Write($data) }
$w.Flush()
[System.IO.File]::WriteAllBytes($OutIco, $out.ToArray())
"wrote $OutPng and $OutIco"
