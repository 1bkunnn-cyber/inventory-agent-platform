param([switch]$SkipBuild,[switch]$Verify,[switch]$Monitor,[int]$MaterialQps=800,[switch]$LocalModel,[switch]$IndependentReviewer)
if($IndependentReviewer -and !$LocalModel){throw "IndependentReviewer requires LocalModel"}
# Keep model credentials out of build tools, web processes and unrelated services.
$aiEnvironment=@{}
foreach($key in 'FLOW_MCP_ROUTES_JSON','FLOW_MCP_WAREHOUSE_TOKEN','FLOW_MCP_TOKEN','MMS_AI_URL','MMS_AI_MODEL','MMS_AI_SYNTHETIC','MMS_AI_BACKUP_URL','MMS_AI_BACKUP_MODEL','MMS_AI_BACKUP_KEY','MMS_AI_KEY','MMS_LOCAL_AI_KEY','LLAMA_API_KEY'){
    $aiEnvironment[$key]=[Environment]::GetEnvironmentVariable($key)
    [Environment]::SetEnvironmentVariable($key,$null)
}
$routeKeys=@(Get-ChildItem Env: | Where-Object Name -Match '^MMS_AI_.+_(URL|MODEL|KEY)$' | Select-Object -ExpandProperty Name)
if($IndependentReviewer){
    $routeKeys+=@('MMS_AI_REVIEWER_URL','MMS_AI_REVIEWER_KEY','MMS_AI_REVIEWER_MODEL','MMS_AI_REVIEW_URL','MMS_AI_REVIEW_KEY','MMS_AI_REVIEW_MODEL')
}
foreach($key in ($routeKeys | Sort-Object -Unique)){
    $aiEnvironment[$key]=[Environment]::GetEnvironmentVariable($key)
    [Environment]::SetEnvironmentVariable($key,$null)
}
try {
. "$PSScriptRoot/env.ps1"
$ports=[ordered]@{'user-service'=18081;'system-service'=18082;'material-service'=18083;gateway=19999}
$needed=@($ports.Values)+15173+16379+18765
$carrierPython=Join-Path $root 'logs/mcp-env/Scripts/python.exe'
$useCarrier=(!$env:FLOW_MCP_ENDPOINT -and (Test-Path $carrierPython))
if($useCarrier){$needed+=18779}
$useWarehouse=(!$env:FLOW_MCP_WAREHOUSE_ENDPOINT -and (Test-Path $carrierPython))
if($useWarehouse){$needed+=18780;$warehouseKey=[guid]::NewGuid().ToString('N')}
if($Monitor){$needed+=@(19090,13000)}
if($IndependentReviewer){$needed+=18777}
foreach($port in $needed){
    if(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue){throw "Port $port occupied. Stop the previous demo first."}
}
$env:FLOW_DEMO_REGISTRATION="true"
$env:MMS_VERIFY=if($Verify){"1"}else{"0"}
$database=if($Verify){"mms_portfolio_v2"}else{"mms_showcase_v2"}
python "$PSScriptRoot/db.py"
if($LASTEXITCODE){throw 'Database setup failed'}
python "$PSScriptRoot/migrate.py"
if($LASTEXITCODE){throw "Migration failed"}
$app="$root/material-management-system-app"
$web="$root/material-management-system-vue"
if(!$SkipBuild){
    Push-Location $app
    try {
        mvn.cmd -B clean package *> "$logs/build.log"
        if($LASTEXITCODE){throw "Maven failed, see $logs/build.log"}
    } finally {Pop-Location}
}
if(!(Test-Path "$web/node_modules/vite") -or !(Test-Path "$web/node_modules/unplugin-vue-components")){
    Push-Location $web
    try {npm.cmd ci; if($LASTEXITCODE){throw 'npm ci failed'}} finally {Pop-Location}
}
function Start-DemoProcess($name,$exe,$parameters,$dir){
    $proc=Start-Process -FilePath $exe -ArgumentList $parameters -WorkingDirectory $dir -WindowStyle Hidden -PassThru -RedirectStandardOutput "$logs/$name.log" -RedirectStandardError "$logs/$name.err.log"
    "$($proc.Id) $($proc.StartTime.ToUniversalTime().Ticks)" | Add-Content "$logs/processes.txt"
}
$env:VITE_API_BASE_URL='http://127.0.0.1:19999/api'
$dbPassword=$env:MMS_DB_PASSWORD
$env:MMS_DB_PASSWORD=$null
if($useCarrier){
    Start-DemoProcess carrier $carrierPython '-B server.py' "$root/ai/carrier"
    $listening=$false
    for($i=0;$i -lt 30;$i++){
        $client=[Net.Sockets.TcpClient]::new()
        try{$client.Connect('127.0.0.1',18779);$listening=$true}catch{}finally{$client.Dispose()}
        if($listening){break}
        Start-Sleep -Milliseconds 500
    }
    if(!$listening){throw 'Check carrier.err.log and ai/mcp/requirements.txt'}
}
if($useWarehouse){
    $env:FLOW_MCP_WAREHOUSE_TOKEN=$warehouseKey
    try {Start-DemoProcess warehouse $carrierPython '-B warehouse.py' "$root/ai/carrier"}
    finally {$env:FLOW_MCP_WAREHOUSE_TOKEN=$null}
}
if($LocalModel){
    $modelDir=Join-Path $root 'logs/llm'
    $server=Join-Path $modelDir 'llama-server.exe'
    $model='Qwen_Qwen3-1.7B-Q4_K_M.gguf'
    $localUrl='http://127.0.0.1:18766'
    $localKey=$aiEnvironment['MMS_LOCAL_AI_KEY']
    $listener=@(Get-NetTCPConnection -LocalPort 18766 -State Listen -ErrorAction SilentlyContinue)
    if($listener.Count){
        if($listener.Count -ne 1 -or $listener[0].LocalAddress -ne '127.0.0.1' -or
            (Get-Process -Id $listener[0].OwningProcess).Path -ne $server){
            throw 'Port 18766 is not owned by the expected local llama-server.'
        }
        Write-Output 'Reusing existing llama-server (not managed by this launch).'
    }else{
        if(!(Test-Path -LiteralPath $server) -or !(Test-Path -LiteralPath "$modelDir/$model")){
            throw 'Missing local model. Run python demo/fetch-model.py first.'
        }
        if(!$localKey){$localKey=[guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')}
        $env:LLAMA_API_KEY=$localKey
        try {
            Start-DemoProcess llama $server "-m $model --host 127.0.0.1 --port 18766 --alias local-qwen3 --jinja --reasoning off -ngl 12 -t 2 -c 4096 -np 1" $modelDir
        } finally {$env:LLAMA_API_KEY=$null}
    }
    $headers=@{}
    if($localKey){$headers.Authorization="Bearer $localKey"}
    $until=(Get-Date).AddSeconds(120)
    do {
        try {
            $models=Invoke-RestMethod "$localUrl/v1/models" -Headers $headers -TimeoutSec 3 -NoProxy -MaximumRedirection 0
            $ready=$models.data.id -contains 'local-qwen3'
        }catch{
            if($_.Exception.Response.StatusCode -in 401,403){throw 'Check MMS_LOCAL_AI_KEY for the existing llama-server.'}
            $ready=$false
        }
        if(!$ready){Start-Sleep -Seconds 2}
    }until($ready -or (Get-Date) -gt $until)
    if(!$ready){throw "local-qwen3 unavailable. Check $logs/llama.err.log and port 18766."}
    if($IndependentReviewer){
        $reviewFile='Qwen3-4B-Instruct-2507-Q4_K_M.gguf'
        if(!(Test-Path "$modelDir/$reviewFile")){throw 'Run python demo/fetch-reviewer.py first'}
        $reviewKey=[guid]::NewGuid().ToString('N')
        $env:LLAMA_API_KEY=$reviewKey
        try {
            Start-DemoProcess reviewer $server "-m $reviewFile --host 127.0.0.1 --port 18777 --alias local-reviewer --jinja --reasoning off -ngl 10 -c 4096 -np 1" $modelDir
        } finally {$env:LLAMA_API_KEY=$null}
        $ready=$false
        for($i=0;$i -lt 60;$i++){
            try {
                $ready=(Invoke-RestMethod 'http://127.0.0.1:18777/health' -Headers @{Authorization="Bearer $reviewKey"} -TimeoutSec 2).status -eq 'ok'
            }catch{$ready=$false}
            if($ready){break}
            Start-Sleep -Seconds 1
        }
        if(!$ready){throw 'Check reviewer.err.log'}
    }
    if(!$localKey){Write-Warning 'Existing local model has no API key. Only use synthetic demo data.'}
    $warmup=@{model='local-qwen3';messages=@(@{role='user';content='Reply OK'});max_tokens=4} | ConvertTo-Json -Depth 5
    Invoke-RestMethod "$localUrl/v1/chat/completions" -Method Post -Body $warmup -ContentType 'application/json' -Headers $headers -TimeoutSec 90 -NoProxy -MaximumRedirection 0 | Out-Null
    Write-Output 'local-qwen3 UP'
}
# The frontend must not inherit backend credentials.
$python="python.exe"
if($LocalModel -and (Test-Path "$root/logs/flowmind/venv/Scripts/python.exe") -and (Test-Path "$root/logs/flowmind/encoder/model_quantized.onnx")){
    $python="$root/logs/flowmind/venv/Scripts/python.exe"
    & $python -c 'import numpy,tokenizers,onnxruntime'
    if($LASTEXITCODE){throw 'Install ai/knowledge/requirements.txt into logs/flowmind/venv'}
    $env:FLOW_ENCODER="$root/logs/flowmind/encoder"
}
$priorIndex=$env:FLOW_INDEX_PATH
$env:FLOW_INDEX_PATH="$logs/$database.sqlite3"
try { Start-DemoProcess knowledge $python 'search.py' "$root/ai/knowledge" }
finally { $env:FLOW_ENCODER=$null; $env:FLOW_INDEX_PATH=$priorIndex }
$ready=$false
for($attempt=0;$attempt -lt 30;$attempt++){
    try { $null=Invoke-RestMethod http://127.0.0.1:18765/health -TimeoutSec 2 -ErrorAction Stop; $ready=$true; break }
    catch { Start-Sleep -Seconds 1 }
}
if(!$ready){throw 'Knowledge service is not ready. Check logs/portfolio.'}
Start-DemoProcess vue npm.cmd 'run dev -- --host 127.0.0.1 --port 15173 --strictPort' $web
. "$PSScriptRoot/redis.ps1"
if($Monitor){. "$PSScriptRoot/monitor.ps1"
    $env:GF_SECURITY_ADMIN_PASSWORD=$null
}
$env:MMS_DB_PASSWORD=$dbPassword
$env:JWT_SECRET=[guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')
$env:SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:3306/${database}?serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true"
$env:SPRING_DATASOURCE_USERNAME=$env:MMS_DB_USER
$settings=@(
'--server.address=127.0.0.1'
'--spring.jpa.hibernate.ddl-auto=none'
'--spring.cloud.nacos.discovery.enabled=false'
'--spring.cloud.sentinel.enabled=false'
'--spring.data.redis.database=0'
'--spring.data.redis.port=16379'
'--spring.data.redis.host=127.0.0.1'
'--mms.events.enabled=true'
'--management.endpoints.web.exposure.include=health,info,prometheus'
"--mms.material-qps=$MaterialQps"
'--spring.cache.type=none'
'--management.health.redis.enabled=false'
'--spring.cloud.discovery.client.simple.instances.mms-user-service[0].uri=http://127.0.0.1:18081'
'--spring.cloud.discovery.client.simple.instances.mms-system-service[0].uri=http://127.0.0.1:18082'
'--spring.cloud.discovery.client.simple.instances.mms-material-service[0].uri=http://127.0.0.1:18083'
)
foreach($name in $ports.Keys){
    $dir="$app/mms-$name"
    $built=Get-Item "$dir/target/*-boot.jar" -ErrorAction Stop
    $jar=Copy-Item $built.FullName "$logs/$name.jar" -Force -PassThru
    $params='-Xms64m -Xmx320m -XX:ActiveProcessorCount=4 -jar "'+$jar.FullName+'" '+($settings -join ' ')+' --server.port='+$ports[$name]
    if($name -eq 'material-service'){
        $env:FLOW_MCP_ROUTES_JSON=$aiEnvironment['FLOW_MCP_ROUTES_JSON']
        $env:FLOW_MCP_TOKEN=$aiEnvironment['FLOW_MCP_TOKEN']
        $env:FLOW_MCP_WAREHOUSE_TOKEN=$aiEnvironment['FLOW_MCP_WAREHOUSE_TOKEN']
        if($useWarehouse){
            $env:FLOW_MCP_WAREHOUSE_TOKEN=$warehouseKey
            $params+=' --FLOW_MCP_WAREHOUSE_ENDPOINT=http://127.0.0.1:18780/mcp'
        }
        if($useCarrier){$params+=' --FLOW_MCP_ENDPOINT=http://127.0.0.1:18779/mcp'}
        if(!$LocalModel){
            foreach($key in $routeKeys){[Environment]::SetEnvironmentVariable($key,$aiEnvironment[$key])}
        }
        if($IndependentReviewer){
            foreach($role in 'REVIEWER','REVIEW'){
                [Environment]::SetEnvironmentVariable("MMS_AI_${role}_URL",'http://127.0.0.1:18777/v1/chat/completions')
                [Environment]::SetEnvironmentVariable("MMS_AI_${role}_MODEL",'local-reviewer')
                [Environment]::SetEnvironmentVariable("MMS_AI_${role}_KEY",$reviewKey)
            }
        }
        if($LocalModel){
            $env:MMS_AI_URL="$localUrl/v1/chat/completions"
            $env:MMS_AI_MODEL='local-qwen3'
            $env:MMS_AI_SYNTHETIC='true'
            $env:MMS_AI_KEY=$localKey
        }else{
            foreach($key in 'MMS_AI_URL','MMS_AI_MODEL','MMS_AI_SYNTHETIC','MMS_AI_BACKUP_URL','MMS_AI_BACKUP_MODEL','MMS_AI_BACKUP_KEY','MMS_AI_KEY'){
                [Environment]::SetEnvironmentVariable($key,$aiEnvironment[$key])
            }
        }
    }
    if($name -eq 'material-service' -and !$env:MMS_AI_SYNTHETIC){$env:MMS_AI_SYNTHETIC='false'}
    try {Start-DemoProcess $name java.exe $params $dir}
    finally {
        foreach($key in $aiEnvironment.Keys){[Environment]::SetEnvironmentVariable($key,$null)}
    }
}
$deadline=(Get-Date).AddSeconds(120)
foreach($port in $ports.Values){
    do{
        try{$up=(Invoke-RestMethod "http://127.0.0.1:$port/actuator/health" -TimeoutSec 3).status -eq 'UP'}catch{$up=$false}
        if(!$up){Start-Sleep -Seconds 2}
        if((Get-Date) -gt $deadline){throw "Check $port logs in $logs"}
    }until($up)
    Write-Output "$port UP"
}
Invoke-WebRequest 'http://127.0.0.1:15173/' -UseBasicParsing | Out-Null
if($Monitor){
    $until=(Get-Date).AddSeconds(45)
    do {
        try{
            $targets=(Invoke-RestMethod http://127.0.0.1:19090/api/v1/targets -TimeoutSec 3).data.activeTargets
            $board=(Invoke-RestMethod http://127.0.0.1:13000/api/dashboards/uid/mms-ops -TimeoutSec 3).dashboard
            $ready=(@($targets | Where-Object health -EQ up).Count -eq 4 -and $board.panels.Count -eq 8)
        }catch{$ready=$false}
        if(!$ready){Start-Sleep -Seconds 2}
    }until($ready -or (Get-Date) -gt $until)
    if(!$ready){throw "Monitor readiness failed. Check $logs"}
}
Write-Output 'http://127.0.0.1:15173/'
} finally {
    foreach($key in $aiEnvironment.Keys){[Environment]::SetEnvironmentVariable($key,$aiEnvironment[$key])}
}
