# De gedeelde server aan- en uitzetten (Hetzner)

Hetzner rekent een server zolang hij **bestaat**, ook als hij uit staat. Daarom zet `vps.ps1` de server bij het stoppen niet alleen uit, maar maakt het een snapshot en verwijdert het de server. Bij het starten wordt hij uit die snapshot opnieuw aangemaakt, met hetzelfde IP-adres en dezelfde SSH-host-sleutel. Voor spelers en teamgenoten is het dus steeds dezelfde server.

Dit is alleen voor de beheerder (iemand met een Hetzner API-token). Teamgenoten die alleen het dashboard bekijken, hebben genoeg aan [server-toegang.md](server-toegang.md).

## Kort

```powershell
.\vps.ps1 status          # draait hij, wat kost het
.\vps.ps1 start           # klein: cpx22, 2 vCPU / 4 GB (testen, dashboard bekijken)
.\vps.ps1 start -Groot    # groot: cpx32, 4 vCPU / 8 GB (spelen met de groep, bots)
.\vps.ps1 stop            # netjes stoppen, snapshot, server verwijderen
```

- **Starten** duurt een paar minuten: server aanmaken uit de snapshot, aanzetten, nieuwste `dev` ophalen, plugin bouwen, Minecraft starten. Het script wacht tot het dashboard luistert en laat dan het tunnelcommando zien.
- **Stoppen** duurt ook een paar minuten. Eerst typt het `stop` in de Minecraft-console en wacht tot de wereld is opgeslagen. Pas als de snapshot gelukt is, wordt de server verwijderd. Mislukt de snapshot, dan blijft de server bestaan (uit).
- **Klein of groot** wissel je bij het starten. Draait hij al als klein en wil je groot? Dan eerst `stop` en daarna `start -Groot`. Alleen CPU en RAM wisselen, de schijf blijft 80 GB, zodat je altijd terug kunt naar klein.
- Minecraft krijgt vanzelf het juiste geheugen: 2,5 GB op klein, 6 GB op groot.
- Er blijven 2 snapshots bewaard (de nieuwste wordt gebruikt). Ouder dan dat wordt opgeruimd.

Als PowerShell het script blokkeert: `powershell -ExecutionPolicy Bypass -File .\vps.ps1 status`.

## Wat het kost

Prijzen van Hetzner op 16-12-2026 (uit de API), zonder btw, locatie Helsinki (hel1), waar de server staat. `.\vps.ps1 status` toont de actuele prijzen.

| | Prijs |
|---|---|
| Klein (cpx22) | EUR 0,0264 per uur |
| Groot (cpx32) | EUR 0,0481 per uur |
| Vast IPv4-adres | EUR 0,50 per maand, ook als de server weg is |
| Snapshot | EUR 0,0143 per GB per maand (alleen gebruikte, gecomprimeerde data, nu ongeveer 3 GB) |

Een start telt altijd als minstens één heel uur.

| Gebruik per maand | Kosten |
|---|---|
| 20 uur klein | ongeveer EUR 1,05 |
| 40 uur klein + 20 uur groot | ongeveer EUR 2,55 |
| 100 uur klein + 60 uur groot | ongeveer EUR 6,05 |
| Ter vergelijking: cpx32 altijd aan | EUR 29,99 |

Bronnen: [Hetzner Cloud-prijzen (CPX)](https://www.hetzner.com/cloud/regular-performance/), [Primary IP's](https://docs.hetzner.com/cloud/servers/primary-ips/overview/), [Billing FAQ](https://docs.hetzner.com/cloud/billing/faq/).

## Eenmalig: klaarzetten

### 1. API-token

1. Hetzner Console, project van de server, **Security → API tokens → Generate API token**, rechten **Read & Write**.
2. `.\vps.ps1 token` en plak het token.

Het token wordt versleuteld opgeslagen in `%USERPROFILE%\.config\slopslurper\hcloud-token.txt` (Windows DPAPI: alleen jouw Windows-account kan het lezen). Het komt nooit in de repo. Een token in de omgevingsvariabele `HCLOUD_TOKEN` gaat voor.

Iemand met dit token kan alle servers in het project aanmaken en verwijderen. Deel het niet.

### 2. SSH zonder vragen

Het script logt vaak kort in (wachten tot de server klaar is). Heeft je sleutel een wachtwoordzin, zet dan de ssh-agent aan, zodat je die maar één keer intypt. In PowerShell als administrator:

```powershell
Get-Service ssh-agent | Set-Service -StartupType Automatic
```

```powershell
Start-Service ssh-agent
```

Daarna in een gewone PowerShell:

```powershell
ssh-add
```

### 3. De oude server verhuizen

De oude server (cpx32, 160 GB schijf) kan niet zo: een snapshot past alleen op een type met minstens dezelfde schijf, en dan kan klein niet. Daarom eenmalig verhuizen naar een nieuwe server met een kleine schijf.

Kijk eerst of alles klaar is. Dit verandert niets:

```powershell
.\vps.ps1 controle
```

Staat alles op `[ok]`, dan:

```powershell
.\vps.ps1 verhuis
```

Het script laat eerst zien wat het gaat doen en begint pas als je `ja` typt. Daarna:

1. Nieuwe server aanmaken (cpx22) en inrichten met [vps/cloud-init.yaml](../vps/cloud-init.yaml): gebruiker `slop`, Java 21, git, tmux, firewall (alleen 22 en 25565 open), de repo op `dev`.
2. De autostart installeren ([vps/slopslurper.service](../vps/slopslurper.service)).
3. Minecraft op de oude server netjes stoppen.
4. `run/` (wereld, plugin-data, BlueMap, whitelist, ops), de SSH-sleutels van iedereen (`authorized_keys`) en de host-sleutel van de server via je pc overzetten.
5. Beide servers uitzetten en het IP-adres naar de nieuwe server verhuizen.
6. De nieuwe server aanzetten. Minecraft start vanzelf.

Minecraft is ongeveer 15 minuten offline. Dat kopiëren loopt via je eigen internet (ongeveer 0,5 GB omlaag en weer omhoog).

**De oude server wordt niet verwijderd.** Hij staat daarna uit, heet `<naam>-oud` en heeft geen IP meer. Controleer de wereld, het dashboard en BlueMap. Werkt alles, verwijder hem dan zelf in de Hetzner Console: tot dan kost hij nog steeds geld. Gaat er iets mis tijdens de verhuizing, dan zegt het script per stap wat je moet doen om terug te gaan.

Heb je meer dan één server in het project? Geef dan de oude aan: `.\vps.ps1 verhuis -OudeServer <naam>`.

## Hoe het op de server werkt

- `slopslurper.service` (systemd) start bij het opstarten `/usr/local/bin/slopslurper-start` in tmux-sessie `mc`, als gebruiker `slop`. Dat script:
  1. haalt de nieuwste versie van `dev` op (`git fetch` + fast-forward). Lukt dat niet, bijvoorbeeld door lokale wijzigingen op de server, dan start de huidige versie en staat er een waarschuwing in de console;
  2. zet BlueMap op `127.0.0.1`, zodat de kaart alleen via de SSH-tunnel bereikbaar is;
  3. kiest het geheugen aan de hand van het RAM;
  4. start `./start-server.sh` (bouwt de plugin en start Paper).
- `sudo systemctl stop slopslurper` en het uitzetten van de server typen `stop` in de console en wachten tot de wereld is opgeslagen ([vps/slopslurper-stop.sh](../vps/slopslurper-stop.sh)).
- [vps/99-slopslurper.cfg](../vps/99-slopslurper.cfg) zorgt dat cloud-init geen nieuwe SSH-host-sleutels maakt als de server uit een snapshot komt. Zo krijgt niemand na een `start` de waarschuwing dat de server veranderd is.
- De bestanden in `vps/` gaan niet automatisch mee met `git pull` naar de juiste plek. Heb je ze aangepast? Dan zet je ze op de draaiende server met `.\vps.ps1 installeer`.

| Wat (op de server) | Commando |
|---|---|
| Console bekijken | `tmux attach -t mc` (verlaten: Ctrl+B, dan D) |
| Minecraft herstarten (nieuwste dev) | `sudo systemctl restart slopslurper` |
| Minecraft stoppen, server laten aanstaan | `sudo systemctl stop slopslurper` |
| Wat ging er mis bij het starten | `journalctl -u slopslurper -n 50`, of `tmux attach -t mc` |

Typ je zelf `stop` in de console, dan stopt Minecraft en blijft de server aan staan (en kosten maken). Start hem weer met `sudo systemctl start slopslurper`, of zet alles uit met `.\vps.ps1 stop`.

## Problemen

| Melding | Oplossing |
|---|---|
| `cpx22 is nu niet te bestellen` | Hetzner heeft tijdelijk geen voorraad. `stop` gaat dan niet door (er is niets veranderd), zodat je niet zonder server komt te zitten. Probeer later, of gebruik `-Force` als je zeker weet dat je hem pas later weer nodig hebt. |
| `SSH op ... is nog niet bereikbaar` | Zet de ssh-agent aan (zie hierboven), of kijk in de Hetzner Console of de server draait. |
| `REMOTE HOST IDENTIFICATION HAS CHANGED`, of `start` blijft hangen op "Wachten op SSH" | Cloud-init ziet een server uit een snapshot als nieuwe machine en maakt dan nieuwe host-sleutels, tenzij `/etc/cloud/cloud.cfg.d/99-slopslurper.cfg` op de server staat (zet `.\vps.ps1 installeer` erop). Gebeurt het toch: `ssh-keygen -R <ip-adres>`, dan één keer `ssh slop@<ip-adres>` en `yes`. Teamgenoten moeten dan hetzelfde doen. Gebeurt het terwijl die instelling er wel op staat? Vraag dan eerst na of het echt jouw server is. |
| `Load key ".../id_rsa": Operation not supported on socket` | Onschuldig: SSH probeert een sleutelbestand dat het niet kan lezen en gebruikt daarna `id_ed25519`. |
| Dashboard komt niet op na `start` | `ssh slop@<ip-adres>`, `tmux attach -t mc`: de bouw- of startfout staat in de console. |
