"""Manage the isolated FlowMind Compose demo. No third-party Python packages."""
import argparse
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
ENV = ROOT / ".env"
KEYS = ("MMS_DB_PASSWORD", "MMS_KB_PASSWORD", "JWT_SECRET", "GRAFANA_PASSWORD",
        "FLOW_MCP_WAREHOUSE_TOKEN")


def init():
    if ENV.exists():
        print("Keeping existing .env")
        return
    data = "COMPOSE_PROJECT_NAME=flowmind_demo\n" + "".join(
        f"{key}={secrets.token_hex(32)}\n" for key in KEYS)
    with os.fdopen(os.open(ENV, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600), "w") as stream:
        stream.write(data)
    print("Generated private .env. Keep this file with the database backup.")


def compose(*args):
    subprocess.run(["docker", "compose", *args], check=True, cwd=ROOT)


def check():
    with urlopen("http://127.0.0.1:25173/login", timeout=8) as response:
        if response.status != 200 or b'id="app"' not in response.read():
            raise SystemExit("Unexpected login page")
    with urlopen("http://127.0.0.1:25173/api/announcements", timeout=8) as response:
        if "code" not in json.load(response):
            raise SystemExit("Unexpected gateway response")
    print("Web and gateway reachable")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["init", "up", "status", "accept", "stop"])
    action = parser.parse_args().action
    if action == "init":
        init()
        return
    if action == "up" and not all(os.getenv(k) for k in KEYS):
        init()
    compose("config", "--quiet")
    if action == "stop":
        compose("stop")
        return
    if action == "up":
        compose("up", "-d", "--build", "--wait", "--wait-timeout", "360")
    compose("ps", "-a")
    check()
    if action == "accept":
        subprocess.run([sys.executable, "ops/delivery_smoke.py"], check=True, cwd=ROOT)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, subprocess.CalledProcessError) as exc:
        sys.exit(f"Delivery failed ({type(exc).__name__}). Check Docker Compose and docs/delivery.md.")
