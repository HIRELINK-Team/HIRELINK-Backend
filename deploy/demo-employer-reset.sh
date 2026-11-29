#!/usr/bin/env bash
set -euo pipefail
if [[ $# -gt 1 ]]; then echo "Use one action: --check, --reset, --check-unlink or --reset-and-unlink" >&2; exit 2; fi
case "${1:---check}" in
  --check|--reset|--check-unlink|--reset-and-unlink|--help) action="${1:---check}" ;;
  *) echo "Usage: sudo bash deploy/demo-employer-reset.sh [--check|--reset|--check-unlink|--reset-and-unlink]" >&2; exit 2 ;;
esac
# Uses the running backend's existing DB/CA/encryption environment; prints no secrets.
exec docker compose --env-file /etc/hirelink/deploy.env \
  -f /home/ubuntu/HIRELINK-Backend/compose.deploy.yaml \
  exec -T backend java -Dloader.main=com.hirelink.temporarydemo.TemporaryEmployerDemoReset \
  -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher "$action"
