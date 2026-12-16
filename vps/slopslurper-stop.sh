#!/usr/bin/env bash
# Sluit de Minecraft-server netjes af: typt 'stop' in de console (tmux-sessie "mc")
# en wacht tot de wereld is opgeslagen en de sessie weg is.
# vps.ps1 installeert dit bestand als /usr/local/bin/slopslurper-stop; slopslurper.service gebruikt het
# bij 'systemctl stop' en bij het uitzetten van de server.
SESSION=mc
TIMEOUT=170

tmux has-session -t "$SESSION" 2>/dev/null || exit 0

tmux send-keys -t "$SESSION" C-u          # half getypte regel in de console wissen
tmux send-keys -t "$SESSION" stop Enter

for _ in $(seq 1 "$TIMEOUT"); do
  tmux has-session -t "$SESSION" 2>/dev/null || exit 0
  sleep 1
done
echo "De Minecraft-server is niet binnen ${TIMEOUT}s gestopt." >&2
exit 1
