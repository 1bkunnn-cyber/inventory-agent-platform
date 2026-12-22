$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$logs=Join-Path $root 'logs/portfolio'
New-Item -Force -ItemType Directory $logs | Out-Null
if(!$env:MMS_DB_PASSWORD -and (Test-Path "$logs/db.dpapi")){
    $secure=Get-Content "$logs/db.dpapi" | ConvertTo-SecureString
    $env:MMS_DB_PASSWORD=[Net.NetworkCredential]::new('',$secure).Password
}
if(!$env:MMS_DB_PASSWORD){throw 'Set MMS_DB_PASSWORD for your local MySQL 8 server.'}
if(!$env:MMS_DB_USER){$env:MMS_DB_USER='root'}
