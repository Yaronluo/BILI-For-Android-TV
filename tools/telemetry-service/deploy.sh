#!/usr/bin/env bash
# Run from this directory on the target Linux machine. No secrets in source or command arguments.
set -euo pipefail
: "${BILI_ADMIN_HOST:?Set a private interface address or 127.0.0.1 for the admin listener}"
python3 - "$BILI_ADMIN_HOST" <<'PY'
import ipaddress,sys
address = ipaddress.ip_address(sys.argv[1])
if not address.is_private or address.is_unspecified:
    raise SystemExit('Admin host must be a concrete private interface address')
PY
sudo -n true
if ! id bili-telemetry >/dev/null 2>&1; then
    sudo -n useradd --system --home /var/lib/bili-telemetry --shell /usr/sbin/nologin bili-telemetry
fi
sudo -n install -d -m 0755 /opt/bili-telemetry
sudo -n install -d -m 0700 -o bili-telemetry -g bili-telemetry /var/lib/bili-telemetry
for file in server.py governance.py auth.py backup.py http567.py release_versions.py index.html app.js management.js report-format.js http567.js style.css console.css; do
    sudo -n install -m 0644 "$file" "/opt/bili-telemetry/$file"
done
printf 'BILI_DATA=/var/lib/bili-telemetry\nBILI_ADMIN_HOST=%s\n' "$BILI_ADMIN_HOST" | sudo -n tee /etc/bili-telemetry.env >/dev/null
if [ -n "${BILI_DIAGNOSTIC_HOST:-}" ]; then
    printf 'BILI_DIAGNOSTIC_HOST=%s\n' "$BILI_DIAGNOSTIC_HOST" | sudo -n tee -a /etc/bili-telemetry.env >/dev/null
fi
if [ "${BILI_TRUST_TUNNEL:-0}" = 1 ]; then
    printf 'BILI_TRUST_TUNNEL=1\n' | sudo -n tee -a /etc/bili-telemetry.env >/dev/null
fi
sudo -n chmod 0644 /etc/bili-telemetry.env
sudo -n tee /etc/systemd/system/bili-telemetry.service >/dev/null <<'UNIT'
[Unit]
Description=BILI telemetry ingest and private dashboard
After=network-online.target
Wants=network-online.target

[Service]
User=bili-telemetry
Group=bili-telemetry
WorkingDirectory=/opt/bili-telemetry
EnvironmentFile=/etc/bili-telemetry.env
ExecStart=/usr/bin/python3 /opt/bili-telemetry/server.py
Restart=on-failure
RestartSec=5
UMask=0077
NoNewPrivileges=true
PrivateTmp=true
ProtectHome=true
ProtectSystem=strict
ReadWritePaths=/var/lib/bili-telemetry
MemoryMax=256M
TasksMax=64
LimitNOFILE=256

[Install]
WantedBy=multi-user.target
UNIT
sudo -n install -d -m 0755 /etc/systemd/system/bili-telemetry.service.d
if [ -n "${BILI_DIAGNOSTIC_TOKEN_FILE:-}" ]; then
    sudo -n test -f "$BILI_DIAGNOSTIC_TOKEN_FILE"
    printf '[Service]\nLoadCredential=diagnostics-admin:%s\n' "$BILI_DIAGNOSTIC_TOKEN_FILE" | sudo -n tee /etc/systemd/system/bili-telemetry.service.d/diagnostics.conf >/dev/null
fi
sudo -n systemctl daemon-reload
sudo -n systemctl enable bili-telemetry
sudo -n systemctl restart bili-telemetry
sudo -n systemctl is-active bili-telemetry
