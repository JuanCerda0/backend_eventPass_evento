#!/usr/bin/env python3
"""Copia .env.swarm local al manager por SSM sin imprimir sus valores."""

import argparse
import base64
import json
import subprocess
import time
from pathlib import Path

REGION = "us-east-1"
MANAGER_ID = "i-045eedc6284531cab"


def aws(*args):
    result = subprocess.run(
        ["aws", *args, "--region", REGION, "--output", "json"],
        check=True,
        capture_output=True,
        text=True,
    )
    return json.loads(result.stdout)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--service", required=True, choices=("ordenes", "eventos"))
    parser.add_argument("--env-file", type=Path, default=Path(".env.swarm"))
    args = parser.parse_args()
    data = args.env_file.read_bytes()
    variables = {}
    for line in data.decode("utf-8-sig").splitlines():
        if line and not line.startswith("#"):
            key, separator, value = line.partition("=")
            if not separator or not key.isidentifier() or "\r" in value:
                parser.error(".env.swarm contiene una línea inválida")
            variables[key] = value
    required = {"DB_USERNAME", "DB_PASSWORD", "MYSQL_ROOT_PASSWORD", "INTERNAL_SERVICE_KEY"}
    if args.service == "ordenes":
        required.add("JWT_SECRET_BASE64")
    if any(not variables.get(key) or variables[key].startswith("REEMPLAZAR") for key in required):
        parser.error(".env.swarm tiene valores obligatorios vacíos o de ejemplo")
    if len(variables["INTERNAL_SERVICE_KEY"]) < 32:
        parser.error("INTERNAL_SERVICE_KEY requiere 32 caracteres o más")

    directory = f"/opt/eventpass/{args.service}"
    payload = base64.b64encode(data).decode("ascii")
    command = f"""set -eu
install -d -m 700 {directory}
printf '%s' '{payload}' | base64 -d > {directory}/.env.tmp
chmod 600 {directory}/.env.tmp
mv {directory}/.env.tmp {directory}/.env
echo 'Configuración del manager instalada para {args.service}'
"""
    response = aws(
        "ssm", "send-command", "--instance-ids", MANAGER_ID,
        "--document-name", "AWS-RunShellScript",
        "--comment", f"EventPass config {args.service}",
        "--parameters", json.dumps({"commands": [command]}),
    )
    command_id = response["Command"]["CommandId"]
    for _ in range(40):
        time.sleep(3)
        try:
            result = aws("ssm", "get-command-invocation", "--command-id", command_id,
                         "--instance-id", MANAGER_ID)
        except subprocess.CalledProcessError:
            continue
        if result["Status"] not in ("Pending", "InProgress", "Delayed"):
            if result["Status"] != "Success" or result.get("ResponseCode") != 0:
                raise SystemExit(f"Configuración SSM falló: {result['Status']}; comando {command_id}")
            print(f"Configuración {args.service} instalada en el manager")
            return
    raise SystemExit(f"Tiempo agotado. Consulta SSM {command_id}")


if __name__ == "__main__":
    main()
