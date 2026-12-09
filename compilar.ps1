[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Servidor,
    [Parameter(Mandatory)][string]$Jdk,
    [switch]$Probar
)
$ErrorActionPreference = 'Stop'
$Servidor = (Resolve-Path -LiteralPath $Servidor).Path
$Jdk = (Resolve-Path -LiteralPath $Jdk).Path
$jars = @(Get-ChildItem "$Servidor/libraries","$Servidor/versions" -Recurse -Filter *.jar)
$classpath = $jars.FullName -join [IO.Path]::PathSeparator
$temporal = [IO.Directory]::CreateTempSubdirectory('umbrallogin-').FullName
try {
    $clases = New-Item (Join-Path $temporal 'classes') -ItemType Directory
    $fuentes = @(Get-ChildItem "$PSScriptRoot/src" -Recurse -Filter *.java)
    & "$Jdk/bin/javac.exe" --release 21 -proc:none -encoding UTF-8 -cp $classpath -d $clases.FullName $fuentes.FullName
    if ($LASTEXITCODE) { throw 'No se pudo compilar el plugin.' }
    Copy-Item "$PSScriptRoot/plugin.yml" $clases.FullName
    Copy-Item "$PSScriptRoot/resources/*" $clases.FullName -Recurse
    $archivo = Join-Path $temporal 'UmbralLogin.jar'
    & "$Jdk/bin/jar.exe" cfm $archivo "$PSScriptRoot/MANIFEST.MF" -C $clases.FullName .
    if ($LASTEXITCODE) { throw 'No se pudo generar el JAR.' }
    if ($Probar) {
        $cpTest = $clases.FullName + [IO.Path]::PathSeparator + $classpath
        & "$Jdk/bin/javac.exe" -encoding UTF-8 -proc:none -cp $cpTest -d $clases.FullName "$PSScriptRoot/tests/PruebaPersistencia.java"
        if ($LASTEXITCODE) { throw 'No se pudieron compilar las pruebas.' }
        & "$Jdk/bin/java.exe" -cp $cpTest es.umbrallogin.PruebaPersistencia
        if ($LASTEXITCODE) { throw 'Falló la prueba de cuentas.' }
    }
    Copy-Item -LiteralPath $archivo -Destination "$PSScriptRoot/UmbralLogin.jar" -Force
} finally {
    $rutaTemp = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\','/')
    $ruta = (Resolve-Path -LiteralPath $temporal).Path
    if ((Split-Path $ruta -Parent) -eq $rutaTemp -and (Split-Path $ruta -Leaf) -like 'umbrallogin-*') {
        Remove-Item -LiteralPath $ruta -Recurse -Force
    }
}

