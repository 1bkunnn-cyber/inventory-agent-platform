$ops="$root/ops"
$prom=if($env:PROMETHEUS_HOME){$env:PROMETHEUS_HOME}else{'D:/mms/prometheus-3.5.0.windows-amd64'}
$grafana=if($env:GRAFANA_HOME){$env:GRAFANA_HOME}else{'D:/mms/grafana-12.3.0'}
Start-DemoProcess prometheus "$prom/prometheus.exe" "--config.file=`"$ops/prometheus-local.yml`" --web.listen-address=127.0.0.1:19090 --storage.tsdb.path=`"$logs/prom-$database`" --storage.tsdb.retention.time=2d" $logs
$env:GF_PATHS_DATA="$logs/grafana"
$env:GF_PATHS_LOGS="$logs/grafana/logs"
$env:GF_PATHS_PLUGINS="$logs/grafana/plugins"
$env:GF_PATHS_PROVISIONING="$ops/grafana/provisioning"
$env:GF_SERVER_HTTP_ADDR='127.0.0.1'
$env:GF_SERVER_HTTP_PORT='13000'
$env:GF_AUTH_ANONYMOUS_ENABLED='true'
$env:GF_AUTH_ANONYMOUS_ORG_ROLE='Viewer'
$env:GF_SECURITY_ADMIN_PASSWORD=[guid]::NewGuid().ToString('N')
$env:GF_ANALYTICS_REPORTING_ENABLED='false'
$env:GF_PLUGINS_PREINSTALL_DISABLED='true'
$env:MMS_PROM_URL='http://127.0.0.1:19090'
$env:MMS_BOARDS="$ops/grafana/boards"
Start-DemoProcess grafana "$grafana/bin/grafana.exe" "server --homepath=`"$grafana`"" $logs
Write-Output 'http://127.0.0.1:13000/d/mms-ops'
