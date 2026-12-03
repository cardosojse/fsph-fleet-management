param(
    [Parameter(Mandatory = $true)]
    [string]$FrontendPath,
    [string]$PostgresBin = 'C:/Program Files/PostgreSQL/18/bin',
    [string]$JavaHome = 'C:/Program Files/Java/jdk-21.0.12.1',
    [switch]$SkipBrowser,
    [switch]$SkipBackendTests
)
$ErrorActionPreference = 'Stop'
$backendRoot = Split-Path -Parent $PSScriptRoot
$frontendTarget = if ([IO.Path]::IsPathRooted($FrontendPath)) { $FrontendPath } else { Join-Path $backendRoot $FrontendPath }
$frontendRoot = (Resolve-Path -LiteralPath $frontendTarget).Path
$runRoot = Join-Path $frontendRoot ('.deploy-validation/drivers-local/run-' + [guid]::NewGuid().ToString('N'))
$dataRoot = Join-Path $runRoot 'postgres'
$buildRoot = Join-Path $backendRoot 'target/driver-verification'
New-Item -ItemType Directory -Path $runRoot -Force | Out-Null
function Get-FreeLocalPort {
    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
    $listener.Start()
    $port = $listener.LocalEndpoint.Port
    $listener.Stop()
    return $port
}
$postgresPort = Get-FreeLocalPort
$apiPort = Get-FreeLocalPort
$webPort = Get-FreeLocalPort
$started = $false
$apiProcess = $null
$exitCode = 1
$savedEnvironment = @{}
$environmentNames = @('JAVA_HOME', 'Path', 'SPRING_DATASOURCE_URL', 'SPRING_DATASOURCE_USERNAME', 'SPRING_DATASOURCE_PASSWORD', 'FLEET_TEST_DATABASE_URL', 'ADMIN_NAME', 'ADMIN_EMAIL', 'ADMIN_PASSWORD', 'ADMIN_SECTOR_NAME', 'JWT_SECRET', 'SERVER_PORT', 'CORS_ALLOWED_ORIGINS', 'FLEET_DRIVERS_API', 'FLEET_DRIVERS_WEB_PORT', 'FLEET_DRIVERS_STATE', 'FLEET_DRIVERS_RESULTS', 'VITE_API_PROXY_TARGET', 'VITE_API_URL', 'VITE_API_BASE_URL', 'SPRING_PROFILES_ACTIVE', 'SPRING_CONFIG_IMPORT', 'SPRING_FLYWAY_URL', 'SPRING_FLYWAY_USER', 'SPRING_FLYWAY_PASSWORD', 'MAIL_NOTIFICATIONS_ENABLED', 'PGHOST', 'PGPORT', 'PGUSER', 'PGPASSWORD', 'PGDATABASE', 'PGSERVICE', 'PGSERVICEFILE', 'PGOPTIONS')
foreach ($key in $environmentNames) { $savedEnvironment[$key] = [Environment]::GetEnvironmentVariable($key, 'Process') }
foreach ($key in @('FSPH_TEST_JDBC_URL', 'SPRING_APPLICATION_JSON', 'SPRING_CONFIG_LOCATION', 'SPRING_CONFIG_ADDITIONAL_LOCATION')) {
    $savedEnvironment[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
    [Environment]::SetEnvironmentVariable($key, $null, 'Process')
}
function Start-TestApi([string]$phase) {
    $jar = Join-Path $buildRoot 'target/fsph-fleet-management-0.0.1-SNAPSHOT.jar'
    $process = Start-Process -FilePath "$JavaHome/bin/java.exe" -ArgumentList @('-jar', ('"' + $jar + '"')) -WorkingDirectory $backendRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runRoot "api-$phase.log") -RedirectStandardError (Join-Path $runRoot "api-$phase-error.log")
    for ($attempt = 0; $attempt -lt 90; $attempt++) {
        if ($process.HasExited) { throw "API encerrou. Consulte $runRoot/api-$phase.log" }
        try {
            $response = Invoke-WebRequest -UseBasicParsing -Uri "$env:FLEET_DRIVERS_API/actuator/health" -TimeoutSec 2
            if ($response.StatusCode -eq 200) { return $process }
        } catch { Start-Sleep -Seconds 1 }
    }
    Stop-Process -Id $process.Id
    throw 'API local indisponível após o prazo de inicialização.'
}
try {
    $env:JAVA_HOME = $JavaHome
    $env:Path = "$JavaHome/bin;$env:Path"
    foreach ($key in @('PGHOST', 'PGPORT', 'PGUSER', 'PGPASSWORD', 'PGDATABASE', 'PGSERVICE', 'PGSERVICEFILE', 'PGOPTIONS', 'SPRING_PROFILES_ACTIVE', 'SPRING_CONFIG_IMPORT', 'SPRING_FLYWAY_URL', 'SPRING_FLYWAY_USER', 'SPRING_FLYWAY_PASSWORD', 'VITE_API_URL')) { [Environment]::SetEnvironmentVariable($key, $null, 'Process') }
    & "$PostgresBin/initdb.exe" -D $dataRoot -U fleet_test --auth-local=trust --auth-host=trust --encoding=UTF8 --locale=C *> (Join-Path $runRoot 'initdb.log')
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao inicializar PostgreSQL isolado.' }
    $postgresStart = Start-Process -FilePath "$PostgresBin/pg_ctl.exe" -ArgumentList @('-D', ('"' + $dataRoot + '"'), '-l', ('"' + (Join-Path $runRoot 'postgres.log') + '"'), '-o', ('"-h 127.0.0.1 -p ' + $postgresPort + ' -F"'), '-w', 'start') -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runRoot 'postgres-start.log') -RedirectStandardError (Join-Path $runRoot 'postgres-start-error.log')
    $postgresStart.WaitForExit()
    $started = $true
    & "$PostgresBin/pg_isready.exe" -h 127.0.0.1 -p $postgresPort -U fleet_test
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao iniciar PostgreSQL isolado.' }
    & "$PostgresBin/createdb.exe" -h 127.0.0.1 -p $postgresPort -U fleet_test fleet_test
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao criar banco isolado.' }
    & "$PostgresBin/psql.exe" -X -h 127.0.0.1 -p $postgresPort -U fleet_test -d fleet_test --csv -c "SELECT current_database() AS database, current_setting('server_version') AS server_version, current_setting('server_version_num') AS server_version_num" | Set-Content (Join-Path $runRoot 'postgres-version.csv') -Encoding UTF8
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao verificar versão do PostgreSQL isolado.' }
    $env:FLEET_TEST_DATABASE_URL = "jdbc:postgresql://127.0.0.1:$postgresPort/fleet_test"
    # Keep Maven classes separate from the IDE's incremental Java compiler output.
    New-Item -ItemType Directory -Path $buildRoot -Force | Out-Null
    foreach ($item in @('pom.xml', 'mvnw.cmd', '.mvn', 'src')) {
        Copy-Item -LiteralPath (Join-Path $backendRoot $item) -Destination $buildRoot -Recurse -Force
    }
    Push-Location -LiteralPath $buildRoot
    try {
        Write-Host 'Executando todos os testes do backend no banco isolado...'
        $ErrorActionPreference = 'Continue'
        $mavenArguments = @('-B', 'package')
        if ($SkipBackendTests) { $mavenArguments += '-DskipTests' }
        & .\mvnw.cmd @mavenArguments *> (Join-Path $runRoot 'backend-tests.log')
        $ErrorActionPreference = 'Stop'
        if ($LASTEXITCODE -ne 0) { throw "Testes/build falharam. Consulte $runRoot/backend-tests.log" }
    } finally { $ErrorActionPreference = 'Stop'; Pop-Location }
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
        $env:FLEET_DRIVERS_API = "http://127.0.0.1:$apiPort"
        $env:FLEET_DRIVERS_WEB_PORT = "$webPort"
        $env:FLEET_DRIVERS_STATE = Join-Path $runRoot 'browser-state.json'
        $env:FLEET_DRIVERS_RESULTS = Join-Path $runRoot 'browser-create-results.json'
        $env:VITE_API_PROXY_TARGET = $env:FLEET_DRIVERS_API
        $env:VITE_API_BASE_URL = '/api'
        $apiProcess = Start-TestApi 'before-restart'
        Push-Location -LiteralPath $frontendRoot
        try {
            & node node_modules/@playwright/test/cli.js test --config e2e/driver-persistence-local.config.ts --grep 'cadastro completo'
            if ($LASTEXITCODE -ne 0) { throw 'Aceite do cadastro pelo navegador falhou.' }
            Stop-Process -Id $apiProcess.Id
            $apiProcess.WaitForExit()
            $apiProcess = Start-TestApi 'after-restart'
            $env:FLEET_DRIVERS_RESULTS = Join-Path $runRoot 'browser-restart-results.json'
            & node node_modules/@playwright/test/cli.js test --config e2e/driver-persistence-local.config.ts --grep 'reinicio da aplicacao'
            if ($LASTEXITCODE -ne 0) { throw 'Aceite de persistência após reinício falhou.' }
        } finally { Pop-Location }
    }
    $exitCode = 0
} finally {
    if ($apiProcess -and !$apiProcess.HasExited) { Stop-Process -Id $apiProcess.Id; $apiProcess.WaitForExit() }
    if ($started) { & "$PostgresBin/pg_ctl.exe" -D $dataRoot -m fast -w stop }
    foreach ($key in $savedEnvironment.Keys) { [Environment]::SetEnvironmentVariable($key, $savedEnvironment[$key], 'Process') }
    Write-Host "Artefatos: $runRoot. Nenhum banco externo foi usado."
}
exit $exitCode
