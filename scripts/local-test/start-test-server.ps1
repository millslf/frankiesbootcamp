<#
.SYNOPSIS
  Builds the app and runs it in TEST MODE on your own PC: a separate copy of WildFly, its own test database, a fake
  Strava, and emails only to addresses you allow. Your normal local WildFly and databases are never touched.

.DESCRIPTION
  Needs (as environment variables in the shell you run this from; they are never written to disk or the repo):
    AUTH0_DOMAIN, AUTH0_CLIENT_ID, AUTH0_CLIENT_SECRET        a TEST Auth0 application (see docs/ops/local-test-server.md)
  Optional:
    BOOTCAMP_TEST_EMAIL_ALLOWLIST   comma separated addresses that may receive real email, e.g. you+fbc1@gmail.com
    MAILGUN_API_KEY, MAILGUN_DOMAIN, MAILGUN_FROM              only used for addresses on the allowlist
    OPENAI_API_KEY                                             for the AI messages

  Use -DummyAuth0 to start without Auth0 (logins will not work) for a smoke test of the fake Strava and the database.

.EXAMPLE
  scripts\local-test\start-test-server.ps1
  scripts\local-test\start-test-server.ps1 -ResetDatabase     # start from an empty test database
#>
param(
    [int]$Port = 8081,
    [string]$BaseDir = "C:\TFS\wildfly-test-base",
    [string]$DbName = "stravainfo_test",
    [switch]$SkipBuild,
    [switch]$ResetDatabase,
    [switch]$DummyAuth0
)

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path

function Fail($message) { Write-Host "STOPPED: $message" -ForegroundColor Red; exit 1 }

# ---- safety: this script may only ever touch a test-looking database
if ($DbName -notmatch '(?i)test|uat') { Fail "DbName '$DbName' must contain 'test' or 'uat'. This script refuses to point at a real database." }
if (-not $env:WILDFLY_HOME) { Fail "WILDFLY_HOME is not set." }
$wildfly = $env:WILDFLY_HOME
$sourceConfig = Join-Path $wildfly 'standalone\configuration'
if (-not (Test-Path (Join-Path $sourceConfig 'standalone.xml'))) { Fail "No standalone.xml under $sourceConfig." }

# ---- Auth0 settings (environment only)
if ($DummyAuth0) {
    $env:AUTH0_DOMAIN = 'dummy.invalid'; $env:AUTH0_CLIENT_ID = 'dummy'; $env:AUTH0_CLIENT_SECRET = 'dummy-secret-0000'
    Write-Host "Using dummy Auth0 settings: you will NOT be able to log in, but the fake Strava and database work." -ForegroundColor Yellow
}
$missing = @('AUTH0_DOMAIN', 'AUTH0_CLIENT_ID', 'AUTH0_CLIENT_SECRET') | Where-Object { -not (Get-Item "Env:$_" -ErrorAction SilentlyContinue).Value }
if ($missing) { Fail "Set these environment variables first (a TEST Auth0 app, see docs\ops\local-test-server.md): $($missing -join ', ')" }

# ---- build
$war = Join-Path $repo 'target\bootcamp.war'
if (-not $SkipBuild) {
    Write-Host "== Building (tests are run separately: mvn test)" -ForegroundColor Cyan
    Push-Location $repo
    try { & mvn -q -DskipTests package; if ($LASTEXITCODE -ne 0) { Fail "Maven build failed." } } finally { Pop-Location }
}
if (-not (Test-Path $war)) { Fail "$war not found. Run without -SkipBuild." }

# ---- a separate server folder, so your normal WildFly is untouched
Write-Host "== Preparing the test server folder $BaseDir" -ForegroundColor Cyan
foreach ($dir in 'configuration', 'deployments', 'data', 'log', 'tmp') { New-Item -ItemType Directory -Force (Join-Path $BaseDir $dir) | Out-Null }
Copy-Item "$sourceConfig\*" (Join-Path $BaseDir 'configuration') -Recurse -Force
$xmlPath = Join-Path $BaseDir 'configuration\standalone.xml'
$xml = Get-Content $xmlPath -Raw
$sourceDb = [regex]::Match($xml, "jdbc:mysql://localhost:3306/([A-Za-z0-9_]+)").Groups[1].Value
# point the app's datasource at the TEST database (created on first use)
$xml = [regex]::Replace($xml, 'jdbc:mysql://localhost:3306/[A-Za-z0-9_]+', "jdbc:mysql://localhost:3306/${DbName}?createDatabaseIfNotExist=true")
# drop the copied system properties (they include the real Strava verify token); test mode sets its own on the command line
$xml = [regex]::Replace($xml, '(?s)<system-properties>.*?</system-properties>', '')
# drop the copied record of YOUR app's deployment (it points at content that does not exist in this separate folder)
$xml = [regex]::Replace($xml, '(?s)<deployments>.*?</deployments>', '')
Set-Content $xmlPath $xml -Encoding UTF8
if ($xml -notmatch [regex]::Escape($DbName)) { Fail "Could not point the datasource at $DbName in the copied standalone.xml." }

# ---- the test database: separate from your real one, and cloned from its STRUCTURE only (no data is copied)
# (the app cannot create the base tables such as `athletes` on an empty database, so it needs this starting point)
$mysqlBin = 'C:\Program Files\MySQL\MySQL Server 9.1\bin'
$mysql = Join-Path $mysqlBin 'mysql.exe'
$mysqldump = Join-Path $mysqlBin 'mysqldump.exe'
$stravaBlock = [regex]::Match($xml, '(?s)<datasource jndi-name="java:jboss/strava".*?</datasource>').Value
$login = [regex]::Match($stravaBlock, '<security user-name="([^"]*)" password="([^"]*)"')
if (-not $login.Success -or -not (Test-Path $mysql) -or -not (Test-Path $mysqldump)) { Fail "Cannot prepare the test database automatically (mysql tools or the datasource login were not found)." }
if ($sourceDb -eq $DbName) { Fail "The source database and the test database are the same ($DbName)." }
$env:MYSQL_PWD = $login.Groups[2].Value
try {
    $user = $login.Groups[1].Value
    if ($ResetDatabase) {
        Write-Host "== Dropping the test database $DbName" -ForegroundColor Cyan
        & $mysql -u $user -e "DROP DATABASE IF EXISTS ``$DbName``"
        if ($LASTEXITCODE -ne 0) { Fail "Dropping the test database failed (check the MySQL login in the copied standalone.xml)." }
    }
    & $mysql -u $user -e "CREATE DATABASE IF NOT EXISTS ``$DbName`` CHARACTER SET utf8mb4"
    if ($LASTEXITCODE -ne 0) { Fail "Creating the test database failed." }
    $hasBase = & $mysql -u $user -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$DbName' AND table_name='athletes'"
    if ($LASTEXITCODE -ne 0) { Fail "Could not inspect the test database." }
    if ("$hasBase".Trim() -eq '0') {
        Write-Host "== Copying the table structure (no data) of '$sourceDb' into '$DbName'" -ForegroundColor Cyan
        cmd /c "`"$mysqldump`" -u $user --no-data --skip-triggers --skip-routines --skip-events $sourceDb | `"$mysql`" -u $user $DbName"
        if ($LASTEXITCODE -ne 0) { Fail "Copying the table structure failed." }
    }
} finally { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue }

# ---- deploy
Remove-Item (Join-Path $BaseDir 'deployments\*') -Force -ErrorAction SilentlyContinue
Copy-Item $war (Join-Path $BaseDir 'deployments\bootcamp.war') -Force

# ---- start (bound to this PC only)
$mgmt = $Port + 1910
$https = $Port + 363
$base = "http://localhost:$Port"
$javaArgs = @(
    "-Djboss.server.base.dir=$BaseDir",
    "-Djboss.bind.address=127.0.0.1",
    "-Djboss.http.port=$Port", "-Djboss.https.port=$https", "-Djboss.management.http.port=$mgmt",
    "-DBOOTCAMP_TEST_MODE=true",
    "-DBOOTCAMP_ACTIVITY_MODE=PERSISTENT",
    "-DBOOTCAMP_COMPETITION_CREATORS=*",          # test users are not on the real creators list; the usual limits still apply
    "-DSTRAVA_API_BASE=$base/test-strava/v3",
    "-DSTRAVA_AUTHORIZE_URL=$base/test-strava/authorize",
    "-DAUTH0_BASE_URL=$base"
)
if ($env:BOOTCAMP_TEST_EMAIL_ALLOWLIST) { $javaArgs += "-DBOOTCAMP_TEST_EMAIL_ALLOWLIST=$($env:BOOTCAMP_TEST_EMAIL_ALLOWLIST)" }

Write-Host "== Starting the test server on $base" -ForegroundColor Cyan
$console = Join-Path $BaseDir 'console.log'
$proc = Start-Process -FilePath (Join-Path $wildfly 'bin\standalone.bat') -ArgumentList $javaArgs -PassThru -WindowStyle Minimized `
    -RedirectStandardOutput $console -RedirectStandardError (Join-Path $BaseDir 'console-err.log')
Set-Content (Join-Path $BaseDir 'start-info.txt') "port=$Port`nmgmt=$mgmt`npid=$($proc.Id)"

$deadline = (Get-Date).AddMinutes(4)
$up = $false
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 3
    $serverLog = Join-Path $BaseDir 'log\server.log'
    if ((Test-Path $serverLog) -and (Select-String -Path $serverLog -Pattern 'Refusing to start' -Quiet)) { Fail "The app refused to start in test mode. See $serverLog" }
    if (Test-Path (Join-Path $BaseDir 'deployments\bootcamp.war.failed')) { Fail "The deployment failed. See $BaseDir\log\server.log" }
    try {
        $code = (Invoke-WebRequest -Uri "$base/" -UseBasicParsing -TimeoutSec 5 -MaximumRedirection 0 -ErrorAction Stop).StatusCode
        $up = $true; break
    } catch {
        if ($_.Exception.Response) { $up = $true; break }      # any HTTP answer (even a redirect) means it is up
    }
}
if (-not $up) { Fail "The server did not answer within 4 minutes. See $BaseDir\log\server.log and $console" }

Write-Host ""
Write-Host "TEST SERVER IS UP: $base" -ForegroundColor Green
Write-Host "  fake Strava authorize page : $base/test-strava/authorize?redirect_uri=$base/api/Auth"
Write-Host "  logs                       : $BaseDir\log\server.log"
Write-Host "  stop it with               : scripts\local-test\stop-test-server.ps1"
if (-not $DummyAuth0) {
    Write-Host "  Auth0 must allow the callback $base/auth/external/callback and logout/origin $base/"
}
if ($env:BOOTCAMP_TEST_EMAIL_ALLOWLIST) { Write-Host "  emails are sent ONLY to: $($env:BOOTCAMP_TEST_EMAIL_ALLOWLIST)" } else { Write-Host "  emails: none are sent (BOOTCAMP_TEST_EMAIL_ALLOWLIST is not set)" }
