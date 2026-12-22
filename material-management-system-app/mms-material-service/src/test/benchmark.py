"""Synthetic MySQL 8 experiment. All data lives in a single connection's temporary tables."""
from pathlib import Path
import os
import re
import shutil
import statistics
import subprocess

cli = shutil.which("mysql") or r"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"
setup = """
CREATE DATABASE IF NOT EXISTS mms_benchmark CHARACTER SET utf8mb4;
USE mms_benchmark;
SELECT VERSION();
CREATE TEMPORARY TABLE material_applications (
 id BIGINT PRIMARY KEY, applicant_id BIGINT NOT NULL, status VARCHAR(20) NOT NULL,
 create_time DATETIME(6) NOT NULL, material_id BIGINT NOT NULL, quantity INT NOT NULL,
 apply_reason VARCHAR(500), KEY applicant (applicant_id),
 KEY ix_application_status_time(status,create_time,id)
) ENGINE=InnoDB;
INSERT INTO material_applications
WITH RECURSIVE nums(n) AS (SELECT 0 UNION ALL SELECT n+1 FROM nums WHERE n<999)
SELECT n+1,MOD(n,100)+1,IF(MOD(n DIV 100,5)=0,'待审核','通过'),
       TIMESTAMPADD(SECOND,n,'2026-01-01'), MOD(n,10000)+1, 2, REPEAT('x',80)
FROM (SELECT a.n*1000+b.n n FROM nums a CROSS JOIN nums b WHERE a.n<100) seq;
SELECT COUNT(*) FROM material_applications;
"""
query = """SELECT d.id,d.material_id,d.quantity,d.apply_reason,d.create_time
FROM material_applications d WHERE d.applicant_id=7 AND d.status='待审核'
ORDER BY d.create_time DESC,d.id DESC LIMIT 20 OFFSET 0"""
migration = (Path(__file__).resolve().parents[4] / "demo/V3__indexes.sql").read_text(encoding="utf8")
index = next(line for line in migration.splitlines() if line.startswith("CREATE INDEX ix_app_owner_status_time "))
# The CREATE TEMPORARY TABLE above must succeed before executing the index statement.
run = ("SELECT 'ids';\n" + query + ";\nSELECT 'plans';\n" +
       ("EXPLAIN ANALYZE " + query + ";\n") * 11)
sql = setup + run + index + "\n" + run
result = subprocess.run([cli, "--no-defaults", "--protocol=TCP", "-h127.0.0.1",
                         "-u" + os.environ["MMS_DB_USER"], "--default-character-set=utf8mb4", "-BN"],
                        input=sql.encode(), stdout=subprocess.PIPE, check=True,
                        env=dict(os.environ, MYSQL_PWD=os.environ["MMS_DB_PASSWORD"]))
header, before, after = result.stdout.decode().replace("\r\n", "\n").split("ids\n")
print(header, query, index, sep="\n")
assert before.split("plans\n")[0] == after.split("plans\n")[0]
for label, block in [("before", before), ("after", after)]:
    ids, plans = block.split("plans\n")
    rows = ids.strip().splitlines()
    assert len(rows) == 20
    print(label, [row.split("\t")[0] for row in rows])
    samples = plans.strip().splitlines()[1:]
    times = [float(re.search(r"actual time=[0-9.]+\.\.([0-9.]+)", s).group(1)) for s in samples]
    assert len(times) == 10
    print("ms", times, "median", statistics.median(times))
    print(samples[0].replace("\\n", "\n"))
