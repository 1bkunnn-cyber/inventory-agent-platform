"""Check all app targets, dashboard provisioning and the Grafana-to-Prometheus path."""
import base64
import json
import os
import time
import urllib.request

credentials = "admin:" + os.environ["GRAFANA_PASSWORD"]
headers = {"Authorization": "Basic " + base64.b64encode(credentials.encode()).decode()}


def read(path):
    request = urllib.request.Request("http://127.0.0.1:23000/api/" + path, headers=headers)
    with urllib.request.urlopen(request, timeout=5) as response:
        return json.load(response)


for attempt in range(30):
    try:
        panels = read("dashboards/uid/mms-ops")["dashboard"]["panels"]
        result = read("datasources/proxy/uid/mms-prom/api/v1/query?query=sum%28up%7Bjob%3D%22mms%22%7D%29")
        agent = read("dashboards/uid/mms-agent")["dashboard"]["panels"]
        recovery = read("dashboards/uid/flow-recovery")["dashboard"]["panels"]
        if len(recovery) == 6 and len(agent) == 6 and len(panels) == 8 and float(result["data"]["result"][0]["value"][1]) == 4:
            print("Grafana: 8 platform, 6 recovery and 6 assistant panels and 4 live Prometheus targets")
            break
    except (OSError, KeyError, IndexError, ValueError) as exc:
        print(type(exc).__name__)
    time.sleep(2)
else:
    raise RuntimeError("Monitoring did not become ready")
