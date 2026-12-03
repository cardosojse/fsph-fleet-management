param(
    [string]$FrontendPath = '.integration/unified-20261202',
    [string]$PostgresBin = 'C:/Program Files/PostgreSQL/18/bin',
    [string]$JavaHome = 'C:/Program Files/Java/jdk-21.0.12.1',
    [switch]$SkipBrowser,
    [switch]$SkipBackendTests
)
$ErrorActionPreference = 'Stop'
$backendRoot = Split-Path -Parent $PSScriptRoot
$runRoot = Join-Path $backendRoot ('target/vehicle-verification/run-' + [guid]::NewGuid().ToString('N'))
$dataRoot = Join-Path $runRoot 'postgres'
$buildRoot = Join-Path $runRoot 'backend'
$frontendRoot = $null
if (!$SkipBrowser) {
    $frontendTarget = if ([IO.Path]::IsPathRooted($FrontendPath)) { $FrontendPath } else { Join-Path $backendRoot $FrontendPath }
    $frontendRoot = (Resolve-Path -LiteralPath $frontendTarget).Path
}
New-Item -ItemType Directory -Path $runRoot -Force | Out-Null
$reservedPorts = [System.Collections.Generic.HashSet[int]]::new()
function Get-FreeLocalPort {
    do {
        $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
        $listener.Start()
        $port = $listener.LocalEndpoint.Port
        $listener.Stop()
    } while (!$reservedPorts.Add($port))
    return $port
}
$postgresPort = Get-FreeLocalPort
$apiPort = Get-FreeLocalPort
$webPort = Get-FreeLocalPort
$started = $false
$apiProcess = $null
$exitCode = 1
$savedEnvironment = @{}
$environmentNames = @('JAVA_HOME', 'Path', 'SPRING_DATASOURCE_URL', 'SPRING_DATASOURCE_USERNAME', 'SPRING_DATASOURCE_PASSWORD', 'FLEET_TEST_DATABASE_URL', 'ADMIN_NAME', 'ADMIN_EMAIL', 'ADMIN_PASSWORD', 'ADMIN_SECTOR_NAME', 'JWT_SECRET', 'SERVER_PORT', 'CORS_ALLOWED_ORIGINS', 'FLEET_VEHICLES_API', 'FLEET_VEHICLES_WEB_PORT', 'FLEET_VEHICLES_STATE', 'FLEET_VEHICLES_RESULTS', 'VITE_API_PROXY_TARGET', 'VITE_API_URL', 'VITE_API_BASE_URL', 'SPRING_PROFILES_ACTIVE', 'SPRING_CONFIG_IMPORT', 'SPRING_FLYWAY_URL', 'SPRING_FLYWAY_USER', 'SPRING_FLYWAY_PASSWORD', 'MAIL_NOTIFICATIONS_ENABLED', 'PGHOST', 'PGPORT', 'PGUSER', 'PGPASSWORD', 'PGDATABASE', 'PGSERVICE', 'PGSERVICEFILE', 'PGOPTIONS')
foreach ($key in $environmentNames) {
    $savedEnvironment[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
}
function Start-TestApi([string]$phase) {
    $jar = Join-Path $buildRoot 'target/fsph-fleet-management-0.0.1-SNAPSHOT.jar'
    $process = Start-Process -FilePath "$JavaHome/bin/java.exe" -ArgumentList @('-jar', ('"' + $jar + '"')) -WorkingDirectory $buildRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runRoot "api-$phase.log") -RedirectStandardError (Join-Path $runRoot "api-$phase-error.log")
    for ($attempt = 0; $attempt -lt 90; $attempt++) {
        if ($process.HasExited) { throw "API encerrou. Consulte $runRoot/api-$phase.log" }
        try {
            $response = Invoke-WebRequest -UseBasicParsing -Uri "$env:FLEET_VEHICLES_API/actuator/health" -TimeoutSec 2
            if ($response.StatusCode -eq 200) { return $process }
        } catch { Start-Sleep -Seconds 1 }
    }
    Stop-Process -Id $process.Id
    $process.WaitForExit()
    throw 'API local indisponivel apos o prazo de inicializacao.'
}
try {
    $env:JAVA_HOME = $JavaHome
    $env:Path = "$JavaHome/bin;$env:Path"
    foreach ($key in @('PGHOST', 'PGPORT', 'PGUSER', 'PGPASSWORD', 'PGDATABASE', 'PGSERVICE', 'PGSERVICEFILE', 'PGOPTIONS', 'SPRING_PROFILES_ACTIVE', 'SPRING_CONFIG_IMPORT', 'SPRING_FLYWAY_URL', 'SPRING_FLYWAY_USER', 'SPRING_FLYWAY_PASSWORD', 'VITE_API_URL')) {
        [Environment]::SetEnvironmentVariable($key, $null, 'Process')
    }
    & "$PostgresBin/initdb.exe" -D $dataRoot -U fleet_test --auth-local=trust --auth-host=trust --encoding=UTF8 --locale=C *> (Join-Path $runRoot 'initdb.log')
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao inicializar PostgreSQL isolado.' }
    $postgresStart = Start-Process -FilePath "$PostgresBin/pg_ctl.exe" -ArgumentList @('-D', ('"' + $dataRoot + '"'), '-l', ('"' + (Join-Path $runRoot 'postgres.log') + '"'), '-o', ('"-h 127.0.0.1 -p ' + $postgresPort + ' -F"'), '-w', 'start') -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runRoot 'postgres-start.log') -RedirectStandardError (Join-Path $runRoot 'postgres-start-error.log')
    $postgresStart.WaitForExit()
    # Windows PowerShell can expose a null ExitCode after WaitForExit. Check readiness instead.
    $started = $true
    & "$PostgresBin/pg_isready.exe" -h 127.0.0.1 -p $postgresPort -U fleet_test
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL isolado indisponivel.' }
    & "$PostgresBin/createdb.exe" -h 127.0.0.1 -p $postgresPort -U fleet_test fleet_test
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao criar banco isolado.' }
    $env:FLEET_TEST_DATABASE_URL = "jdbc:postgresql://127.0.0.1:$postgresPort/fleet_test"

    # A fresh build tree avoids the IDE incremental compiler and stale classes.
    New-Item -ItemType Directory -Path $buildRoot -Force | Out-Null
    foreach ($item in @('pom.xml', 'mvnw.cmd', '.mvn', 'src')) {
        Copy-Item -LiteralPath (Join-Path $backendRoot $item) -Destination $buildRoot -Recurse -Force
    }
    Push-Location -LiteralPath $buildRoot
    try {
        Write-Host 'Executando testes/build do backend com PostgreSQL isolado...'
        $ErrorActionPreference = 'Continue'
        $mavenArguments = @('-B', 'package')
        if ($SkipBackendTests) { $mavenArguments += '-DskipTests' }
        & .\mvnw.cmd @mavenArguments *> (Join-Path $runRoot 'backend-tests.log')
        $ErrorActionPreference = 'Stop'
        if ($LASTEXITCODE -ne 0) { throw "Testes/build falharam. Consulte $runRoot/backend-tests.log" }
    } finally {
        $ErrorActionPreference = 'Stop'
        Pop-Location
    }

    if (!$SkipBrowser) {
        $env:SPRING_DATASOURCE_URL = $env:FLEET_TEST_DATABASE_URL
        $env:SPRING_DATASOURCE_USERNAME = 'fleet_test'
        $env:SPRING_DATASOURCE_PASSWORD = ''
        $env:ADMIN_NAME = 'Administrador de Teste'
        $env:ADMIN_EMAIL = 'admin.test@exemplo.com'
        $env:ADMIN_PASSWORD = 'senha-de-teste'
        $env:ADMIN_SECTOR_NAME = 'Administrativo de Teste'
        $env:JWT_SECRET = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
        $env:SERVER_PORT = "$apiPort"
        $env:CORS_ALLOWED_ORIGINS = "http://127.0.0.1:$webPort"
        $env:MAIL_NOTIFICATIONS_ENABLED = 'false'
        $env:FLEET_VEHICLES_API = "http://127.0.0.1:$apiPort"
        $env:FLEET_VEHICLES_WEB_PORT = "$webPort"
        $env:FLEET_VEHICLES_STATE = Join-Path $runRoot 'browser-state.json'
        $env:FLEET_VEHICLES_RESULTS = Join-Path $runRoot 'browser-create-results.json'
        $env:VITE_API_PROXY_TARGET = $env:FLEET_VEHICLES_API
        $env:VITE_API_BASE_URL = '/api'
        $apiProcess = Start-TestApi 'before-restart'
        Push-Location -LiteralPath $frontendRoot
        try {
            & node node_modules/@playwright/test/cli.js test --config e2e/vehicle-persistence-local.config.ts --grep 'cadastro completo'
            if ($LASTEXITCODE -ne 0) { throw 'Aceite do cadastro pelo navegador falhou.' }
            Stop-Process -Id $apiProcess.Id
            $apiProcess.WaitForExit()
            $apiProcess = Start-TestApi 'after-restart'
            $env:FLEET_VEHICLES_RESULTS = Join-Path $runRoot 'browser-restart-results.json'
            & node node_modules/@playwright/test/cli.js test --config e2e/vehicle-persistence-local.config.ts --grep 'reinicio da aplicacao'
            if ($LASTEXITCODE -ne 0) { throw 'Aceite de persistencia apos reinicio falhou.' }
        } finally { Pop-Location }
    }
    $exitCode = 0
} finally {
    if ($apiProcess -and !$apiProcess.HasExited) {
        Stop-Process -Id $apiProcess.Id
        $apiProcess.WaitForExit()
    }
    if ($started) { & "$PostgresBin/pg_ctl.exe" -D $dataRoot -m fast -w stop }
    foreach ($key in $savedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($key, $savedEnvironment[$key], 'Process')
    }
    Write-Host "Artefatos: $runRoot. Nenhum .env ou banco externo foi usado."
}
exit $exitCode
