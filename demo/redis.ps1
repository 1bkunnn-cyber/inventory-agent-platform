$redis=if($env:MMS_REDIS_EXE){$env:MMS_REDIS_EXE}else{'D:/mms/Redis-x64-3.0.504/redis-server.exe'}
$redisDir="$logs/redis-$database"
New-Item -Force -ItemType Directory $redisDir | Out-Null
Start-DemoProcess redis $redis '--bind 127.0.0.1 --port 16379 --maxmemory 96mb --appendonly yes' $redisDir
