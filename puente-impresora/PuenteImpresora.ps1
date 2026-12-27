# Puente de impresora de Obrador Belis
# Se queda esperando en el ordenador y la app del movil le envia el ticket
# por el Wi-Fi de la tienda. Lo imprime en la impresora de tickets USB.
# No necesita instalar nada: usa lo que ya trae Windows.

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

$carpeta = Split-Path -Parent $MyInvocation.MyCommand.Path
$rutaConfig = Join-Path $carpeta "config.json"

function Leer-Config {
    if (Test-Path $rutaConfig) {
        return Get-Content $rutaConfig -Raw | ConvertFrom-Json
    }
    return $null
}

function Guardar-Config($config) {
    $config | ConvertTo-Json | Set-Content $rutaConfig -Encoding UTF8
}

function Elegir-Impresora {
    $impresoras = @(Get-CimInstance Win32_Printer | Select-Object -ExpandProperty Name)
    if ($impresoras.Count -eq 0) {
        Write-Host "No se ha encontrado ninguna impresora en este ordenador." -ForegroundColor Red
        Read-Host "Pulsa Intro para salir"
        exit 1
    }
    Write-Host ""
    Write-Host "Impresoras de este ordenador:"
    for ($i = 0; $i -lt $impresoras.Count; $i++) {
        Write-Host ("  {0}. {1}" -f ($i + 1), $impresoras[$i])
    }
    Write-Host ""
    $eleccion = Read-Host "Escribe el numero de la impresora de tickets"
    $indice = [int]$eleccion - 1
    if ($indice -lt 0 -or $indice -ge $impresoras.Count) {
        Write-Host "Numero no valido." -ForegroundColor Red
        Read-Host "Pulsa Intro para salir"
        exit 1
    }
    return $impresoras[$indice]
}

$config = Leer-Config
if ($null -eq $config -or -not $config.impresora) {
    $impresora = Elegir-Impresora
    $config = [PSCustomObject]@{ impresora = $impresora; puerto = 8765 }
    Guardar-Config $config
    Write-Host ""
    Write-Host "Impresora guardada: $impresora" -ForegroundColor Green
}

$puerto = 8765
if ($config.puerto) { $puerto = [int]$config.puerto }

function Imprimir-Imagen([byte[]]$bytes) {
    $stream = New-Object System.IO.MemoryStream(, $bytes)
    $imagen = [System.Drawing.Image]::FromStream($stream)
    try {
        $doc = New-Object System.Drawing.Printing.PrintDocument
        $doc.PrinterSettings.PrinterName = $config.impresora
        if (-not $doc.PrinterSettings.IsValid) {
            throw "La impresora '$($config.impresora)' no esta disponible"
        }
        # Epson TM-T20: papel de 80 mm, area imprimible de 72 mm.
        $anchoPapel = 283  # 72 mm en centesimas de pulgada
        $altoPapel = [int]($anchoPapel * $imagen.Height / $imagen.Width)
        if ($altoPapel -lt 100) { $altoPapel = 100 }
        if ($altoPapel -gt 2000) { $altoPapel = 2000 }
        $doc.DefaultPageSettings.PaperSize = New-Object System.Drawing.Printing.PaperSize("Ticket 80mm", $anchoPapel, $altoPapel)
        $doc.DefaultPageSettings.Margins = New-Object System.Drawing.Printing.Margins(0, 0, 0, 0)
        $doc.add_PrintPage({
            param($sender, $e)
            $margen = [int]($e.PageBounds.Width * 0.02)
            $e.Graphics.DrawImage($imagen, $margen, 0, $e.PageBounds.Width - 2 * $margen, $e.PageBounds.Height)
            $e.HasMorePages = $false
        })
        $doc.Print()
        $doc.Dispose()
    }
    finally {
        $imagen.Dispose()
        $stream.Dispose()
    }
}

# Direcciones IP de este ordenador, para escribir una en la app.
$ips = @(Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike "169.254.*" -and $_.IPAddress -ne "127.0.0.1" } |
    Select-Object -ExpandProperty IPAddress)

Write-Host ""
Write-Host "===============================================" -ForegroundColor Cyan
Write-Host " Puente de impresora de Obrador Belis en marcha" -ForegroundColor Cyan
Write-Host "===============================================" -ForegroundColor Cyan
Write-Host " Impresora: $($config.impresora)"
Write-Host " Puerto:    $puerto"
$ipsTailscale = @($ips | Where-Object { $_ -match "^100\." })
$ipsLocales = @($ips | Where-Object { $_ -notmatch "^100\." })
if ($ipsTailscale.Count -gt 0) {
    Write-Host " En la app escribe esta IP de Tailscale (funciona desde cualquier sitio):"
    foreach ($ip in $ipsTailscale) { Write-Host "    $ip" -ForegroundColor Green }
    if ($ipsLocales.Count -gt 0) {
        Write-Host " IP local, solo dentro del Wi-Fi de la tienda:"
        foreach ($ip in $ipsLocales) { Write-Host "    $ip" }
    }
}
elseif ($ips.Count -gt 0) {
    Write-Host " En la app escribe esta IP del ordenador (solo vale en el mismo Wi-Fi):"
    foreach ($ip in $ips) { Write-Host "    $ip" -ForegroundColor Green }
    Write-Host " Para imprimir desde cualquier sitio, instala Tailscale en este" -ForegroundColor Yellow
    Write-Host " ordenador y en el movil con la misma cuenta, y vuelve a abrir el puente." -ForegroundColor Yellow
}
Write-Host ""
Write-Host " Deja esta ventana abierta (puedes minimizarla)."
Write-Host " Los PDF se guardan en Escritorio\<cliente>."
Write-Host " Para cambiar de impresora, borra config.json y vuelve a abrirlo."
Write-Host ""

$listener = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Any, $puerto)
try {
    $listener.Start()
}
catch {
    Write-Host "No se ha podido abrir el puerto $puerto. Puede que ya haya otro puente en marcha." -ForegroundColor Red
    Read-Host "Pulsa Intro para salir"
    exit 1
}

while ($true) {
    $cliente = $listener.AcceptTcpClient()
    try {
        $stream = $cliente.GetStream()
        $stream.ReadTimeout = 10000
        # Leer la cabecera HTTP hasta la linea en blanco.
        $cabecera = New-Object System.Text.StringBuilder
        $buffer = New-Object byte[] 1
        $ultimos = ""
        while ($true) {
            $leidos = $stream.Read($buffer, 0, 1)
            if ($leidos -eq 0) { break }
            $caracter = [char]$buffer[0]
            [void]$cabecera.Append($caracter)
            $ultimos += $caracter
            if ($ultimos.Length -gt 4) { $ultimos = $ultimos.Substring($ultimos.Length - 4) }
            if ($ultimos -eq "`r`n`r`n") { break }
            if ($cabecera.Length -gt 16384) { break }
        }
        $textoCabecera = $cabecera.ToString()
        $primeraLinea = ($textoCabecera -split "`r`n")[0]

        $respuesta = ""
        if ($primeraLinea -match "^GET /ping") {
            $respuesta = "HTTP/1.1 200 OK`r`nContent-Type: text/plain`r`nContent-Length: 2`r`nConnection: close`r`n`r`nOK"
        }
        elseif ($primeraLinea -match "^POST /imprimir") {
            $longitud = 0
            if ($textoCabecera -match "(?im)^Content-Length:\s*(\d+)") {
                $longitud = [int]$Matches[1]
            }
            if ($longitud -le 0 -or $longitud -gt 10485760) {
                throw "Tamano de ticket no valido"
            }
            $bytes = New-Object byte[] $longitud
            $recibidos = 0
            while ($recibidos -lt $longitud) {
                $leidos = $stream.Read($bytes, $recibidos, $longitud - $recibidos)
                if ($leidos -eq 0) { break }
                $recibidos += $leidos
            }
            Imprimir-Imagen $bytes
            $hora = Get-Date -Format "HH:mm:ss"
            Write-Host "[$hora] Ticket impreso ($recibidos bytes)" -ForegroundColor Green
            $respuesta = "HTTP/1.1 200 OK`r`nContent-Type: text/plain`r`nContent-Length: 2`r`nConnection: close`r`n`r`nOK"
        }
        elseif ($primeraLinea -match "^POST /guardar") {
            $longitud = 0
            if ($textoCabecera -match "(?im)^Content-Length:\s*(\d+)") {
                $longitud = [int]$Matches[1]
            }
            if ($longitud -le 0 -or $longitud -gt 20971520) {
                throw "Tamano de PDF no valido"
            }
            $nombre = "Documento.pdf"
            if ($primeraLinea -match "nombre=([^&\s]+)") {
                $nombre = [System.Uri]::UnescapeDataString($Matches[1])
            }
            # Solo el nombre del archivo, sin carpetas ni caracteres raros.
            $nombre = [System.IO.Path]::GetFileName($nombre)
            foreach ($c in [System.IO.Path]::GetInvalidFileNameChars()) {
                $nombre = $nombre.Replace([string]$c, "_")
            }
            if (-not $nombre.ToLower().EndsWith(".pdf")) { $nombre += ".pdf" }
            $bytes = New-Object byte[] $longitud
            $recibidos = 0
            while ($recibidos -lt $longitud) {
                $leidos = $stream.Read($bytes, $recibidos, $longitud - $recibidos)
                if ($leidos -eq 0) { break }
                $recibidos += $leidos
            }
            $clienteNombre = ""
            if ($primeraLinea -match "cliente=([^&\s]+)") {
                $clienteNombre = [System.Uri]::UnescapeDataString($Matches[1])
            }
            $clienteNombre = [System.IO.Path]::GetFileName($clienteNombre.Trim())
            foreach ($c in [System.IO.Path]::GetInvalidFileNameChars()) {
                $clienteNombre = $clienteNombre.Replace([string]$c, "_")
            }
            $escritorio = [Environment]::GetFolderPath("Desktop")
            # Carpeta de cada cliente directamente en el Escritorio.
            if ($clienteNombre -ne "") {
                $carpeta = Join-Path $escritorio $clienteNombre
            } else {
                $carpeta = Join-Path $escritorio "Facturas guardadas"
            }
            if (-not (Test-Path $carpeta)) {
                New-Item -ItemType Directory -Path $carpeta | Out-Null
            }
            $destino = Join-Path $carpeta $nombre
            if (Test-Path $destino) {
                $base = [System.IO.Path]::GetFileNameWithoutExtension($nombre)
                $sello = Get-Date -Format "HHmmss"
                $destino = Join-Path $carpeta ($base + "_" + $sello + ".pdf")
            }
            [System.IO.File]::WriteAllBytes($destino, $bytes)
            $hora = Get-Date -Format "HH:mm:ss"
            Write-Host "[$hora] PDF guardado en $destino" -ForegroundColor Green
            $respuesta = "HTTP/1.1 200 OK`r`nContent-Type: text/plain`r`nContent-Length: 2`r`nConnection: close`r`n`r`nOK"
        }
        else {
            $respuesta = "HTTP/1.1 404 Not Found`r`nContent-Length: 0`r`nConnection: close`r`n`r`n"
        }
        $bytesRespuesta = [System.Text.Encoding]::ASCII.GetBytes($respuesta)
        $stream.Write($bytesRespuesta, 0, $bytesRespuesta.Length)
        $stream.Flush()
    }
    catch {
        $hora = Get-Date -Format "HH:mm:ss"
        Write-Host "[$hora] Error: $($_.Exception.Message)" -ForegroundColor Red
        try {
            $errorHttp = "HTTP/1.1 500 Error`r`nContent-Length: 0`r`nConnection: close`r`n`r`n"
            $bytesError = [System.Text.Encoding]::ASCII.GetBytes($errorHttp)
            $stream.Write($bytesError, 0, $bytesError.Length)
            $stream.Flush()
        } catch { }
    }
    finally {
        $cliente.Close()
    }
}
