"""Exercise the guard without a daemon, real credentials or third-party packages."""
from contextlib import redirect_stdout
from io import StringIO
import unittest
import json
import os
import secrets
import subprocess
from unittest.mock import patch

import preflight as p


def sample():
    project = "flowmind_trial"
    services = {}
    for name in set(p.IMAGES) | set(p.BUILDS):
        svc = services[name] = {"healthcheck": {"test": ["CMD", "flow_trial_install flow_stock_count flow_adjustment"]},
                                "environment": {}, "volumes": []}
        if name in p.IMAGES:
            svc["image"] = p.IMAGES[name]
        else:
            svc["build"] = dict(context=str(p.ROOT / p.BUILDS[name]))
        if name in p.PORTS:
            port, target = p.PORTS[name]
            svc["ports"] = [dict(host_ip="127.0.0.1", published=str(port), target=target)]
        if name in p.VOLUMES:
            target, source = p.VOLUMES[name]
            svc["volumes"].append(dict(type="volume", source=source, target=target))
    for target, file in p.INIT_FILES.items():
        services["db"]["volumes"].append(dict(type="bind", source=str(p.ROOT / "demo" / file),
                                             target="/docker-entrypoint-initdb.d/" + target, read_only=True))
    env = {k: v["environment"] for k, v in services.items()}
    db, kb, jwt, gf = [str(i) * 4 + "0123456789abcdef" * 3 + "abcd01234567" for i in range(4)]
    env["db"]["MYSQL_PASSWORD"] = db
    env["vector"]["POSTGRES_PASSWORD"] = env["knowledge"]["PGPASSWORD"] = kb
    env["gateway"]["JWT_SECRET"] = jwt
    env["grafana"]["GF_SECURITY_ADMIN_PASSWORD"] = gf
    for name in ("user", "material", "system"):
        env[name].update(JWT_SECRET=jwt, MMS_DB_PASSWORD=db,
                         SPRING_DATASOURCE_URL="jdbc:mysql://db:3306/portfolio?test")
    env["user"]["FLOW_DEMO_REGISTRATION"] = "false"
    env["material"].update(MMS_AI_SYNTHETIC="false", FLOW_MCP_ENDPOINT="http://carrier:18779/mcp",
                           FLOW_MCP_WAREHOUSE_TOKEN="", FLOW_MCP_WAREHOUSE_ENDPOINT="", FLOW_MCP_ROUTES_JSON="",
                           MMS_AI_URL="", MMS_AI_KEY="", MMS_AI_BACKUP_URL="", MMS_AI_BACKUP_KEY="")
    env["warehouse"]["FLOW_MCP_WAREHOUSE_TOKEN"] = ""
    return dict(name=project, services=services, networks={"default": dict(name=project + "_default")},
                volumes={v: dict(name=project + "_" + v) for _, v in p.VOLUMES.values()})


class TrialTests(unittest.TestCase):
    @unittest.skipUnless(os.getenv("FLOW_COMPOSE_EXE"), "optional standalone Compose binary")
    def test_rendered_trial(self):
        env = {k: v for k, v in os.environ.items()
               if k.upper() in ("SYSTEMROOT", "PATH", "TEMP", "TMP", "USERPROFILE", "HOME")}
        env.update({k: secrets.token_hex(32) for k in ("MMS_DB_PASSWORD", "MMS_KB_PASSWORD", "JWT_SECRET",
                                                       "GRAFANA_PASSWORD", "FLOW_MCP_WAREHOUSE_TOKEN")})
        env.update(COMPOSE_DISABLE_ENV_FILE="1", MMS_AI_URL="https://example.invalid",
                   MMS_AI_KEY="invalid", FLOW_MCP_ROUTES_JSON="[{}]", MMS_AI_SYNTHETIC="true")
        for project in ("flowmind_trial", "flowmind_ci_trial"):
            cmd = [os.environ["FLOW_COMPOSE_EXE"], "-p", project, "-f", "compose.yaml",
                   "-f", "compose.trial.yaml", "config", "--format", "json"]
            out = subprocess.run(cmd, cwd=p.ROOT, capture_output=True, env=env, timeout=45, check=True)
            p.validate(json.loads(out.stdout), project)

    def test_valid(self):
        p.validate(sample(), "flowmind_trial")

    def test_config_rejections(self):
        for path, value in [
            ("name", "flowmind_demo"), ("volumes.db.name", "flowmind_demo_db"),
            ("volumes.vector.external", True), ("networks.default.external", True),
            ("services.db.volumes.1.source", str(p.ROOT / "demo/seed.sql")),
            ("services.db.volumes.2.source", str(p.ROOT / "demo/flow_seed.sql")),
            ("services.db.volumes.3.source", str(p.ROOT / "demo/empty.sql")),
            ("services.db.healthcheck.test", ["CMD", "flow_trial_install"]),
            ("services.db.volumes.0.source", "redis"), ("services.redis.image", "redis:latest"),
            ("services.web.ports.0.host_ip", "0.0.0.0"), ("services.db.ports", [{}]),
            ("services.user.environment.FLOW_DEMO_REGISTRATION", "true"),
            ("services.material.environment.MMS_AI_URL", "https://example.invalid"),
            ("services.material.environment.FLOW_MCP_ROUTES_JSON", "[{}]"),
            ("services.material.privileged", True), ("services.gateway.healthcheck.disable", True),
            ("services.grafana.environment.GF_SECURITY_ADMIN_PASSWORD", "f" * 64),
            ("services.grafana.environment.GF_SECURITY_ADMIN_PASSWORD",
             sample()["services"]["gateway"]["environment"]["JWT_SECRET"]),
        ]:
            with self.subTest(path=path):
                config = obj = sample()
                *parts, key = path.split(".")
                for part in parts:
                    obj = obj[int(part) if part.isdigit() else part]
                obj[key] = value
                with self.assertRaises(p.Blocked):
                    p.validate(config, "flowmind_trial")

    def test_existing(self):
        for response in (["flowmind_trial_db"], ["", "orphan"]):
            with patch.object(p, "docker", side_effect=response), self.assertRaises(p.Blocked):
                p.fresh(sample())

    def test_runtime(self):
        valid = ["a" * 64, "healthy sha256:" + "a" * 64] * (len(p.IMAGES) + len(p.BUILDS))
        for response in ([""], ["a"*64, "unhealthy sha256:" + "a"*64], valid + ["0"]):
            with patch.object(p, "docker", side_effect=response), self.assertRaises(p.Blocked), redirect_stdout(StringIO()):
                p.ready([])
        with patch.object(p, "docker", side_effect=valid + ["1"]), redirect_stdout(StringIO()):
            p.ready([])

    def test_docker_error_redacted(self):
        with patch.object(p.subprocess, "run") as run:
            run.return_value.returncode = 1
            run.return_value.stderr = b"private"
            with self.assertRaises(p.Blocked) as err:
                p.docker("compose", "config")
            self.assertNotIn("private", str(err.exception))


if __name__ == "__main__":
    unittest.main()
