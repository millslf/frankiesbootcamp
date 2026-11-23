<#
.SYNOPSIS
  Stops the test server started by start-test-server.ps1. Does not touch your normal local WildFly.
#>
param(
    [string]$BaseDir = "C:\TFS\wildfly-test-base"
)

$info = Join-Path $BaseDir 'start-info.txt'
if (-not (Test-Path $info)) { Write-Host "No test server info found in $BaseDir (nothing to stop)."; exit 0 }
$values = @{}
Get-Content $info | ForEach-Object { $k, $v = $_ -split '=', 2; $values[$k] = $v }
$cli = Join-Path $env:WILDFLY_HOME 'bin\jboss-cli.bat'

& $cli --connect --controller="localhost:$($values['mgmt'])" --command=":shutdown" 2>&1 | Out-Null
Start-Sleep -Seconds 4
$proc = Get-Process -Id ([int]$values['pid']) -ErrorAction SilentlyContinue
if ($proc) { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue }
Write-Host "Test server on port $($values['port']) stopped."
