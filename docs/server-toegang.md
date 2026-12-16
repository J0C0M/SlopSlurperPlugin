# Toegang tot de gedeelde server

De gedeelde server draait op een VPS. Daar staan de Minecraft-server, de database en het dashboard. Het dashboard (poort 8080) en BlueMap (poort 8100) staan niet open op internet: je bekijkt ze via een **SSH-tunnel**. Daarvoor heb je een eigen SSH-sleutel nodig.

Alleen Minecraft spelen? Dan heb je geen SSH nodig. Vraag om het IP-adres en laat je Minecraft-naam op de whitelist zetten.

Het IP-adres staat in dit stappenplan als `<ip-adres>`. Je krijgt het van de beheerder. Zet het niet in git.

---

## Stap 1: maak een SSH-sleutel (eenmalig)

Deel nooit je privésleutel (het bestand **zonder** `.pub`). Alleen de publieke sleutel (`.pub`) mag je versturen.

### Windows

Open **PowerShell** (niet als administrator).

1. Kijk of `ssh` er is:
   ```powershell
   ssh -V
   ```
   Krijg je een fout? Zet dan de OpenSSH-client aan: **Instellingen → Systeem → Optionele onderdelen → Een onderdeel toevoegen → OpenSSH-client**. Open daarna een nieuw PowerShell-venster.

2. Heb je al een sleutel? Dan kun je die gebruiken en stap 3 overslaan:
   ```powershell
   Get-ChildItem $env:USERPROFILE\.ssh\*.pub
   ```

3. Maak een sleutel. Vervang `naam-laptop` door je eigen naam, zodat de beheerder hem herkent:
   ```powershell
   ssh-keygen -t ed25519 -C "naam-laptop"
   ```
   Druk op Enter bij de vraag waar hij moet komen (standaardplek). Kies een wachtwoordzin (passphrase); die vraagt SSH elke keer dat je de sleutel gebruikt.

4. Toon je publieke sleutel en kopieer hem:
   ```powershell
   Get-Content $env:USERPROFILE\.ssh\id_ed25519.pub
   ```

### Linux

Open een terminal.

1. Heb je al een sleutel? Dan kun je die gebruiken en stap 2 overslaan:
   ```bash
   ls ~/.ssh/*.pub
   ```

2. Maak een sleutel. Vervang `naam-laptop` door je eigen naam:
   ```bash
   ssh-keygen -t ed25519 -C "naam-laptop"
   ```
   Druk op Enter bij de vraag waar hij moet komen. Kies een wachtwoordzin.

3. Toon je publieke sleutel en kopieer hem:
   ```bash
   cat ~/.ssh/id_ed25519.pub
   ```

---

## Stap 2: stuur je publieke sleutel naar de beheerder

Stuur de regel die begint met `ssh-ed25519 ...` (via Teams, WhatsApp of mail mag, hij is publiek). Zeg erbij wat je nodig hebt:

- **Alleen het dashboard bekijken**, of
- **Volledige toegang**: de server herstarten, de plugin bijwerken, de console gebruiken.

Wacht tot de beheerder laat weten dat je sleutel erop staat.

---

## Stap 3: het dashboard openen

De tunnel is hetzelfde op Windows (PowerShell) en Linux (terminal):

```
ssh -N -L 8080:localhost:8080 -L 8100:localhost:8100 slop@<ip-adres>
```

- De eerste keer vraagt SSH of je de server vertrouwt (`Are you sure you want to continue connecting?`). Typ `yes`.
- Daarna lijkt het venster te "hangen". Dat hoort zo: dat is de tunnel. Laat het open.
- Open in je browser **http://localhost:8080** (dashboard) en **http://localhost:8100** (BlueMap).
- Stoppen: **Ctrl+C** in dat venster.

### Draai je zelf ook een lokale server?

Dan is poort 8080 op je eigen pc al bezet door je eigen dashboard, en geeft de tunnel `bind: Address already in use`. Gebruik dan andere poorten aan jouw kant:

```
ssh -N -L 18080:localhost:8080 -L 18100:localhost:8100 slop@<ip-adres>
```

en open **http://localhost:18080**.

### Korter: een SSH-config (optioneel)

Zet dit in het bestand `~/.ssh/config` (Linux) of `%USERPROFILE%\.ssh\config` (Windows, een bestand zonder extensie):

```
Host slopslurper
    HostName <ip-adres>
    User slop
    LocalForward 8080 localhost:8080
    LocalForward 8100 localhost:8100
```

Daarna is de tunnel alleen nog:

```
ssh -N slopslurper
```

---

## Stap 4: de server beheren (alleen met volledige toegang)

```
ssh slop@<ip-adres>
```

De server staat niet altijd aan: om kosten te sparen zet de beheerder hem aan en uit met `vps.ps1` (zie [vps-beheer.md](vps-beheer.md)). Als hij aan staat, start Minecraft vanzelf, met de nieuwste versie van `dev`. De console draait in tmux:

| Wat | Commando |
|---|---|
| Naar de console | `tmux attach -t mc` |
| Console verlaten, server blijft draaien | **Ctrl+B**, loslaten, dan **D** |
| Minecraft herstarten (haalt de nieuwste `dev` op) | `sudo systemctl restart slopslurper` |
| Minecraft stoppen | `sudo systemctl stop slopslurper` (of `stop` in de console) |
| Minecraft starten | `sudo systemctl start slopslurper` |
| Speler toelaten | `whitelist add <minecraftnaam>` in de console |

Typ **nooit** Ctrl+C of `exit` in de console zonder eerst `stop`: dan stopt de server zonder alles netjes op te slaan.

---

## Problemen

| Melding | Oorzaak | Oplossing |
|---|---|---|
| `Permission denied (publickey)` | Je sleutel staat nog niet op de server, of SSH gebruikt een andere sleutel | Vraag de beheerder of hij erop staat. Probeer `ssh -i ~/.ssh/id_ed25519 ...` |
| `bind: Address already in use` | Poort 8080 of 8100 is al bezet op je eigen pc | Gebruik 18080 en 18100 (zie stap 3) |
| `Connection timed out` of `Connection refused` bij het verbinden | Verkeerd IP-adres, of de server staat uit (hij wordt uitgezet als niemand hem gebruikt) | Controleer het IP-adres, vraag de beheerder om `.\vps.ps1 start` |
| Dashboard laadt niet, de tunnel geeft `channel ...: open failed: connect failed: Connection refused` | De tunnel werkt, maar Minecraft (met de plugin) draait niet of is nog aan het opstarten | Wacht een paar minuten na het aanzetten, of start hem: `sudo systemctl start slopslurper` (stap 4) |
| `PTY allocation request failed` en de verbinding sluit meteen | Je hebt alleen dashboardtoegang en verbond zonder `-N` | Dat klopt; gebruik `ssh -N ...` voor de tunnel |

---

## Voor de beheerder: een sleutel toevoegen

Hetzner zet sleutels alleen op de server bij het aanmaken; een sleutel die je later in de Hetzner-console toevoegt, komt niet op deze server. Voeg hem daarom toe op de server zelf, ingelogd als `slop`.

**Volledige toegang:**

```bash
echo 'ssh-ed25519 AAAA...rest-van-de-sleutel naam-laptop' >> ~/.ssh/authorized_keys
```

**Alleen dashboard** (geen commando's, alleen de tunnel naar 8080 en 8100). `restrict` alleen is niet genoeg: zonder `command="/bin/false"` kan iemand nog steeds commando's uitvoeren. Met `ssh -N` vraagt de tunnel geen commando, dus die blijft werken:

```bash
echo 'restrict,port-forwarding,permitopen="localhost:8080",permitopen="localhost:8100",command="/bin/false" ssh-ed25519 AAAA...rest-van-de-sleutel naam-laptop' >> ~/.ssh/authorized_keys
```

Gebruik altijd `>>` (toevoegen), nooit `>` (overschrijven): daarmee sluit je iedereen buiten. Controleer het met `cat ~/.ssh/authorized_keys`.

**Toegang intrekken:** open `~/.ssh/authorized_keys` met `nano` en verwijder de regel met die naam.
