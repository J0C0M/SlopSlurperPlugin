#!/usr/bin/env bash
# Start de Minecraft-server op de VPS. Draait in tmux-sessie "mc", gestart door slopslurper.service.
# vps.ps1 installeert dit bestand als /usr/local/bin/slopslurper-start.
#
# 1. Haalt de nieuwste versie van dev op (alleen fast-forward; lokale wijzigingen blijven staan).
# 2. Zorgt dat BlueMap alleen op 127.0.0.1 luistert (bereikbaar via de SSH-tunnel, niet vanaf internet).
# 3. Kiest het geheugen voor Minecraft op basis van het RAM van de server (klein of groot).
# 4. Start ./start-server.sh (bouwt de plugin en start Paper).
set -uo pipefail

REPO=/home/slop/SlopSlurperPlugin
cd "$REPO" || { echo "Repo $REPO niet gevonden."; read -r -t 3600 -p "Druk Enter om te sluiten. "; exit 1; }

echo "[$(date '+%F %T')] Nieuwste versie van dev ophalen..."
if git fetch --quiet origin dev && git checkout --quiet dev && git merge --ff-only --quiet origin/dev; then
  echo "Versie: $(git log -1 --oneline)"
else
  echo "WAARSCHUWING: dev bijwerken is mislukt (lokale wijzigingen of geen netwerk?)."
  echo "De server start met de versie die er staat: $(git log -1 --oneline)"
fi

BLUEMAP_CONF="$REPO/run/plugins/BlueMap/webserver.conf"
if [ -f "$BLUEMAP_CONF" ] && ! grep -qE '^ip:' "$BLUEMAP_CONF"; then
  sed -i 's/^port:/ip: "127.0.0.1"\nport:/' "$BLUEMAP_CONF"
  echo "BlueMap luistert voortaan alleen op 127.0.0.1."
fi

TOTAL_MB=$(awk '/MemTotal/ { print int($2 / 1024) }' /proc/meminfo)
if [ -z "${MEMORY:-}" ]; then
  if [ "$TOTAL_MB" -ge 7000 ]; then MEMORY=6G
  elif [ "$TOTAL_MB" -ge 3500 ]; then MEMORY=2560M
  else MEMORY=1G
  fi
fi
export MEMORY
echo "RAM: ${TOTAL_MB} MB, Minecraft krijgt maximaal ${MEMORY}."

./start-server.sh
STATUS=$?
if [ "$STATUS" -ne 0 ]; then
  echo
  echo "De server is gestopt met foutcode $STATUS. Lees de melding hierboven."
  echo "Opnieuw proberen: Ctrl+B, D (sessie verlaten) en dan: sudo systemctl restart slopslurper"
  # Sessie open houden zodat je de fout kunt lezen met 'tmux attach -t mc'.
  read -r -t 3600 -p "Druk Enter om deze sessie te sluiten. "
fi
exit "$STATUS"
