#!/usr/bin/env bash
set -euo pipefail
case "${1:---check}" in
  --check|--reset|--help) action="${1:---check}" ;;
  *) echo "Usage: sudo bash deploy/demo-reset.sh [--check|--reset]" >&2; exit 2 ;;
esac
# Uses the running backend's existing DB/CA/encryption environment; prints no secrets.
exec docker compose --env-file /etc/hirelink/deploy.env \
  -f /home/ubuntu/HIRELINK-Backend/compose.deploy.yaml \
  exec -T backend java -Dloader.main=com.hirelink.temporarydemo.TemporaryOnboardingDemoReset \
  -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher "$action"
