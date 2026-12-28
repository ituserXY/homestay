# Start only the API in the foreground. MySQL must already be running.
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (Test-Path .local/runtime.env) {
    foreach ($line in Get-Content .local/runtime.env) {
        $key,$value=$line.Split('=',2)
        if ($key -in 'DB_PASSWORD','JWT_SECRET','DEMO_MODE','PORT','WX_APP_ID','WX_APP_SECRET') {
            [Environment]::SetEnvironmentVariable($key,$value,'Process')
        }
    }
}
$java='java'
if (Test-Path '.local/jdk17*/bin/java.exe') {
    $java=(Resolve-Path '.local/jdk17*/bin/java.exe').Path
}
if (!$env:PORT) {$env:PORT='18080'}
Set-Location homestay-server
& $java '-Dfile.encoding=UTF-8' -jar target/homestay-1.0.jar
