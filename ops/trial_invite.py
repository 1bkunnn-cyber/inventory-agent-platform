"""Issue or revoke a one-time account registration code on the local trial stack."""
import argparse
import hashlib
from pathlib import Path
import re
import secrets
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def execute(sql):
    result = subprocess.run([
        "docker", "compose", "-p", "flowmind_trial", "-f", "compose.yaml",
        "-f", "compose.trial.yaml", "exec", "-T", "db", "sh", "-ec",
        'export MYSQL_PWD="$MYSQL_PASSWORD"; exec mysql -umms -BN portfolio'
    ], input=sql, text=True, stdout=subprocess.PIPE, check=True, cwd=ROOT)
    if result.stdout.strip() != "1":
        raise SystemExit("No change. Check trial project, expiry and invite status.")


def issue(hours, run=execute):
    if not isinstance(hours, int) or not 1 <= hours <= 168:
        raise ValueError("Invalid invite lifetime")
    code = secrets.token_hex(32)
    digest = hashlib.sha256(code.encode("ascii")).hexdigest()
    run(f"""INSERT INTO flow_registration_invite(digest,expiresAt)
        SELECT '{digest}',DATE_ADD(CURRENT_TIMESTAMP,INTERVAL {hours} HOUR)
        FROM flow_trial_install WHERE id=1;
        SELECT ROW_COUNT();""")
    return digest, code


def revoke(digest, run=execute):
    if not re.fullmatch("[0-9a-f]{64}", digest):
        raise ValueError("Invalid receipt digest")
    run(f"""UPDATE flow_registration_invite SET revokedAt=CURRENT_TIMESTAMP
        WHERE digest='{digest}' AND consumedBy IS NULL AND revokedAt IS NULL
        AND expiresAt>CURRENT_TIMESTAMP AND EXISTS(SELECT 1 FROM flow_trial_install);
        SELECT ROW_COUNT();""")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--revoke", metavar="DIGEST")
    parser.add_argument("--hours", type=int, choices=range(1,169), default=24, metavar="1..168")
    args = parser.parse_args()
    if args.revoke is not None:
        if not re.fullmatch("[0-9a-f]{64}", args.revoke):
            parser.error("Expected the 64-character receipt digest")
        revoke(args.revoke)
        print("Revoked")
    else:
        digest, code = issue(args.hours)
        print("Receipt (keep for revocation):", digest)
        print("One-time registration code (share privately):", code)


if __name__ == "__main__":
    main()
