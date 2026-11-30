#!/usr/bin/env python3
"""Comprueba escrituras protegidas de Eventos en Swarm sin modificar datos."""

import json
import subprocess
import sys
import time


REGION = "us-east-1"
MANAGER_ID = "i-045eedc6284531cab"


def aws(*args):
    result = subprocess.run(["aws", *args, "--region", REGION, "--output", "json"],
                            capture_output=True, text=True)
    if result.returncode:
        raise RuntimeError(result.stderr.strip())
    return json.loads(result.stdout) if result.stdout.strip() else {}


def main():
    script = r'''set -eu
cd /opt/eventpass/eventos
key=$(sed -n 's/^INTERNAL_SERVICE_KEY=//p' .env | head -n 1 | tr -d '\r')
[ "${#key}" -ge 32 ] || { echo 'Falta clave interna de Eventos' >&2; exit 1; }
base=http://127.0.0.1:8084
body='{"nombre":"Smoke","fecha":"2026-12-01","lugar":"Lab","cupoTotal":1}'
check() {
  expected=$1; method=$2; path=$3; shift 3
  response=$(mktemp)
  actual=$(curl -s -o "$response" -w '%{http_code}' --max-time 10 -X "$method" "$@" "$base$path")
  printf '%s %s: %s\n' "$method" "$path" "$actual"
  if [ "$actual" != "$expected" ]; then
    cat "$response" >&2
    rm -f "$response"
    echo "Se esperaba HTTP $expected" >&2
    exit 1
  fi
  rm -f "$response"
}
check 200 GET /api/v1/eventos
check 401 POST /api/v1/eventos -H 'Content-Type: application/json' --data "$body"
check 401 POST /eventos -H 'Content-Type: application/json' --data "$body"
check 401 PUT /api/v1/eventos/1 -H 'Content-Type: application/json' --data "$body"
check 401 DELETE /api/v1/eventos/1 -H 'X-EventPass-Service-Key: incorrecta'
check 404 PUT /api/v1/eventos/999999 -H "X-EventPass-Service-Key: $key" -H 'Content-Type: application/json' --data "$body"
check 200 GET /api/v1/eventos/1
'''
    sent = aws("ssm", "send-command", "--instance-ids", MANAGER_ID,
               "--document-name", "AWS-RunShellScript",
               "--comment", "EventPass smoke eventos escritura protegida",
               "--parameters", json.dumps({"commands": [script]}))
    command_id = sent["Command"]["CommandId"]
    print(f"SSM command: {command_id}", flush=True)
    for _ in range(60):
        time.sleep(3)
        try:
            result = aws("ssm", "get-command-invocation", "--command-id", command_id,
                         "--instance-id", MANAGER_ID)
        except RuntimeError as exc:
            if "InvocationDoesNotExist" in str(exc):
                continue
            raise
        if result["Status"] in ("Pending", "InProgress", "Delayed"):
            continue
        if result.get("StandardOutputContent"):
            print(result["StandardOutputContent"].strip())
        if result.get("StandardErrorContent"):
            print(result["StandardErrorContent"].strip(), file=sys.stderr)
        if result["Status"] != "Success" or result.get("ResponseCode") != 0:
            raise RuntimeError(f"Smoke privado falló: {result['Status']}")
        return
    raise RuntimeError(f"SSM excedió el tiempo; revisa {command_id}")


if __name__ == "__main__":
    main()
