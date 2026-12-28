# Puente de impresora de Obrador Belis
# Se queda esperando en el ordenador y la app del movil le envia el ticket
# por el Wi-Fi de la tienda. Lo imprime en la impresora de tickets USB.
# Tambien sincroniza el contador de facturas: el movil es el maestro y
# este ordenador se pone al dia guardando el contador en el config.json
# de la aplicacion de PC.
# No necesita instalar nada: usa lo que ya trae Windows.

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

$carpeta = Split-Path -Parent ([System.IO.Path]::GetFullPath($MyInvocation.MyCommand.Path))
# La configuracion del puente (impresora, puerto y ruta_contador) vive en
# puente-config.json. El config.json es el contador de facturas de la app
# de PC; son archivos distintos y no deben mezclarse.
$rutaConfigPuente = Join-Path $carpeta "puente-config.json"
$rutaConfigAntigua = Join-Path $carpeta "config.json"

# Migracion automatica: en versiones anteriores la configuracion del puente
# estaba en config.json. Si aun no hay puente-config.json y el config.json
# tiene campo "impresora" (y no es un contador, es decir, no tiene
# ultimo_num ni anio), se copia a puente-config.json sin borrar el original.
if (-not (Test-Path $rutaConfigPuente) -and (Test-Path $rutaConfigAntigua)) {
    try {
        $configAntigua = Get-Content $rutaConfigAntigua -Raw | ConvertFrom-Json
        $esContador = ($null -ne $configAntigua.PSObject.Properties["ultimo_num"]) -or
                      ($null -ne $configAntigua.PSObject.Properties["anio"])
        if ($configAntigua.impresora -and -not $esContador) {
            Copy-Item $rutaConfigAntigua $rutaConfigPuente
        }
    }
    catch {
        # Si el config.json antiguo no se puede leer, no se toca nada:
        # se pedira elegir impresora como la primera vez.
    }
}

function Leer-Config {
    if (Test-Path $rutaConfigPuente) {
        return Get-Content $rutaConfigPuente -Raw | ConvertFrom-Json
    }
    return $null
}

function Guardar-Config($config) {
    $config | ConvertTo-Json -Depth 10 | Set-Content $rutaConfigPuente -Encoding UTF8
}

# Pone un campo en un objeto JSON, creandolo si aun no existe. Asi se
# conservan los demas campos que ya tuviera el archivo.
function Poner-Campo($objeto, $nombre, $valor) {
    if ($null -ne $objeto.PSObject.Properties[$nombre]) {
        $objeto.$nombre = $valor
    }
    else {
        $objeto | Add-Member -NotePropertyName $nombre -NotePropertyValue $valor
    }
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
    if ($null -eq $config) {
        $config = [PSCustomObject]@{ impresora = $impresora; puerto = 8765 }
    }
    else {
        # Conservar puerto, ruta_contador y cualquier otro campo guardado.
        Poner-Campo $config "impresora" $impresora
        if (-not $config.puerto) { Poner-Campo $config "puerto" 8765 }
    }
    Guardar-Config $config
    Write-Host ""
    Write-Host "Impresora guardada: $impresora" -ForegroundColor Green
}

$puerto = 8765
if ($config.puerto) { $puerto = [int]$config.puerto }

# Archivo del contador de facturas: por defecto el config.json que esta
# junto al puente (si el puente vive en la carpeta de la app de PC, ese es
# justo el suyo). Se puede indicar otra ruta con "ruta_contador" en
# puente-config.json; si es relativa, se entiende desde la carpeta del puente.
$rutaContador = Join-Path $carpeta "config.json"
$rutaContadorExplicita = $false
if ($config.ruta_contador) {
    $rutaContadorExplicita = $true
    $rutaContador = [Environment]::ExpandEnvironmentVariables([string]$config.ruta_contador)
    if (-not [System.IO.Path]::IsPathRooted($rutaContador)) {
        $rutaContador = Join-Path $carpeta $rutaContador
    }
    $rutaContador = [System.IO.Path]::GetFullPath($rutaContador)
}

# --- Contador de facturas (el movil manda; aqui solo se pone al dia) ---

# Convierte un valor del JSON a entero no negativo. Devuelve $null si no vale.
function Convertir-Entero($valor) {
    if ($null -eq $valor) { return $null }
    $numero = 0
    if ([int]::TryParse([string]$valor, [ref]$numero) -and $numero -ge 0) {
        return $numero
    }
    return $null
}

# Lee el contador guardado. Devuelve una tabla con anio, ultimo_num, el
# objeto JSON completo (datos, para conservar sus otros campos) y si el
# archivo existe. Si no existe, devuelve el ano actual y 0 sin crearlo.
function Leer-Contador {
    if (-not (Test-Path $rutaContador)) {
        return @{ anio = (Get-Date).Year; ultimo_num = 0; datos = $null; existe = $false }
    }
    $datos = ConvertFrom-Json -InputObject (Get-Content $rutaContador -Raw)
    if ($null -eq $datos -or $datos -isnot [PSCustomObject]) {
        throw "El archivo del contador ($rutaContador) no contiene un objeto JSON valido"
    }
    $anio = (Get-Date).Year
    $ultimoNum = 0
    if ($null -ne $datos.PSObject.Properties["anio"]) {
        $anio = Convertir-Entero $datos.anio
        if ($null -eq $anio -or $anio -lt 1900 -or $anio -gt 9999) {
            throw "El campo anio del contador ($rutaContador) no es valido"
        }
    }
    if ($null -ne $datos.PSObject.Properties["ultimo_num"]) {
        $ultimoNum = Convertir-Entero $datos.ultimo_num
        if ($null -eq $ultimoNum) {
            throw "El campo ultimo_num del contador ($rutaContador) no es valido"
        }
    }
    return @{ anio = $anio; ultimo_num = $ultimoNum; datos = $datos; existe = $true }
}

# Salvaguarda: si el puente sigue en su carpeta antigua, el config.json
# que tiene al lado es su configuracion vieja (impresora/puerto), no el
# contador de la app de PC. En ese caso no se sincroniza sobre ese
# archivo (seria sincronizar en el sitio equivocado sin que se note):
# hay que poner el puente junto a la app de PC o indicar ruta_contador.
function Contador-EsConfigAntiguaPuente {
    if ($rutaContadorExplicita) { return $false }
    if (-not (Test-Path $rutaContador)) { return $false }
    try {
        $datos = ConvertFrom-Json -InputObject (Get-Content $rutaContador -Raw)
        if ($null -eq $datos -or $datos -isnot [PSCustomObject]) { return $false }
        $esContador = ($null -ne $datos.PSObject.Properties["ultimo_num"]) -or
                      ($null -ne $datos.PSObject.Properties["anio"])
        return [bool]($datos.impresora -and -not $esContador)
    }
    catch {
        return $false
    }
}

# Fusion del contador recibido con el guardado: nunca hacia atras.
# Ano mayor gana con su ultimo_num; mismo ano, el maximo; ano menor se ignora.
function Fusionar-Contador($anioActual, $numActual, $anioNuevo, $numNuevo) {
    if ($anioNuevo -gt $anioActual) {
        return @{ anio = $anioNuevo; ultimo_num = $numNuevo }
    }
    if ($anioNuevo -eq $anioActual -and $numNuevo -gt $numActual) {
        return @{ anio = $anioActual; ultimo_num = $numNuevo }
    }
    return @{ anio = $anioActual; ultimo_num = $numActual }
}

# Guarda el contador conservando cualquier otro campo del config.json.
# Escritura atomica: primero a un temporal junto al destino y luego se
# reemplaza, para que el archivo nunca quede a medias. UTF-8 sin BOM,
# que es lo que espera la aplicacion de PC al leerlo.
function Guardar-Contador($datos, $anio, $ultimoNum) {
    if ($null -eq $datos) {
        $datos = [PSCustomObject][ordered]@{ anio = $anio; ultimo_num = $ultimoNum }
    }
    else {
        Poner-Campo $datos "anio" $anio
        Poner-Campo $datos "ultimo_num" $ultimoNum
    }
    $carpetaContador = Split-Path -Parent $rutaContador
    if ($carpetaContador -and -not (Test-Path $carpetaContador)) {
        New-Item -ItemType Directory -Path $carpetaContador -Force | Out-Null
    }
    $json = $datos | ConvertTo-Json -Depth 10
    $temporal = "$rutaContador.$PID.tmp"
    try {
        [System.IO.File]::WriteAllText($temporal, $json, (New-Object System.Text.UTF8Encoding($false)))
        if (Test-Path $rutaContador) {
            $respaldo = "$rutaContador.$PID.bak"
            try {
                [System.IO.File]::Replace($temporal, $rutaContador, $respaldo)
            }
            finally {
                if (Test-Path $respaldo) { Remove-Item $respaldo -Force }
            }
        }
        else {
            [System.IO.File]::Move($temporal, $rutaContador)
        }
    }
    finally {
        if (Test-Path $temporal) { Remove-Item $temporal -Force }
    }
}

# Respuesta HTTP con cuerpo JSON, en el mismo estilo que el resto del puente.
function Respuesta-Json($codigo, $textoCodigo, $objeto) {
    $json = $objeto | ConvertTo-Json -Compress -Depth 10
    $longitud = [System.Text.Encoding]::UTF8.GetByteCount($json)
    return "HTTP/1.1 $codigo $textoCodigo`r`nContent-Type: application/json`r`nContent-Length: $longitud`r`nConnection: close`r`n`r`n$json"
}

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
Write-Host " Contador:  $rutaContador"
if (Contador-EsConfigAntiguaPuente) {
    Write-Host "            AVISO: ese config.json es la configuracion antigua" -ForegroundColor Yellow
    Write-Host "            del puente, no el contador de la app de PC." -ForegroundColor Yellow
    Write-Host "            El contador NO se sincronizara hasta poner el puente" -ForegroundColor Yellow
    Write-Host "            en la carpeta de la app de PC o indicar ruta_contador" -ForegroundColor Yellow
    Write-Host "            en puente-config.json (ver LEEME.txt)." -ForegroundColor Yellow
}
try {
    $contadorInicial = Leer-Contador
    if (Contador-EsConfigAntiguaPuente) {
        # Ya se ha avisado arriba; no mostrar un contador que no es tal.
    }
    elseif ($contadorInicial.existe) {
        Write-Host ("            Ultima factura: {0}/{1:000}" -f $contadorInicial.anio, $contadorInicial.ultimo_num)
    }
    else {
        Write-Host "            Aun no existe; se creara cuando el movil sincronice."
    }
}
catch {
    Write-Host "            Aviso: no se pudo leer el contador: $($_.Exception.Message)" -ForegroundColor Yellow
}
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
Write-Host " El movil manda el contador de facturas y este PC se pone al dia."
Write-Host " Para cambiar de impresora, borra puente-config.json y vuelve a abrirlo."
Write-Host ""

$avisoContadorBloqueadoMostrado = $false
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
        elseif ($primeraLinea -match "^(GET|POST) /contador(\?|\s)" -and (Contador-EsConfigAntiguaPuente)) {
            # El config.json junto al puente es su configuracion antigua,
            # no el contador: no sincronizar en el archivo equivocado.
            if (-not $avisoContadorBloqueadoMostrado) {
                $avisoContadorBloqueadoMostrado = $true
                $hora = Get-Date -Format "HH:mm:ss"
                Write-Host "[$hora] El movil ha intentado sincronizar el contador, pero el config.json junto al puente es su configuracion antigua. Pon el puente en la carpeta de la app de PC o indica ruta_contador en puente-config.json (ver LEEME.txt)." -ForegroundColor Yellow
            }
            $respuesta = Respuesta-Json 500 "Error" ([PSCustomObject][ordered]@{
                error = "El config.json junto al puente es la configuracion antigua del puente, no el contador de la app de PC. Pon el puente en la carpeta de la app de PC o indica ruta_contador en puente-config.json."
            })
        }
        elseif ($primeraLinea -match "^GET /contador(\?|\s)") {
            # El movil pregunta que contador tiene guardado este PC.
            $contador = Leer-Contador
            $respuesta = Respuesta-Json 200 "OK" ([PSCustomObject][ordered]@{
                anio = $contador.anio; ultimo_num = $contador.ultimo_num
            })
        }
        elseif ($primeraLinea -match "^POST /contador(\?|\s)") {
            # El movil, que es el maestro, manda su contador y este PC se
            # pone al dia. La fusion nunca va hacia atras.
            $anioTexto = $null
            $numTexto = $null
            if ($primeraLinea -match "[?&]anio=([^&\s]+)") {
                $anioTexto = [System.Uri]::UnescapeDataString($Matches[1])
            }
            if ($primeraLinea -match "[?&]ultimo_num=([^&\s]+)") {
                $numTexto = [System.Uri]::UnescapeDataString($Matches[1])
            }
            $anioNuevo = Convertir-Entero $anioTexto
            $numNuevo = Convertir-Entero $numTexto
            if ($null -eq $anioNuevo -or $anioNuevo -lt 1900 -or $anioNuevo -gt 9999 -or $null -eq $numNuevo) {
                $respuesta = Respuesta-Json 400 "Bad Request" ([PSCustomObject][ordered]@{
                    error = "Parametros no validos: se espera anio y ultimo_num como enteros, por ejemplo /contador?anio=2026&ultimo_num=42"
                })
            }
            else {
                $actual = Leer-Contador
                $fusion = Fusionar-Contador $actual.anio $actual.ultimo_num $anioNuevo $numNuevo
                $cambia = ($fusion.anio -ne $actual.anio) -or ($fusion.ultimo_num -ne $actual.ultimo_num)
                if ($cambia -or -not $actual.existe) {
                    Guardar-Contador $actual.datos $fusion.anio $fusion.ultimo_num
                    $hora = Get-Date -Format "HH:mm:ss"
                    if ($actual.existe) {
                        Write-Host ("[{0}] Contador de facturas actualizado: {1}/{2:000} (antes {3}/{4:000})" -f $hora, $fusion.anio, $fusion.ultimo_num, $actual.anio, $actual.ultimo_num) -ForegroundColor Green
                    }
                    else {
                        Write-Host ("[{0}] Contador de facturas guardado: {1}/{2:000}" -f $hora, $fusion.anio, $fusion.ultimo_num) -ForegroundColor Green
                    }
                }
                $respuesta = Respuesta-Json 200 "OK" ([PSCustomObject][ordered]@{
                    anio = $fusion.anio; ultimo_num = $fusion.ultimo_num
                })
            }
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
            # Sin sobrescribir: si ese cliente ya tiene una factura o
            # ticket con ese nombre (p. ej. otra del mismo dia), se
            # anade _2 al final, luego _3, y asi sucesivamente.
            $destino = Join-Path $carpeta $nombre
            if (Test-Path $destino) {
                $base = [System.IO.Path]::GetFileNameWithoutExtension($nombre)
                $sufijo = 2
                do {
                    $destino = Join-Path $carpeta ($base + "_" + $sufijo + ".pdf")
                    $sufijo++
                } while (Test-Path $destino)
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
