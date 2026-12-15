<#
.SYNOPSIS
    Descarga gradle-wrapper.jar para el wrapper de Gradle 8.5
.DESCRIPTION
    Este script descarga el wrapper JAR desde el repositorio oficial de Gradle.
    Ejecútalo UNA VEZ desde la carpeta Android/ para poder usar ./gradlew.bat
#>

$wrapperDir = "gradle\wrapper"
$jarPath = Join-Path $wrapperDir "gradle-wrapper.jar"
$url = "https://repo.gradle.org/gradle/org/gradle/gradle-wrapper/8.5/gradle-wrapper-8.5.jar"

if (-not (Test-Path $wrapperDir)) {
    New-Item -ItemType Directory -Path $wrapperDir -Force | Out-Null
}

if (Test-Path $jarPath) {
    Write-Host "gradle-wrapper.jar ya existe en $jarPath" -ForegroundColor Green
    exit 0
}

Write-Host "Descargando gradle-wrapper.jar desde $url ..." -ForegroundColor Cyan
try {
    Invoke-WebRequest -Uri $url -OutFile $jarPath -UseBasicParsing
    if (Test-Path $jarPath) {
        Write-Host "✓ Descargado correctamente: $jarPath" -ForegroundColor Green
        Write-Host "Ahora puedes usar .\gradlew.bat assembleDebug" -ForegroundColor Cyan
    } else {
        Write-Host "✗ Error: no se creó el archivo" -ForegroundColor Red
        exit 1
    }
} catch {
    Write-Host "✗ Error descargando: $($_.Exception.Message)" -ForegroundColor Red
    Write-Host "Alternativa: abre el proyecto en Android Studio (genera el wrapper automático)" -ForegroundColor Yellow
    exit 1
}