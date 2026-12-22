"""Exercise an isolated two-replica Nacos Compose project. Run from the repository root."""
import json
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from threading import Event
from urllib.error import HTTPError
from http.client import IncompleteRead
from pathlib import Path
import subprocess
import time
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
COMPOSE = ["docker", "compose", "-f", "compose.yaml", "-f", "compose.nacos.yaml"]
API = "http://127.0.0.1:25173/api/"


def run(*args, timeout=20):
    return subprocess.run(args, cwd=ROOT, text=True, stdout=subprocess.PIPE,
                          check=True, timeout=timeout).stdout.strip()


def wait(label, probe, timeout=120):
    deadline = time.monotonic() + timeout
    attempts = 0
    while True:
        attempts += 1
        try:
            result = probe()
            if result:
                print(f"{label}: {attempts} attempt(s)", flush=True)
                return result
            reason = "not ready"
        except (OSError, IncompleteRead, ValueError, KeyError, subprocess.SubprocessError, RuntimeError) as error:
            reason = str(error)
        if time.monotonic() >= deadline:
            raise RuntimeError(f"{label}: {reason}")
        time.sleep(2)


def replicas():
    ids = run(*COMPOSE, "ps", "--status", "running", "-q", "material").splitlines()
    if len(ids) != 2:
        raise RuntimeError(f"Expected two running material instances, got {len(ids)}")
    result = {}
    for cid in ids:
        ip = run("docker", "inspect", "-f",
                 "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}", cid)
        if not ip or ip in result:
            raise RuntimeError("Missing or duplicate material IP")
        result[ip] = cid
    return result


def registered(expected):
    data = json.loads(run(*COMPOSE, "exec", "-T", "gateway", "curl", "-fsS", "--max-time", "5",
                          "http://nacos:8848/nacos/v1/ns/instance/list?serviceName=mms-material-service&healthyOnly=true"))
    hosts = sorted((h["ip"], h["port"]) for h in data["hosts"] if h["healthy"] and h["enabled"])
    wanted = sorted((ip, 18083) for ip in expected)
    if hosts != wanted:
        raise RuntimeError(f"Nacos {hosts}, expected {wanted}")
    print("Nacos healthy endpoints", hosts, flush=True)
    return True


def count(cid):
    metrics = run("docker", "exec", cid, "curl", "-fsS", "--max-time", "5",
                  "http://localhost:18083/actuator/prometheus")
    return sum(float(line.split()[1]) for line in metrics.splitlines()
               if line.startswith("http_server_requests_seconds_count{")
               and 'uri="/api/materials/page"' in line and 'status="200"' in line)


def api(path, token=None):
    req = urllib.request.Request(API + path)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    else:
        req.add_header("Content-Type", "application/json")
        req.data = json.dumps({"username": "manager", "password": "Demo2026!"}).encode()
    with urllib.request.urlopen(req, timeout=5) as response:
        body = json.load(response)
    if body.get("code") != 200 or not body.get("data"):
        raise RuntimeError(f"Gateway returned no data for {path}")
    return body["data"]


def exercise(nodes, token):
    start = {ip: count(cid) for ip, cid in nodes.items()}
    for _ in range(12):
        page = api("materials/page?page=1&size=1", token)
        if page["total"] < 1 or len(page["records"]) != 1:
            raise RuntimeError("Missing seeded inventory")
        time.sleep(0.15)
    hits = {ip: count(cid) - start[ip] for ip, cid in nodes.items()}
    if min(hits.values()) < 1 or sum(hits.values()) < 12:
        raise RuntimeError(f"Gateway did not reach every replica: {hits}")
    print("12 consecutive successful gateway reads, per-IP counter deltas", hits, flush=True)
    return True


def observe(token, finished):
    """Count user-visible results while discovery converges, including transient errors."""
    counts = Counter()
    start = time.monotonic()
    last_error = None
    while not finished.is_set() and time.monotonic() - start < 180:
        try:
            page = api("materials/page?page=1&size=1", token)
            status = "200" if len(page["records"]) == 1 else "bad-page"
        except HTTPError as exc:
            status = str(exc.code)
        except (OSError, IncompleteRead, ValueError, KeyError, RuntimeError) as exc:
            status = type(exc).__name__
        counts[status] += 1
        if status != "200":
            last_error = round(time.monotonic() - start, 3)
        finished.wait(0.25)
    print("Crash window HTTP outcomes", dict(counts), "last error at seconds", last_error, flush=True)
    if not counts["200"]:
        raise RuntimeError("No successful reads recorded during crash exercise")
    return counts


def cycle(nodes, token, abrupt):
    nodes = dict(nodes)
    ip = sorted(nodes)[-1 if abrupt else 0]
    victim = nodes.pop(ip)
    print("Killing material" if abrupt else "Stopping material", ip, victim[:12], flush=True)
    started = time.monotonic()
    finished = Event()
    with ThreadPoolExecutor(max_workers=1) as pool:
        observer = pool.submit(observe, token, finished) if abrupt else None
        try:
            if abrupt:
                run("docker", "kill", "--signal=KILL", victim)
            else:
                run("docker", "stop", "--time", "15", victim, timeout=35)
            wait("survivor registration", lambda: registered(nodes))
            print(f"Registry observed survivor after {time.monotonic() - started:.2f}s", flush=True)
            if observer:
                # Verify a full stable read window before the independent counter check.
                wait("post-crash reads", lambda: all(
                    api("materials/page?page=1&size=1", token)["total"] > 0 for _ in range(8)))
                time.sleep(2)
                finished.set()
                observer.result(timeout=10)
            wait("survivor traffic", lambda: exercise(nodes, token))
            print(f"Stop through completed read batch: {time.monotonic() - started:.2f}s", flush=True)
        finally:
            finished.set()
            run(*COMPOSE, "up", "-d", "--no-deps", "--no-build", "--scale", "material=2",
                "--wait", "--wait-timeout", "240", "material", timeout=270)
    restored = replicas()
    wait("restored pair", lambda: registered(restored))
    wait("restored traffic", lambda: exercise(restored, token))
    return restored


def main():
    nodes = replicas()
    wait("initial pair", lambda: registered(nodes))
    token = wait("gateway login", lambda: api("users/login")["token"])
    wait("two-node traffic", lambda: exercise(nodes, token))
    restored = cycle(nodes, token, abrupt=False)
    cycle(restored, token, abrupt=True)
    print("Nacos failover passed")


if __name__ == "__main__":
    main()
