<#
.SYNOPSIS
  Zet de gedeelde SlopSlurper-server op Hetzner aan en uit. Uit betekent: snapshot gemaakt en
  server verwijderd, zodat je alleen betaalt voor de uren dat hij aan staat.

.DESCRIPTION
  .\vps.ps1 status          Wat er nu draait en wat het kost
  .\vps.ps1 start           Server aanmaken uit de laatste snapshot, klein (cpx22)
  .\vps.ps1 start -Groot    Idem, groot (cpx32): voor spelen met de groep of bots
  .\vps.ps1 stop            Minecraft netjes stoppen, snapshot maken, server verwijderen
  .\vps.ps1 controle        Alleen kijken of alles klaar is voor verhuis (verandert niets)
  .\vps.ps1 verhuis         Eenmalig: de oude server overzetten naar deze opzet
  .\vps.ps1 installeer      Autostart-bestanden uit vps/ opnieuw op de draaiende server zetten
  .\vps.ps1 token           Hetzner API-token (opnieuw) opslaan

  Uitleg: docs/vps-beheer.md
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [ValidateSet('status', 'start', 'stop', 'controle', 'verhuis', 'installeer', 'token')]
    [string]$Actie = 'status',
    # Groot type gebruiken bij start (meer CPU en RAM, zelfde schijf)
    [switch]$Groot,
    [string]$KleinType = 'cpx22',
    [string]$GrootType = 'cpx32',
    # Alleen bij verhuis: naam van de oude server, als er meer dan een server in het project staat
    [string]$OudeServer,
    # Alleen bij verhuis: pad naar je publieke SSH-sleutel (standaard ~/.ssh/id_ed25519.pub)
    [string]$SshSleutel,
    # Aantal snapshots dat bewaard blijft (de nieuwste)
    [ValidateRange(1, 10)][int]$Bewaar = 2,
    # Bij stop: doorgaan ook als het kleine type nu niet te bestellen is
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$Root = $PSScriptRoot
$Naam = 'slopslurper'
$Api = 'https://api.hetzner.cloud/v1'
$TokenFile = Join-Path $env:USERPROFILE '.config\slopslurper\hcloud-token.txt'
$SshOpts = @('-o', 'ConnectTimeout=10', '-o', 'ServerAliveInterval=15')
$Inv = [Globalization.CultureInfo]::InvariantCulture
$script:Token = $null

# ---------------------------------------------------------------- uitvoer

function Write-Stap([string]$Tekst) { Write-Host "==> $Tekst" -ForegroundColor Cyan }
function Write-Let([string]$Tekst) { Write-Host "Let op: $Tekst" -ForegroundColor Yellow }
function Write-Klaar([string]$Tekst) { Write-Host $Tekst -ForegroundColor Green }

function Show-Tunnel([string]$Ip) {
    Write-Host ''
    Write-Host "Minecraft:  $Ip"
    Write-Host 'Dashboard:  start de tunnel en open http://localhost:8080 (BlueMap: http://localhost:8100)'
    Write-Host "  ssh -N -L 8080:localhost:8080 -L 8100:localhost:8100 slop@$Ip"
    Write-Host "Console:    ssh slop@$Ip  en dan  tmux attach -t mc"
    Write-Host ''
    Write-Host 'Klaar met spelen? Dan: .\vps.ps1 stop' -ForegroundColor Yellow
}

# ---------------------------------------------------------------- token

function ConvertTo-PlainText([Security.SecureString]$Sec) {
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Sec)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
}

function Get-Token {
    if ($env:HCLOUD_TOKEN) { return $env:HCLOUD_TOKEN }
    if (Test-Path $TokenFile) {
        try { return ConvertTo-PlainText ((Get-Content $TokenFile -Raw).Trim() | ConvertTo-SecureString) }
        catch { throw "Kan het opgeslagen token in $TokenFile niet lezen. Sla het opnieuw op met: .\vps.ps1 token" }
    }
    return $null
}

function Save-Token {
    Write-Host 'Maak een API-token aan in de Hetzner Console: open het project van de server,'
    Write-Host 'dan Security > API tokens > Generate API token, met de rechten Read & Write.'
    Write-Host 'Het token wordt versleuteld in je Windows-profiel bewaard (alleen jouw account kan het lezen), niet in de repo.'
    $sec = Read-Host -AsSecureString 'Plak het token'
    $script:Token = ConvertTo-PlainText $sec
    $null = Invoke-Hcloud GET '/servers?per_page=1'
    $dir = Split-Path $TokenFile
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
    ConvertFrom-SecureString $sec | Set-Content -Path $TokenFile -Encoding ASCII
    Write-Klaar "Het token werkt en is opgeslagen in $TokenFile."
}

# ---------------------------------------------------------------- Hetzner-API

function Invoke-Hcloud {
    param([string]$Method, [string]$Path, $Body)
    $params = @{
        Method          = $Method
        Uri             = "$Api$Path"
        Headers         = @{ Authorization = "Bearer $script:Token" }
        UseBasicParsing = $true
    }
    if ($null -ne $Body) {
        $params.ContentType = 'application/json; charset=utf-8'
        $params.Body = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json $Body -Depth 10 -Compress))
    }
    try {
        return Invoke-RestMethod @params
    } catch {
        $err = $_
        $msg = $err.Exception.Message
        if ($err.ErrorDetails -and $err.ErrorDetails.Message) {
            try {
                $e = ($err.ErrorDetails.Message | ConvertFrom-Json).error
                $msg = "$($e.code): $($e.message)"
            } catch { $msg = $err.ErrorDetails.Message }
        }
        throw "Hetzner-API ($Method $Path): $msg"
    }
}

function Wait-Action {
    param($Action, [string]$Wat, [int]$TimeoutSec = 900)
    if ($null -eq $Action) { return }
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    $a = $Action
    $punten = $false
    while ($a.status -eq 'running') {
        if ((Get-Date) -gt $deadline) {
            if ($punten) { Write-Host '' }
            throw "$Wat duurt langer dan $TimeoutSec seconden. Kijk in de Hetzner Console wat er gebeurt."
        }
        Start-Sleep -Seconds 3
        Write-Host -NoNewline '.'
        $punten = $true
        $a = (Invoke-Hcloud GET "/actions/$($a.id)").action
    }
    if ($punten) { Write-Host '' }
    if ($a.status -ne 'success') { throw "$Wat is mislukt: $($a.error.code) $($a.error.message)" }
}

function Get-LabelSel([string]$Rol) { return [uri]::EscapeDataString("slopslurper=$Rol") }

function ConvertTo-LabelTable($Labels) {
    $h = @{}
    if ($Labels) { foreach ($p in $Labels.PSObject.Properties) { $h[$p.Name] = [string]$p.Value } }
    return $h
}

function Get-OnzeServer {
    $list = @((Invoke-Hcloud GET "/servers?label_selector=$(Get-LabelSel 'server')").servers)
    if ($list.Count -gt 1) { throw "Er zijn $($list.Count) servers met label slopslurper=server; dat hoort er een te zijn. Ruim de overbodige op in de Hetzner Console." }
    if ($list.Count -eq 1) { return $list[0] }
    return $null
}

function Get-OnsIp {
    $list = @((Invoke-Hcloud GET "/primary_ips?label_selector=$(Get-LabelSel 'ip')").primary_ips)
    if ($list.Count -gt 1) { throw "Er zijn $($list.Count) primary IP's met label slopslurper=ip; dat hoort er een te zijn." }
    if ($list.Count -eq 1) { return $list[0] }
    return $null
}

# Nieuwste eerst
function Get-Snapshots {
    return @((Invoke-Hcloud GET "/images?type=snapshot&label_selector=$(Get-LabelSel 'snapshot')&sort=created:desc&per_page=50").images)
}

function Get-ServerType([string]$Name) {
    $t = @((Invoke-Hcloud GET "/server_types?name=$Name").server_types)
    if ($t.Count -eq 0) { throw "Servertype '$Name' bestaat niet bij Hetzner." }
    return $t[0]
}

# Naam van een locatie-veld: Hetzner geeft soms een object (met name), soms alleen de naam.
function Get-NaamVan($Waarde) {
    if ($null -eq $Waarde) { return $null }
    if ($Waarde -is [string]) { return $Waarde }
    return $Waarde.name
}

# Locatie (bijv. nbg1) van een server of primary IP. Hetzner heeft 'datacenter' in 2026 weggehaald;
# 'location' is de opvolger. Een server moet in de locatie van het vaste IP staan.
function Get-Locatie($Obj) {
    if ($Obj.PSObject.Properties['location'] -and $Obj.location) { return (Get-NaamVan $Obj.location) }
    if ($Obj.PSObject.Properties['datacenter'] -and $Obj.datacenter) { return $Obj.datacenter.location.name }
    throw "Kan de locatie van '$($Obj.name)' niet bepalen."
}

# Gegevens van een servertype in een locatie: server_types[].locations[] (name, available, deprecation)
function Get-TypeLocatie($Type, [string]$Locatie) {
    return @($Type.locations | Where-Object {
        (Get-NaamVan $_) -eq $Locatie -or ($_.PSObject.Properties['location'] -and (Get-NaamVan $_.location) -eq $Locatie)
    })[0]
}

function Test-TypeBeschikbaar($Type, [string]$Locatie) {
    $e = Get-TypeLocatie $Type $Locatie
    if (-not $e) { return $false }
    if ($e.PSObject.Properties['available']) { return [bool]$e.available }
    return $true
}

function Test-TypeUitgefaseerd($Type, [string]$Locatie) {
    $e = Get-TypeLocatie $Type $Locatie
    return [bool]($e -and $e.PSObject.Properties['deprecation'] -and $e.deprecation)
}

function Get-UurPrijs($Type, [string]$Locatie) {
    $p = @($Type.prices | Where-Object { $_.location -eq $Locatie })
    if ($p.Count -eq 0) { return $null }
    return [double]::Parse($p[0].price_hourly.net, $Inv)
}

function Stop-VpsMachine($Server) {
    $s = (Invoke-Hcloud GET "/servers/$($Server.id)").server
    if ($s.status -eq 'off') { return }
    Write-Stap "Server $($s.name) uitzetten..."
    Wait-Action (Invoke-Hcloud POST "/servers/$($s.id)/actions/shutdown").action 'Uitzetten' 120
    $deadline = (Get-Date).AddSeconds(180)
    while ((Get-Date) -lt $deadline) {
        if ((Invoke-Hcloud GET "/servers/$($s.id)").server.status -eq 'off') { return }
        Start-Sleep -Seconds 3
    }
    Write-Let "$($s.name) reageert niet op uitzetten; hij wordt hard uitgezet."
    Wait-Action (Invoke-Hcloud POST "/servers/$($s.id)/actions/poweroff").action 'Hard uitzetten' 120
}

function Start-VpsMachine($Server) {
    Write-Stap "Server $($Server.name) aanzetten..."
    Wait-Action (Invoke-Hcloud POST "/servers/$($Server.id)/actions/poweron").action 'Aanzetten' 300
}

# Alleen CPU en RAM wisselen; de schijf blijft even groot, zodat terug naar klein altijd kan.
function Set-Grootte($Server, [string]$TypeName) {
    $s = (Invoke-Hcloud GET "/servers/$($Server.id)").server
    if ($s.server_type.name -eq $TypeName) { return }
    Write-Stap "Type wisselen van $($s.server_type.name) naar $TypeName (alleen CPU en RAM)..."
    $body = @{ server_type = $TypeName; upgrade_disk = $false }
    Wait-Action (Invoke-Hcloud POST "/servers/$($s.id)/actions/change_type" $body).action 'Type wisselen' 900
}

function Set-IpBewaren($IpId) {
    $pip = (Invoke-Hcloud GET "/primary_ips/$IpId").primary_ip
    $labels = ConvertTo-LabelTable $pip.labels
    if (-not $pip.auto_delete -and $labels['slopslurper'] -eq 'ip') { return }
    $labels['slopslurper'] = 'ip'
    $null = Invoke-Hcloud PUT "/primary_ips/$IpId" @{ auto_delete = $false; labels = $labels }
}

# ---------------------------------------------------------------- SSH

function Get-KnownHostsArgs([string]$KnownHosts) {
    if (-not $KnownHosts) { return @() }
    return @('-o', "UserKnownHostsFile=$KnownHosts", '-o', 'StrictHostKeyChecking=accept-new', '-o', 'LogLevel=ERROR')
}

# Voert een commando uit op de server als slop; geeft de exitcode terug.
# Gebruik in $Command geen dubbele aanhalingstekens (PowerShell 5.1 geeft die niet goed door).
function Invoke-Remote {
    param([string]$Ip, [string]$Command, [string]$KnownHosts, [switch]$Stil)
    $ErrorActionPreference = 'Continue'
    $a = @($SshOpts) + @(Get-KnownHostsArgs $KnownHosts)
    if ($Stil) { $a += @('-o', 'BatchMode=yes') }
    $a += @("slop@$Ip", $Command)
    if ($Stil) { & ssh.exe @a 2>&1 | Out-Null } else { & ssh.exe @a | Out-Host }
    return $LASTEXITCODE
}

function Invoke-Scp {
    param([string[]]$Argumenten, [string]$KnownHosts)
    $ErrorActionPreference = 'Continue'
    $a = @($SshOpts) + @(Get-KnownHostsArgs $KnownHosts) + @($Argumenten)
    & scp.exe @a | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "Kopieren met scp is mislukt (code $LASTEXITCODE)." }
}

function Test-Poort([string]$Ip, [int]$Poort) {
    $c = New-Object Net.Sockets.TcpClient
    try {
        $iar = $c.BeginConnect($Ip, $Poort, $null, $null)
        return ($iar.AsyncWaitHandle.WaitOne(3000) -and $c.Connected)
    } catch { return $false }
    finally { $c.Close() }
}

# Geeft de foutmelding van ssh terug als inloggen niet lukt (leeg als het wel lukt).
function Get-SshFout([string]$Ip, [string]$KnownHosts) {
    $ErrorActionPreference = 'Continue'
    $a = @($SshOpts) + @(Get-KnownHostsArgs $KnownHosts) + @('-o', 'BatchMode=yes', "slop@$Ip", 'true')
    $uit = (& ssh.exe @a 2>&1 | ForEach-Object { "$_" }) -join "`n"
    if ($LASTEXITCODE -eq 0) { return '' }
    return $uit
}

function Wait-Ssh([string]$Ip, [string]$KnownHosts, [int]$TimeoutSec = 300) {
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        if (Test-Poort $Ip 22) {
            $fout = Get-SshFout $Ip $KnownHosts
            if ($fout -eq '') { Write-Host ''; return }
            if ($fout -match 'HOST IDENTIFICATION HAS CHANGED|Host key verification failed') {
                Write-Host ''
                throw ("De SSH-host-sleutel van $Ip is anders dan je pc kent. Dat gebeurt als de server zonder " +
                       "'.\vps.ps1 installeer' (die de sleutels vastzet) uit een snapshot is gemaakt. De server draait gewoon. " +
                       "Oplossen: ssh-keygen -R $Ip, daarna een keer ssh slop@$Ip en de nieuwe sleutel accepteren met yes. " +
                       'Zie docs/vps-beheer.md, Problemen.')
            }
        }
        Write-Host -NoNewline '.'
        Start-Sleep -Seconds 5
    }
    Write-Host ''
    throw "SSH op $Ip is na $TimeoutSec seconden nog niet bereikbaar. Gebruikt je sleutel een wachtwoordzin? Zet dan ssh-agent aan (zie docs/vps-beheer.md)."
}

function Wait-Minecraft([string]$Ip, [string]$KnownHosts) {
    Write-Stap 'Wachten op SSH...'
    Wait-Ssh $Ip $KnownHosts
    Write-Stap 'Minecraft haalt de nieuwste versie van dev op, bouwt de plugin en start (een paar minuten)...'
    # 0 = dashboard luistert, 3 = service draait nog (bezig), 4 = service draait niet
    $check = 'if ss -Htln sport = :8080 | grep -q .; then exit 0; elif systemctl is-active --quiet slopslurper; then exit 3; else exit 4; fi'
    $deadline = (Get-Date).AddMinutes(12)
    $nietActief = 0
    while ((Get-Date) -lt $deadline) {
        $code = Invoke-Remote -Ip $Ip -Command $check -KnownHosts $KnownHosts -Stil
        if ($code -eq 0) { Write-Host ''; return $true }
        if ($code -eq 4) { $nietActief++ } else { $nietActief = 0 }
        if ($nietActief -ge 6) {
            Write-Host ''
            Write-Let 'slopslurper.service draait niet (meer). Kijk wat er mis ging:'
            Write-Host "  ssh slop@$Ip"
            Write-Host '  journalctl -u slopslurper -n 50'
            return $false
        }
        Write-Host -NoNewline '.'
        Start-Sleep -Seconds 5
    }
    Write-Host ''
    Write-Let "Het dashboard is na 12 minuten nog niet bereikbaar. Bekijk de console: ssh slop@$Ip en dan tmux attach -t mc"
    return $false
}

function Install-ServerBestanden([string]$Ip, [string]$KnownHosts) {
    $bestanden = @('slopslurper.service', 'slopslurper-start.sh', 'slopslurper-stop.sh', '99-slopslurper.cfg') | ForEach-Object { Join-Path (Join-Path $Root 'vps') $_ }
    foreach ($f in $bestanden) { if (-not (Test-Path $f)) { throw "$f ontbreekt." } }
    if ((Invoke-Remote -Ip $Ip -KnownHosts $KnownHosts -Command 'rm -rf /tmp/slopslurper-install && mkdir -p /tmp/slopslurper-install') -ne 0) {
        throw "Kan niet inloggen op slop@$Ip."
    }
    Invoke-Scp -Argumenten ($bestanden + "slop@$($Ip):/tmp/slopslurper-install/") -KnownHosts $KnownHosts
    $cmd = 'cd /tmp/slopslurper-install && sed -i ''s/\r$//'' * && ' +
           'sudo install -m 755 slopslurper-start.sh /usr/local/bin/slopslurper-start && ' +
           'sudo install -m 755 slopslurper-stop.sh /usr/local/bin/slopslurper-stop && ' +
           'sudo install -m 644 slopslurper.service /etc/systemd/system/slopslurper.service && ' +
           'sudo install -m 644 99-slopslurper.cfg /etc/cloud/cloud.cfg.d/99-slopslurper.cfg && ' +
           'sudo systemctl daemon-reload && sudo systemctl enable --quiet slopslurper && ' +
           'cd / && rm -rf /tmp/slopslurper-install'
    if ((Invoke-Remote -Ip $Ip -KnownHosts $KnownHosts -Command $cmd) -ne 0) { throw 'Installeren van de autostart is mislukt.' }
}

# ---------------------------------------------------------------- acties

function Show-Status {
    $srv = Get-OnzeServer
    $ip = Get-OnsIp
    $snaps = @(Get-Snapshots)
    $pricing = $null
    try { $pricing = (Invoke-Hcloud GET '/pricing').pricing } catch { }

    if (-not $srv -and -not $ip -and $snaps.Count -eq 0) {
        Write-Host 'Nog niet ingericht. Zet de oude server eenmalig over met: .\vps.ps1 verhuis'
        return
    }
    Write-Host ''
    if ($srv) {
        $type = Get-ServerType $srv.server_type.name
        $uur = Get-UurPrijs $type (Get-Locatie $srv)
        Write-Host ('Server:     AAN, {0} ({1} vCPU / {2} GB RAM / {3} GB schijf), status {4}' -f $type.name, $type.cores, $type.memory, $srv.primary_disk_size, $srv.status) -ForegroundColor Green
        if ($null -ne $uur) { Write-Host ('            kost EUR {0:N4} per uur, ongeveer EUR {1:N2} per dag' -f $uur, ($uur * 24)) }
    } else {
        Write-Host 'Server:     UIT (verwijderd). Je betaalt nu alleen de snapshot en het vaste IP.'
    }
    if ($ip) {
        $ipPrijs = $null
        if ($pricing) {
            try {
                $loc = Get-Locatie $ip
                $p = @(@($pricing.primary_ips | Where-Object { $_.type -eq 'ipv4' })[0].prices | Where-Object { $_.location -eq $loc })[0]
                $ipPrijs = [double]::Parse($p.price_monthly.net, $Inv)
            } catch { }
        }
        $regel = "Vast IP:    $($ip.ip)"
        if ($null -ne $ipPrijs) { $regel += ('  (EUR {0:N2} per maand)' -f $ipPrijs) }
        Write-Host $regel
    }
    if ($snaps.Count -gt 0) {
        $gbPrijs = $null
        if ($pricing) { try { $gbPrijs = [double]::Parse($pricing.image.price_per_gb_month.net, $Inv) } catch { } }
        Write-Host "Snapshots:  $($snaps.Count) (de nieuwste wordt gebruikt bij start)"
        foreach ($s in $snaps) {
            $gb = 0.0
            if ($s.image_size) { $gb = [double]$s.image_size }
            $regel = ('            {0}  {1:N1} GB' -f $s.created, $gb)
            if ($null -ne $gbPrijs) { $regel += ('  (EUR {0:N2} per maand)' -f ($gb * $gbPrijs)) }
            Write-Host $regel
        }
    }
    Write-Host '(Prijzen zonder btw.)'
    if ($srv -and $srv.status -eq 'running') { Show-Tunnel $srv.public_net.ipv4.ip }
}

function Start-Vps {
    $doelType = $KleinType
    if ($Groot) { $doelType = $GrootType }

    $srv = Get-OnzeServer
    if ($srv) {
        $ipAdres = $srv.public_net.ipv4.ip
        if ($srv.status -eq 'running') {
            if ($srv.server_type.name -ne $doelType) {
                Write-Let "De server draait al als $($srv.server_type.name). Wisselen kan alleen als hij uit staat: .\vps.ps1 stop en daarna opnieuw starten."
            }
            Write-Klaar 'De server draait al.'
            Show-Tunnel $ipAdres
            return
        }
        # Bestaat nog, maar staat uit (bijvoorbeeld na een mislukte stop)
        Stop-VpsMachine $srv
        Set-Grootte $srv $doelType
        Start-VpsMachine $srv
        $null = Wait-Minecraft $ipAdres
        Show-Tunnel $ipAdres
        return
    }

    $ip = Get-OnsIp
    if (-not $ip) { throw 'Geen vast IP gevonden (primary IP met label slopslurper=ip). Is de verhuizing al gedaan? Zie .\vps.ps1 status' }
    $snaps = @(Get-Snapshots | Where-Object { $_.status -eq 'available' })
    if ($snaps.Count -eq 0) { throw 'Geen snapshot gevonden (label slopslurper=snapshot). Zie .\vps.ps1 status' }
    $snap = $snaps[0]
    $loc = Get-Locatie $ip

    $klein = Get-ServerType $KleinType
    if ($snap.disk_size -gt $klein.disk) {
        throw "De snapshot komt van een schijf van $($snap.disk_size) GB, maar $KleinType heeft $($klein.disk) GB. Kies een type met een grotere schijf met -KleinType."
    }
    if (-not (Test-TypeBeschikbaar $klein $loc)) {
        throw "$KleinType is nu niet te bestellen in $($loc). Probeer het later opnieuw, of kies met -KleinType een ander x86-type met minstens $($snap.disk_size) GB schijf."
    }
    $doel = $klein
    if ($Groot) {
        $doel = Get-ServerType $GrootType
        if (-not (Test-TypeBeschikbaar $doel $loc)) { throw "$GrootType is nu niet te bestellen in $($loc). Start zonder -Groot, of kies een ander type met -GrootType." }
    }
    $uur = Get-UurPrijs $doel $loc
    if ($null -ne $uur) { Write-Host ('{0}: EUR {1:N4} per uur (zonder btw), elke start telt als minstens een heel uur.' -f $doel.name, $uur) }

    Write-Stap "Server aanmaken uit de snapshot van $($snap.created)..."
    $body = @{
        name               = $Naam
        server_type        = $KleinType
        image              = $snap.id
        location           = $loc
        start_after_create = $false
        labels             = @{ slopslurper = 'server' }
        public_net         = @{ enable_ipv4 = $true; enable_ipv6 = $false; ipv4 = $ip.id }
    }
    $r = Invoke-Hcloud POST '/servers' $body
    Wait-Action $r.action 'Server aanmaken' 900
    $srv = $r.server
    if ($Groot) { Set-Grootte $srv $GrootType }
    Start-VpsMachine $srv
    $ok = Wait-Minecraft $ip.ip
    if ($ok) { Write-Klaar 'De server draait.' }
    Show-Tunnel $ip.ip
}

function Stop-Vps {
    $srv = Get-OnzeServer
    if (-not $srv) {
        Write-Klaar 'Er draait geen server. Je betaalt nu alleen de snapshot en het vaste IP.'
        return
    }
    $ipAdres = $srv.public_net.ipv4.ip
    $ipId = $srv.public_net.ipv4.id
    if (-not $ipId) { throw 'De server heeft geen IPv4-adres; zonder vast IP stop ik niet.' }

    # Straks moet terugzetten op het kleine type lukken
    $klein = Get-ServerType $KleinType
    if ($srv.primary_disk_size -gt $klein.disk) {
        Write-Let "De schijf is $($srv.primary_disk_size) GB, groter dan die van $KleinType ($($klein.disk) GB). Starten kan daarna alleen met een type met minstens zo'n schijf (-KleinType)."
    }
    if (-not (Test-TypeBeschikbaar $klein (Get-Locatie $srv))) {
        $msg = "$KleinType is nu niet te bestellen in $(Get-Locatie $srv). Na verwijderen kun je de server misschien even niet op dat type terugzetten."
        if (-not $Force) { throw "$msg Er is niets veranderd. Gebruik -Force om toch door te gaan." }
        Write-Let $msg
    }

    if ($srv.status -eq 'running') {
        Write-Stap 'Minecraft netjes stoppen (wereld opslaan)...'
        $code = Invoke-Remote -Ip $ipAdres -Command 'sudo systemctl stop slopslurper'
        if ($code -ne 0) { Write-Let "Minecraft stoppen via SSH lukte niet (code $code). Bij het uitzetten stopt systemd hem alsnog netjes." }
    }
    Stop-VpsMachine $srv

    Write-Stap 'Snapshot maken (een paar minuten)...'
    $omschrijving = "slopslurper $(Get-Date -Format 'yyyy-MM-dd HH:mm') ($($srv.server_type.name))"
    $r = Invoke-Hcloud POST "/servers/$($srv.id)/actions/create_image" @{ type = 'snapshot'; description = $omschrijving; labels = @{ slopslurper = 'snapshot' } }
    Wait-Action $r.action 'Snapshot maken' 3600
    $img = (Invoke-Hcloud GET "/images/$($r.image.id)").image
    if ($img.status -ne 'available') {
        throw "De snapshot is niet beschikbaar (status $($img.status)). De server is NIET verwijderd; hij staat uit. Probeer .\vps.ps1 stop opnieuw, of zet hem weer aan met .\vps.ps1 start."
    }

    Set-IpBewaren $ipId

    Write-Stap 'Server verwijderen...'
    $d = Invoke-Hcloud DELETE "/servers/$($srv.id)"
    if ($d -and $d.action) { Wait-Action $d.action 'Server verwijderen' 300 }

    $alle = @(Get-Snapshots)
    if ($alle.Count -gt $Bewaar) {
        foreach ($oud in ($alle | Select-Object -Skip $Bewaar)) {
            Write-Host "Oude snapshot opruimen: $($oud.description)"
            $null = Invoke-Hcloud DELETE "/images/$($oud.id)"
        }
    }
    $gb = 0.0
    if ($img.image_size) { $gb = [double]$img.image_size }
    Write-Klaar ('Klaar. De server is uit en verwijderd; snapshot van {0:N1} GB bewaard, IP {1} blijft van jou.' -f $gb, $ipAdres)
    Write-Host 'Weer aanzetten: .\vps.ps1 start   (of .\vps.ps1 start -Groot)'
}

function Select-OudeServer {
    $alle = @((Invoke-Hcloud GET '/servers?per_page=50').servers)
    $namen = ($alle | ForEach-Object { $_.name }) -join ', '
    if ($OudeServer) {
        $m = @($alle | Where-Object { $_.name -eq $OudeServer })
        if ($m.Count -ne 1) { throw "Server '$OudeServer' niet gevonden. Servers in dit project: $namen" }
        return $m[0]
    }
    if ($alle.Count -eq 1) { return $alle[0] }
    if ($alle.Count -eq 0) { throw 'Er staan geen servers in dit Hetzner-project. Hoort het token bij het juiste project?' }
    throw "Er staan meerdere servers in dit project ($namen). Kies de oude met -OudeServer <naam>."
}

function Get-PubKey {
    $pad = $SshSleutel
    if (-not $pad) {
        foreach ($k in @('id_ed25519.pub', 'id_ecdsa.pub', 'id_rsa.pub')) {
            $p = Join-Path $env:USERPROFILE ".ssh\$k"
            if (Test-Path $p) { $pad = $p; break }
        }
    }
    if (-not $pad -or -not (Test-Path $pad)) { throw 'Geen publieke SSH-sleutel gevonden. Geef hem op met -SshSleutel <pad naar .pub>.' }
    $key = (Get-Content $pad | Select-Object -First 1).Trim()
    if ($key -notmatch '^(ssh-|ecdsa-|sk-)') { throw "$pad lijkt geen publieke SSH-sleutel." }
    return $key
}

function Get-UbuntuImage($Oud) {
    $imgs = @((Invoke-Hcloud GET '/images?type=system&architecture=x86&per_page=50').images |
        Where-Object { $_.os_flavor -eq 'ubuntu' -and $_.status -eq 'available' -and -not $_.deprecated })
    if ($Oud.image -and $Oud.image.os_flavor -eq 'ubuntu') {
        $zelfde = @($imgs | Where-Object { $_.os_version -eq $Oud.image.os_version })
        if ($zelfde.Count -gt 0) { return $zelfde[0] }
    }
    $best = $imgs | Sort-Object { try { [version]$_.os_version } catch { [version]'0.0' } } -Descending | Select-Object -First 1
    if (-not $best) { throw 'Geen Ubuntu-image gevonden bij Hetzner.' }
    return $best
}

function Start-Verhuis {
    if (Get-OnzeServer) { throw 'Er is al een server met label slopslurper=server: de verhuizing is al gedaan. Gebruik start, stop en status.' }
    if (Get-OnsIp) { throw 'Er is al een vast IP met label slopslurper=ip: de verhuizing is al gedaan.' }

    $oud = Select-OudeServer
    $oudIp = $oud.public_net.ipv4.ip
    $oudIpId = $oud.public_net.ipv4.id
    if (-not $oudIpId) { throw "$($oud.name) heeft geen IPv4-adres." }
    if ($oud.status -ne 'running') { throw "Zet $($oud.name) eerst aan: de wereld wordt van de draaiende server gekopieerd." }
    $loc = Get-Locatie $oud
    $klein = Get-ServerType $KleinType
    if (-not (Test-TypeBeschikbaar $klein $loc)) { throw "$KleinType is nu niet te bestellen in $($loc). Probeer later opnieuw of kies een ander type met -KleinType." }
    $null = Get-ServerType $GrootType
    $pub = Get-PubKey
    $image = Get-UbuntuImage $oud
    $cloudInit = Join-Path $Root 'vps\cloud-init.yaml'
    if (-not (Test-Path $cloudInit)) { throw "$cloudInit ontbreekt." }

    $tempRoot = [IO.Path]::GetTempPath()
    if ($tempRoot -match ' ') { throw "De tijdelijke map ($tempRoot) bevat een spatie; dat gaat mis met ssh. Zet TEMP tijdelijk naar een map zonder spatie." }
    $werk = Join-Path $tempRoot 'slopslurper-verhuis'
    if (Test-Path $werk) { Remove-Item -Recurse -Force $werk }
    New-Item -ItemType Directory -Path $werk | Out-Null
    $kh = Join-Path $werk 'known_hosts'

    Write-Host ''
    Write-Host "Oude server:   $($oud.name), $($oud.server_type.name), $oudIp, $($loc)"
    Write-Host "Nieuwe server: $Naam, $KleinType ($($klein.cores) vCPU / $($klein.memory) GB / $($klein.disk) GB schijf), $($image.description)"
    Write-Host ''
    Write-Host 'Dit gebeurt er:'
    Write-Host '  1. Nieuwe server aanmaken en inrichten (Java, git, tmux, firewall, repo op dev, autostart)'
    Write-Host '  2. Minecraft op de oude server netjes stoppen'
    Write-Host '  3. run/ (wereld, plugin-data, BlueMap), SSH-sleutels en de host-sleutel overzetten via je pc'
    Write-Host "  4. Beide servers uitzetten en IP $oudIp naar de nieuwe server verhuizen"
    Write-Host '  5. Nieuwe server aanzetten; Minecraft start vanzelf'
    Write-Host "De oude server wordt NIET verwijderd: hij blijft uit staan als '$($oud.name)-oud'. Verwijder hem zelf in de console als alles werkt."
    Write-Host 'Minecraft is ongeveer 15 minuten offline.'
    Write-Host ''
    if ((Read-Host 'Typ ja om te beginnen') -ne 'ja') { Write-Host 'Gestopt; er is niets veranderd.'; return }

    $fase = 'begin'
    $hernoemd = $false
    $oudNieuweNaam = "$($oud.name)-oud"
    Push-Location $werk
    try {
        if ($oud.name -eq $Naam) {
            $null = Invoke-Hcloud PUT "/servers/$($oud.id)" @{ name = $oudNieuweNaam }
            $hernoemd = $true
        }

        Write-Stap "Nieuwe server aanmaken ($KleinType)..."
        $ud = (Get-Content $cloudInit -Raw).Replace("`r`n", "`n").Replace('__SSH_KEY__', $pub)
        $body = @{
            name               = $Naam
            server_type        = $KleinType
            image              = $image.id
            location           = $loc
            user_data          = $ud
            start_after_create = $true
            labels             = @{ slopslurper = 'server' }
            public_net         = @{ enable_ipv4 = $true; enable_ipv6 = $false }
        }
        $keys = @((Invoke-Hcloud GET '/ssh_keys').ssh_keys | ForEach-Object { $_.id })
        if ($keys.Count -gt 0) { $body.ssh_keys = $keys }
        $r = Invoke-Hcloud POST '/servers' $body
        $nieuw = $r.server
        $fase = 'nieuw'
        Wait-Action $r.action 'Nieuwe server aanmaken' 900
        $tmpIp = $nieuw.public_net.ipv4.ip
        $tmpIpId = $nieuw.public_net.ipv4.id

        Write-Stap "Wachten tot de nieuwe server ($tmpIp) is ingericht (3 tot 8 minuten)..."
        Wait-Ssh $tmpIp $kh 900
        $code = Invoke-Remote -Ip $tmpIp -KnownHosts $kh -Command 'cloud-init status --wait >/dev/null; test -d /home/slop/SlopSlurperPlugin/.git && command -v java >/dev/null && command -v tmux >/dev/null'
        if ($code -ne 0) { throw "De nieuwe server is niet goed ingericht. Kijk met: ssh slop@$tmpIp en dan: cloud-init status --long" }

        Write-Stap 'Autostart installeren...'
        Install-ServerBestanden $tmpIp $kh

        Write-Stap 'Minecraft op de oude server netjes stoppen...'
        $fase = 'oud-gestopt'
        $code = Invoke-Remote -Ip $oudIp -Command 'if tmux has-session -t mc 2>/dev/null; then tmux send-keys -t mc C-u; tmux send-keys -t mc stop Enter; fi; for i in $(seq 1 150); do pgrep -f ''[p]aper.jar'' >/dev/null || exit 0; sleep 1; done; exit 1'
        if ($code -ne 0) { throw 'Minecraft op de oude server is niet binnen 150 seconden gestopt.' }

        Write-Stap 'Inpakken op de oude server...'
        $code = Invoke-Remote -Ip $oudIp -Command 'tar -C /home/slop -czf /home/slop/slopslurper-data.tgz SlopSlurperPlugin/run .ssh/authorized_keys && sudo tar -czf /home/slop/slopslurper-hostkeys.tgz /etc/ssh/ssh_host_* 2>/dev/null && sudo chown slop: /home/slop/slopslurper-hostkeys.tgz && chmod 600 /home/slop/slopslurper-data.tgz /home/slop/slopslurper-hostkeys.tgz && du -h /home/slop/slopslurper-data.tgz'
        if ($code -ne 0) { throw 'Inpakken op de oude server is mislukt.' }

        Write-Stap 'Downloaden naar je pc...'
        Invoke-Scp -Argumenten @("slop@$($oudIp):/home/slop/slopslurper-data.tgz", "slop@$($oudIp):/home/slop/slopslurper-hostkeys.tgz", '.')
        $null = Invoke-Remote -Ip $oudIp -Command 'rm -f /home/slop/slopslurper-data.tgz /home/slop/slopslurper-hostkeys.tgz'

        Write-Stap 'Uploaden naar de nieuwe server...'
        Invoke-Scp -Argumenten @('slopslurper-data.tgz', 'slopslurper-hostkeys.tgz', "slop@$($tmpIp):/home/slop/") -KnownHosts $kh
        Remove-Item -Force (Join-Path $werk 'slopslurper-hostkeys.tgz')

        Write-Stap 'Uitpakken op de nieuwe server...'
        $cmd = 'cp /home/slop/.ssh/authorized_keys /tmp/ak-cloudinit && ' +
               'tar -C /home/slop -xzf /home/slop/slopslurper-data.tgz && ' +
               'cat /tmp/ak-cloudinit >> /home/slop/.ssh/authorized_keys && ' +
               'awk ''!seen[$0]++'' /home/slop/.ssh/authorized_keys > /tmp/ak-samen && cat /tmp/ak-samen > /home/slop/.ssh/authorized_keys && ' +
               'chmod 700 /home/slop/.ssh && chmod 600 /home/slop/.ssh/authorized_keys && ' +
               'sudo tar -C / -xzf /home/slop/slopslurper-hostkeys.tgz && ' +
               'rm -f /home/slop/slopslurper-data.tgz /home/slop/slopslurper-hostkeys.tgz /tmp/ak-cloudinit /tmp/ak-samen'
        if ((Invoke-Remote -Ip $tmpIp -KnownHosts $kh -Command $cmd) -ne 0) { throw 'Uitpakken op de nieuwe server is mislukt.' }

        $fase = 'uit'
        Stop-VpsMachine $oud
        Stop-VpsMachine $nieuw

        $fase = 'ip'
        Write-Stap "IP $oudIp naar de nieuwe server verhuizen..."
        Wait-Action (Invoke-Hcloud POST "/primary_ips/$oudIpId/actions/unassign").action 'IP losmaken van de oude server' 120
        Set-IpBewaren $oudIpId
        Wait-Action (Invoke-Hcloud POST "/primary_ips/$tmpIpId/actions/unassign").action 'Tijdelijk IP losmaken' 120
        $null = Invoke-Hcloud DELETE "/primary_ips/$tmpIpId"
        Wait-Action (Invoke-Hcloud POST "/primary_ips/$oudIpId/actions/assign" @{ assignee_id = $nieuw.id; assignee_type = 'server' }).action 'IP toewijzen aan de nieuwe server' 120
        $fase = 'ip-klaar'

        if (-not $hernoemd -and $oud.name -ne $oudNieuweNaam) {
            $null = Invoke-Hcloud PUT "/servers/$($oud.id)" @{ name = $oudNieuweNaam }
        }

        Start-VpsMachine $nieuw
        $ok = Wait-Minecraft $oudIp
        Write-Host ''
        if ($ok) { Write-Klaar 'Verhuizing klaar. De nieuwe server draait.' } else { Write-Let 'De verhuizing is gedaan, maar Minecraft draait nog niet goed; zie hierboven.' }
        Show-Tunnel $oudIp
        Write-Host ''
        Write-Host "Controleer de wereld, het dashboard en BlueMap. Werkt alles? Verwijder dan '$oudNieuweNaam' in de Hetzner Console"
        Write-Host '(die kost tot dan nog steeds geld, ook uit). Daarna: .\vps.ps1 stop als je klaar bent.'
    } catch {
        Write-Host ''
        Write-Host "FOUT: $($_.Exception.Message)" -ForegroundColor Red
        Write-Host 'Wat nu:' -ForegroundColor Yellow
        $oudeNaamNu = $oud.name
        if ($hernoemd) { $oudeNaamNu = $oudNieuweNaam }
        switch ($fase) {
            'begin' {
                Write-Host '  Er is niets veranderd aan de servers.'
                if ($hernoemd) { Write-Host "  De oude server heet nu '$oudNieuweNaam'; hernoem hem terug naar '$Naam' in de console." }
            }
            'nieuw' {
                Write-Host '  De oude server is niet veranderd en draait gewoon.'
                Write-Host "  Verwijder de half ingerichte server '$Naam' in de Hetzner Console en probeer opnieuw."
                if ($hernoemd) { Write-Host "  Hernoem daarna '$oudNieuweNaam' terug naar '$Naam'." }
            }
            'oud-gestopt' {
                Write-Host "  Minecraft op de oude server ($oudIp) staat misschien uit. Start hem weer:"
                Write-Host "    ssh slop@$oudIp, dan tmux new -s mc (of tmux attach -t mc),"
                Write-Host '    cd ~/SlopSlurperPlugin && MEMORY=6G ./start-server.sh'
                Write-Host "  Verwijder de nieuwe server '$Naam' in de console en probeer opnieuw."
            }
            'uit' {
                Write-Host "  Zet de oude server '$oudeNaamNu' weer aan in de Hetzner Console en start Minecraft (zie docs/server-toegang.md)."
                Write-Host "  Verwijder de nieuwe server '$Naam' en probeer opnieuw."
            }
            'ip' {
                Write-Host "  Het IP $oudIp is misschien losgemaakt van de oude server. Ga in de Hetzner Console naar Primary IPs"
                Write-Host "  en wijs het toe aan '$oudeNaamNu' (terug) of aan '$Naam' (nieuw), en zet die server aan."
            }
            'ip-klaar' {
                Write-Host "  Het IP staat al op de nieuwe server. Zet die aan met .\vps.ps1 start en kijk met .\vps.ps1 status."
            }
        }
        throw
    } finally {
        Pop-Location
        if (Test-Path $werk) { Remove-Item -Recurse -Force $werk -ErrorAction SilentlyContinue }
    }
}

# Alleen lezen: kijkt of alles klaar is voor 'verhuis', zonder iets te veranderen.
function Test-Verhuis {
    $problemen = New-Object System.Collections.Generic.List[string]
    function Write-Ok([string]$T) { Write-Host "  [ok]   $T" -ForegroundColor Green }
    function Write-Nee([string]$T) { Write-Host "  [FOUT] $T" -ForegroundColor Red; $problemen.Add($T) }
    function Write-Info([string]$T) { Write-Host "  [info] $T" }

    Write-Stap 'Hetzner'
    $null = Invoke-Hcloud GET '/servers?per_page=1'
    Write-Ok 'API-token werkt'
    if (Get-OnzeServer) { Write-Nee 'Er is al een server met label slopslurper=server (verhuizing al gedaan?)' } else { Write-Ok 'Nog geen nieuwe server' }
    if (Get-OnsIp) { Write-Nee 'Er is al een vast IP met label slopslurper=ip (verhuizing al gedaan?)' } else { Write-Ok 'Nog geen vast IP met label' }

    $oud = $null
    try { $oud = Select-OudeServer } catch { Write-Nee $_.Exception.Message }
    if (-not $oud) { Write-Host ''; Write-Host 'Los eerst de fouten hierboven op.' -ForegroundColor Red; return }
    $oudIp = $oud.public_net.ipv4.ip
    Write-Ok ("Oude server: {0}, {1}, {2} GB schijf, {3}, {4}, status {5}" -f $oud.name, $oud.server_type.name, $oud.primary_disk_size, $oudIp, (Get-Locatie $oud), $oud.status)
    if ($oud.status -ne 'running') { Write-Nee 'De oude server staat uit; zet hem aan voor de verhuizing' }
    if ($oud.public_net.ipv4.id) {
        $pip = (Invoke-Hcloud GET "/primary_ips/$($oud.public_net.ipv4.id)").primary_ip
        Write-Ok ("IP {0} is een primary IP (auto_delete={1}); het script zet auto_delete uit voor het verhuist" -f $pip.ip, $pip.auto_delete)
    } else { Write-Nee 'De oude server heeft geen IPv4-adres' }

    $loc = Get-Locatie $oud
    foreach ($naamType in @($KleinType, $GrootType)) {
        try {
            $t = Get-ServerType $naamType
            $uur = Get-UurPrijs $t $loc
            $prijs = ''
            if ($null -ne $uur) { $prijs = (', EUR {0:N4} per uur' -f $uur) }
            if (Test-TypeBeschikbaar $t $loc) { Write-Ok ("{0}: {1} vCPU / {2} GB / {3} GB schijf, te bestellen in {4}{5}" -f $t.name, $t.cores, $t.memory, $t.disk, $loc, $prijs) }
            else { Write-Nee "$($t.name) is nu niet te bestellen in $($loc)" }
            if (Test-TypeUitgefaseerd $t $loc) { Write-Nee "$($t.name) wordt door Hetzner uitgefaseerd" }
        } catch { Write-Nee $_.Exception.Message }
    }
    try { $img = Get-UbuntuImage $oud; Write-Ok "Image voor de nieuwe server: $($img.description)" } catch { Write-Nee $_.Exception.Message }
    $sshKeys = @((Invoke-Hcloud GET '/ssh_keys').ssh_keys)
    if ($sshKeys.Count -gt 0) { Write-Info "$($sshKeys.Count) SSH-sleutel(s) in het Hetzner-project: die gaan naar root (root-login staat daarna uit)" }
    else { Write-Info 'Geen SSH-sleutels in het Hetzner-project: Hetzner mailt dan een root-wachtwoord, maar root wordt meteen vergrendeld' }

    Write-Stap 'Je pc'
    try { $null = Get-PubKey; Write-Ok 'Publieke SSH-sleutel gevonden' } catch { Write-Nee $_.Exception.Message }
    if (Test-Path (Join-Path $Root 'vps\cloud-init.yaml')) { Write-Ok 'vps/cloud-init.yaml aanwezig' } else { Write-Nee 'vps/cloud-init.yaml ontbreekt' }
    foreach ($f in @('slopslurper.service', 'slopslurper-start.sh', 'slopslurper-stop.sh', '99-slopslurper.cfg')) {
        if (-not (Test-Path (Join-Path $Root "vps\$f"))) { Write-Nee "vps/$f ontbreekt" }
    }
    $tempRoot = [IO.Path]::GetTempPath()
    if ($tempRoot -match ' ') { Write-Nee "De tijdelijke map ($tempRoot) bevat een spatie" } else { Write-Ok "Tijdelijke map: $tempRoot" }
    $drive = (Get-Item $tempRoot).PSDrive
    $vrijGb = [math]::Round($drive.Free / 1GB, 1)
    if ($vrijGb -lt 3) { Write-Nee "Maar $vrijGb GB vrij op $($drive.Name):, er is ongeveer 1 GB nodig" } else { Write-Ok "$vrijGb GB vrij op $($drive.Name):" }

    Write-Stap 'Oude server via SSH'
    if ((Invoke-Remote -Ip $oudIp -Command 'true' -Stil) -ne 0) {
        Write-Nee "Inloggen op slop@$oudIp zonder vragen lukt niet (wachtwoordzin? zet ssh-agent aan)"
    } else {
        Write-Ok "Inloggen op slop@$oudIp werkt"
        if ((Invoke-Remote -Ip $oudIp -Command 'sudo -n true' -Stil) -eq 0) { Write-Ok 'sudo zonder wachtwoord werkt (nodig voor de host-sleutel)' } else { Write-Nee 'sudo zonder wachtwoord werkt niet op de oude server' }
        if ((Invoke-Remote -Ip $oudIp -Command 'test -d /home/slop/SlopSlurperPlugin/run' -Stil) -eq 0) { Write-Ok 'run/ gevonden' } else { Write-Nee 'Geen ~/SlopSlurperPlugin/run op de oude server' }
        if ((Invoke-Remote -Ip $oudIp -Command 'tmux has-session -t mc' -Stil) -eq 0) { Write-Ok 'Minecraft draait in tmux-sessie mc (wordt netjes gestopt)' } else { Write-Info 'Geen tmux-sessie mc: Minecraft draait nu niet' }
        Write-Host '  Grootte en vrije ruimte op de oude server:'
        $null = Invoke-Remote -Ip $oudIp -Command 'du -sh /home/slop/SlopSlurperPlugin/run; df -h /tmp | tail -1'
    }

    Write-Host ''
    if ($problemen.Count -eq 0) {
        Write-Klaar 'Alles klaar voor: .\vps.ps1 verhuis'
        Write-Host 'Er is niets veranderd.'
    } else {
        Write-Host "$($problemen.Count) probleem/problemen gevonden; los die eerst op. Er is niets veranderd." -ForegroundColor Red
    }
}

function Install-OpDraaiendeServer {
    $srv = Get-OnzeServer
    if (-not $srv -or $srv.status -ne 'running') { throw 'Er draait geen server. Start hem eerst met .\vps.ps1 start' }
    $ipAdres = $srv.public_net.ipv4.ip
    Install-ServerBestanden $ipAdres $null
    Write-Klaar "Autostart bijgewerkt op $ipAdres. Gebruikt vanaf de volgende start (of nu: ssh slop@$ipAdres en sudo systemctl restart slopslurper)."
}

# ---------------------------------------------------------------- hoofdprogramma

try {
    if ($Actie -eq 'token') { Save-Token; return }
    $script:Token = Get-Token
    if (-not $script:Token) { Save-Token }
    switch ($Actie) {
        'status' { Show-Status }
        'start' { Start-Vps }
        'stop' { Stop-Vps }
        'controle' { Test-Verhuis }
        'verhuis' { Start-Verhuis }
        'installeer' { Install-OpDraaiendeServer }
    }
} catch {
    if ($Actie -ne 'verhuis') { Write-Host "FOUT: $($_.Exception.Message)" -ForegroundColor Red }
    exit 1
}
