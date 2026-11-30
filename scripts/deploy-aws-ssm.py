#!/usr/bin/env python3
"""Entrega el stack del repo al manager de Swarm mediante Systems Manager."""

import argparse
import base64
import json
import re
import subprocess
import sys
import time
from pathlib import Path

REGION = "us-east-1"
MANAGER_ID = "i-045eedc6284531cab"
IMAGE_PATTERN = re.compile(
    r"(?P<account>\d{12})\.dkr\.ecr\.us-east-1\.amazonaws\.com/"
    r"eventpass-(?P<service>ordenes|eventos):(?P<sha>[0-9a-f]{40})\Z"
)


def aws(*args):
    result = subprocess.run(
        ["aws", *args, "--region", REGION, "--output", "json"],
        check=True,
        capture_output=True,
        text=True,
    )
    return json.loads(result.stdout)


def encoded(path):
    return base64.b64encode(path.read_bytes()).decode("ascii")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--image", required=True)
    parser.add_argument("--service", required=True, choices=("ordenes", "eventos"))
    args = parser.parse_args()
    match = IMAGE_PATTERN.fullmatch(args.image)
    if not match or match.group("service") != args.service:
        parser.error("La imagen debe pertenecer al servicio, ECR us-east-1 y tener SHA completo")

    root = Path(__file__).resolve().parent.parent
    stack = encoded(root / "stack.swarm.yaml")
    deploy = encoded(root / "scripts" / "deploy-swarm.sh")
    name = f"eventpass-{args.service}"
    directory = f"/opt/eventpass/{args.service}"
    registry = f"{match.group('account')}.dkr.ecr.{REGION}.amazonaws.com"
    command = f"""set -eu
install -d -m 755 {directory}/scripts
printf '%s' '{stack}' | base64 -d > {directory}/stack.swarm.yaml
printf '%s' '{deploy}' | base64 -d > {directory}/scripts/deploy-swarm.sh
test -f {directory}/.env || {{ echo 'Falta {directory}/.env en el manager' >&2; exit 1; }}
cd {directory}
aws ecr get-login-password --region {REGION} | docker login --username AWS --password-stdin {registry} >/dev/null
sh scripts/deploy-swarm.sh {args.image}
for attempt in $(seq 1 90); do
  app=$(docker service ls --filter name={name}_{args.service} --format '{{{{.Replicas}}}}')
  db=$(docker service ls --filter name={name}_mysql --format '{{{{.Replicas}}}}')
  current=$(docker service inspect --format '{{{{.Spec.TaskTemplate.ContainerSpec.Image}}}}' {name}_{args.service})
  update=$(docker service inspect --format '{{{{if .UpdateStatus}}}}{{{{.UpdateStatus.State}}}}{{{{end}}}}' {name}_{args.service})
  case "$current" in '{args.image}'|'{args.image}'@*) ;; *) echo "Imagen inesperada: $current" >&2; exit 1 ;; esac
  case "$update" in rollback*|paused) echo "Actualización fallida: $update" >&2; exit 1 ;; esac
  if [ "$app" = '2/2' ] && [ "$db" = '1/1' ] && [ "$update" != 'updating' ]; then
    echo '{name}: aplicación 2/2, MySQL 1/1, imagen {args.image}'
    exit 0
  fi
  sleep 5
done
docker stack services {name} >&2
docker service ps {name}_{args.service} >&2
exit 1
"""
    response = aws(
        "ssm", "send-command",
        "--instance-ids", MANAGER_ID,
        "--document-name", "AWS-RunShellScript",
        "--comment", f"EventPass CD {name} {match.group('sha')}",
        "--timeout-seconds", "600",
        "--parameters", json.dumps({"commands": [command]}),
    )
    command_id = response["Command"]["CommandId"]
    print(f"SSM command: {command_id}", flush=True)
    for _ in range(130):
        time.sleep(5)
        try:
            invocation = aws(
                "ssm", "get-command-invocation",
                "--command-id", command_id,
                "--instance-id", MANAGER_ID,
            )
        except subprocess.CalledProcessError:
            continue
        if invocation["Status"] not in ("Pending", "InProgress", "Delayed"):
            if invocation.get("StandardOutputContent"):
                print(invocation["StandardOutputContent"].strip())
            if invocation.get("StandardErrorContent"):
                print(invocation["StandardErrorContent"].strip(), file=sys.stderr)
            if invocation["Status"] != "Success" or invocation.get("ResponseCode") != 0:
                raise SystemExit(f"Despliegue SSM falló: {invocation['Status']}")
            return
    raise SystemExit(f"Tiempo agotado. Consulta SSM {command_id}")


if __name__ == "__main__":
    main()
