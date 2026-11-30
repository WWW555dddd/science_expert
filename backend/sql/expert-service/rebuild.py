"""Install the platform and service tables in a new or empty science_expert database."""
import argparse
import os
from pathlib import Path
import subprocess

SQL = Path(__file__).resolve().parent
MODULES = ("service.sql", "catalog.sql", "execution.sql", "access.sql")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="install the schema after the empty-database check")
    args = parser.parse_args()
    cfg = dict(os.environ)
    env_file = SQL.parents[1] / ".env.expert.local"
    if env_file.is_file():
        for line in env_file.read_text("utf-8-sig").splitlines():
            if "=" in line and not line.lstrip().startswith("#"):
                key, val = line.split("=", 1)
                cfg.setdefault(key.strip(), val.strip())
    if cfg.get("DB_NAME", "science_expert") != "science_expert":
        parser.error("The platform init.sql targets science_expert")
    host, port = cfg.get("DB_HOST", "127.0.0.1"), cfg.get("DB_PORT", "3306")
    client = ["mysql", "--protocol=TCP", "--host=" + host, "--port=" + port,
              "--user=" + cfg.get("DB_USERNAME", "root"), "--default-character-set=utf8mb4"]
    env = dict(os.environ, MYSQL_PWD=cfg.get("DB_PASSWORD", ""))
    count = subprocess.check_output(client + ["-BN", "-e",
        "select count(*) from information_schema.tables where table_schema='science_expert'"], env=env)
    if int(count.strip()):
        raise SystemExit("science_expert contains tables or views; installation stopped")
    print(f"{host}:{port}/science_expert is available for initialization", flush=True)
    if args.apply:
        with (SQL.parent / "init.sql").open("rb") as platform:
            subprocess.run(client, stdin=platform, env=env, check=True)
        for module in MODULES:
            with (SQL / module).open("rb") as script:
                subprocess.run(client + ["science_expert"], stdin=script, env=env, check=True)


if __name__ == "__main__":
    main()
