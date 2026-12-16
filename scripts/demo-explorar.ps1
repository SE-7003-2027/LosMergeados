# Ejecutar desde cualquier directorio con Java 21 instalado.
param(
    [ValidateRange(1, 65535)]
    [int]$Port = 8099
)

$ErrorActionPreference = 'Stop'
$repoDirectory = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $repoDirectory
try {
    & .\mvnw.cmd -Pdemo package '-DskipTests' -q
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo preparar la demo.' }
    # El jar evita el problema de classpath del plugin run en rutas Windows con acentos.
    $demoJavaOptions = @()
    if ([Environment]::OSVersion.Platform -eq 'Win32NT') {
        # Respeta las raíces de confianza del sistema, incluidas las de redes administradas.
        # No desactiva ni sustituye la validación de certificados HTTPS.
        $demoJavaOptions = @('-Djavax.net.ssl.trustStoreType=Windows-ROOT', '-Djavax.net.ssl.trustStore=NONE')
    }
    Write-Host "Demo disponible en http://localhost:$Port/ cuando termine de iniciar."
    Write-Host 'Mantén abierta esta terminal mientras usas la demo. Pulsa Ctrl+C para detenerla.'
    & java @demoJavaOptions -jar target/recomendador-0.2.0-SNAPSHOT.jar --spring.profiles.active=demo "--server.port=$Port"
} finally {
    Pop-Location
}
