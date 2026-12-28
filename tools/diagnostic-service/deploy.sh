#!/usr/bin/env bash
# Node.js >=22.16 must be installed first (built-in SQLite and online backups).
set -euo pipefail
: "${BILI_ADMIN_HOST:?Set the private interface address}"
python3 - "$BILI_ADMIN_HOST" <<'PY'
import ipaddress,sys
address=ipaddress.ip_address(sys.argv[1])
if not address.is_private or address.is_unspecified:
    raise SystemExit('Expected a concrete private interface address')
PY
node_path="$(command -v node)"
"$node_path" -e 'const [major,minor]=process.versions.node.split(".").map(Number); if(major<22 || major===22 && minor<16) process.exit(1)'
sudo -n true
if ! id bili-diagnostics >/dev/null 2>&1; then
    sudo -n useradd --system --home /var/lib/bili-diagnostics --shell /usr/sbin/nologin bili-diagnostics
fi
sudo -n install -d -m 0755 /opt/bili-diagnostics
sudo -n install -d -m 0700 -o bili-diagnostics -g bili-diagnostics /var/lib/bili-diagnostics
for file in server.mjs receiver.mjs store.mjs zip.mjs admin.html admin.js; do
    sudo -n install -m 0644 "$file" "/opt/bili-diagnostics/$file"
done
sudo -n -u bili-diagnostics python3 - <<'PY'
from pathlib import Path
import os,secrets
path=Path('/var/lib/bili-diagnostics/admin-token')
if not path.exists():
    with os.fdopen(os.open(path,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600),'w') as f:
        f.write(secrets.token_hex(32))
PY
printf 'HOST=%s\nPORT=8787\nDIAGNOSTIC_DATA_DIR=/var/lib/bili-diagnostics\nDIAGNOSTIC_ADMIN_TOKEN_FILE=/var/lib/bili-diagnostics/admin-token\n' "$BILI_ADMIN_HOST" | sudo -n tee /etc/bili-diagnostics.env >/dev/null
sudo -n tee /etc/systemd/system/bili-diagnostics.service >/dev/null <<UNIT
[Unit]
Description=BILI manual diagnostic reports (private administration)
After=network-online.target
Wants=network-online.target
[Service]
User=bili-diagnostics
Group=bili-diagnostics
WorkingDirectory=/opt/bili-diagnostics
EnvironmentFile=/etc/bili-diagnostics.env
ExecStart=$node_path /opt/bili-diagnostics/server.mjs
Restart=on-failure
RestartSec=5
UMask=0077
NoNewPrivileges=true
PrivateTmp=true
ProtectHome=true
ProtectSystem=strict
ReadWritePaths=/var/lib/bili-diagnostics
MemoryMax=512M
TasksMax=32
LimitNOFILE=128
[Install]
WantedBy=multi-user.target
UNIT
sudo -n systemctl daemon-reload
sudo -n systemctl enable --now bili-diagnostics
sudo -n systemctl restart bili-diagnostics
sudo -n systemctl is-active bili-diagnostics
