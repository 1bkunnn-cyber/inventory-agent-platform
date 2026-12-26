"""Read-only trial deployment checks. Never log resolved Compose config."""
import argparse
import json
from pathlib import Path
import re
import socket
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
IMAGES = dict(db="mysql:8.0.44", redis="redis:7-alpine", vector="pgvector/pgvector:pg16",
              prometheus="prom/prometheus:v3.5.0", grafana="grafana/grafana:12.3.0")
BUILDS = dict(user=".", system=".", material=".", gateway=".", web=".",
              warehouse="ai/carrier", carrier="ai/carrier", knowledge="ai/knowledge")
PORTS = dict(web=(25173, 80), prometheus=(29090, 9090), grafana=(23000, 3000))
VOLUMES = dict(db=("/var/lib/mysql", "db"), redis=("/data", "redis"),
               vector=("/var/lib/postgresql/data", "vector"), system=("/app/uploads", "uploads"))
INIT_FILES = {"02-seed.sql": "empty.sql", "08-z-flow-seed.sql": "trial.sql", "22-count.sql": "V22__count.sql"}


class Blocked(Exception):
    pass


def require(ok, reason):
    if not ok:
        raise Blocked(reason)


def validate(config, project):
    services = config["services"]
    require(project in ("flowmind_trial", "flowmind_ci_trial") and config["name"] == project,
            "Unexpected project")
    require(set(services) == set(IMAGES) | set(BUILDS), "Unexpected service set")
    require(set(config["volumes"]) == {v for _, v in VOLUMES.values()}, "Unexpected volume set")
    for key, vol in config["volumes"].items():
        require(vol["name"] == f"{project}_{key}" and not vol.get("external")
                and not vol.get("driver_opts") and vol.get("driver", "local") == "local",
                "Shared or redirected volume")
    networks = config["networks"]
    require(set(networks) == {"default"} and networks["default"]["name"] == project + "_default"
            and not networks["default"].get("external"), "Unexpected network")
    for name, svc in services.items():
        health = svc.get("healthcheck", {})
        require(health.get("test") and health["test"][0] != "NONE" and not health.get("disable"),
                f"Missing healthcheck on {name}")
        require(not any(svc.get(k) for k in ("network_mode", "privileged", "container_name",
                                             "env_file", "volumes_from", "devices", "cap_add")),
                f"Unexpected runtime override on {name}")
        ports = svc.get("ports", [])
        require(len(ports) == int(name in PORTS), f"Port count on {name}")
        for p in ports:
            require(p.get("host_ip") == "127.0.0.1" and p.get("protocol", "tcp") == "tcp"
                    and (int(p["published"]), int(p["target"])) == PORTS[name], f"Unsafe port on {name}")
        if name in IMAGES:
            require(svc.get("image") == IMAGES[name] and not svc.get("build"), f"Image on {name}")
        else:
            require(not svc.get("image") and Path(svc["build"]["context"]).resolve() == ROOT / BUILDS[name],
                    f"Build source on {name}")
        mounts = {}
        for item in svc.get("volumes", []):
            if item["type"] == "volume":
                require(name in VOLUMES and (item["target"], item["source"]) == VOLUMES[name],
                        f"Unexpected data mount on {name}")
            else:
                src = Path(item["source"]).resolve()
                base = ROOT / ("demo" if name == "db" else "ops")
                require(name in ("db", "prometheus", "grafana") and item["type"] == "bind"
                        and item.get("read_only") and src.exists() and base in src.parents,
                        f"Unsafe bind mount on {name}")
                if name == "db":
                    require(src.name not in ("seed.sql", "flow_seed.sql"), "Demo seed detected")
            mounts[item["target"]] = item["source"]
        if name in VOLUMES:
            target, source = VOLUMES[name]
            require(mounts.get(target) == source, f"Missing data volume on {name}")
        if name == "db":
            for target, file in INIT_FILES.items():
                require(Path(mounts.get("/docker-entrypoint-initdb.d/" + target, "")).resolve() == ROOT / "demo" / file,
                        "Trial initialization mismatch")
            for table in ("flow_trial_install","flow_stock_count","flow_adjustment"):
                require(table in str(health["test"]), "Missing trial health check for " + table)

    env = {name: svc.get("environment", {}) for name, svc in services.items()}
    db, kb = env["db"]["MYSQL_PASSWORD"], env["vector"]["POSTGRES_PASSWORD"]
    jwt, dashboard = env["gateway"]["JWT_SECRET"], env["grafana"]["GF_SECURITY_ADMIN_PASSWORD"]
    keys = [db, kb, jwt, dashboard]
    require(all(re.fullmatch("[a-fA-F0-9]{64}", k) and len(set(k.lower())) >= 10 for k in keys)
            and len({k.lower() for k in keys}) == 4, "Use four distinct random 32-byte hex secrets")
    require(env["knowledge"]["PGPASSWORD"] == kb and all(
        env[n]["MMS_DB_PASSWORD"] == db and env[n]["JWT_SECRET"] == jwt
        and env[n]["SPRING_DATASOURCE_URL"].startswith("jdbc:mysql://db:3306/portfolio?")
        for n in ("material", "user", "system")), "Backend credential or database mismatch")
    require(env["user"]["FLOW_DEMO_REGISTRATION"] == "false", "Open registration")
    material = env["material"]
    require(material["MMS_AI_SYNTHETIC"] == "false" and not env["warehouse"]["FLOW_MCP_WAREHOUSE_TOKEN"]
            and material["FLOW_MCP_ENDPOINT"] == "http://carrier:18779/mcp"
            and all(material[k] == "" for k in ("MMS_AI_URL", "MMS_AI_KEY", "MMS_AI_BACKUP_URL",
                "MMS_AI_BACKUP_KEY", "FLOW_MCP_ROUTES_JSON", "FLOW_MCP_WAREHOUSE_ENDPOINT",
                "FLOW_MCP_WAREHOUSE_TOKEN")), "External route or synthetic AI enabled")


def docker(*args):
    result = subprocess.run(["docker", *args], cwd=ROOT, capture_output=True, timeout=45)
    require(result.returncode == 0, "Docker command failed. Check Compose version, secrets and daemon.")
    return result.stdout.decode().strip()


def fresh(config):
    names = set(docker("volume", "ls", "--format", "{{.Name}}").splitlines())
    require(not names.intersection(v["name"] for v in config["volumes"].values()), "Existing trial volume")
    require(not docker("ps", "-aq", "--filter", "label=com.docker.compose.project=" + config["name"]),
            "Existing trial containers")
    for port, _ in PORTS.values():
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", port))


def ready(compose):
    for service in sorted(set(IMAGES) | set(BUILDS)):
        cid = docker(*compose, "ps", "-aq", service)
        require(bool(re.fullmatch("[a-f0-9]{12,64}", cid)), f"Expected one container for {service}")
        state = docker("inspect", "--format", "{{.State.Health.Status}} {{.Image}}", cid)
        require(bool(re.fullmatch("healthy sha256:[a-f0-9]{64}", state)), f"Unhealthy {service}")
        print(service, state)
    count = docker(*compose, "exec", "-T", "db", "sh", "-ec",
                   'export MYSQL_PWD="$MYSQL_PASSWORD"; mysql -umms -BN portfolio -e '
                   '"SELECT COUNT(*) FROM flow_trial_install WHERE id=1 AND NOT EXISTS '
                   '(SELECT 1 FROM flow_tenant WHERE id < 1000)"')
    require(count == "1", "Trial marker missing or legacy tenant present")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", choices=["flowmind_trial", "flowmind_ci_trial"], default="flowmind_trial")
    mode = parser.add_mutually_exclusive_group(required=True)
    for name in ("config", "fresh", "ready"):
        mode.add_argument("--" + name, action="store_true")
    args = parser.parse_args()
    compose = ["compose", "-p", args.project, "-f", "compose.yaml", "-f", "compose.trial.yaml"]
    config = json.loads(docker(*compose, "config", "--format", "json"))
    validate(config, args.project)
    if args.fresh:
        fresh(config)
    if args.ready:
        ready(compose)
    print("Trial checks passed", args.project)


if __name__ == "__main__":
    try:
        main()
    except Blocked as exc:
        sys.exit("Trial check failed: " + str(exc))
    except (OSError, subprocess.SubprocessError, LookupError, TypeError, AttributeError, ValueError):
        sys.exit("Trial check failed. Check Docker access, loopback ports and Compose JSON structure.")
