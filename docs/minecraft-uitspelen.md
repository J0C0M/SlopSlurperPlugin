# Minecraft uitspelen: van lege handen tot de Ender Dragon

Deze gids beschrijft de hele weg die een bot moet afleggen om Minecraft uit te spelen, met per fase wat hij nodig heeft, wat er mis kan gaan en wanneer hij verder mag. De doelen die daaruit volgen, staan in [bot-doelen.md](bot-doelen.md).

Geschreven voor onze server: **Minecraft Java 1.21.11 op Paper, moeilijkheid normal**, view- en simulation-distance 10, `allow-flight=false`, geen vaste seed.

**Hoe betrouwbaar zijn de getallen?**

| Teken | Betekenis |
|---|---|
| ✅ | Uit de speldata van onze eigen serverversie, of gemeten op een testserver |
| (geen teken) | Algemene kennis van het spel, niet nagemeten. Eerst testen als een bot er blind op moet vertrouwen |

## Inhoud

1. [De route in het kort](#1-de-route-in-het-kort)
2. [Overleven: regels die altijd gelden](#2-overleven-regels-die-altijd-gelden)
3. [Fase 0: spawn en eerste dag](#3-fase-0-spawn-en-eerste-dag)
4. [Fase 1: eten, basis en eerste nacht](#4-fase-1-eten-basis-en-eerste-nacht)
5. [Fase 2: ijzer](#5-fase-2-ijzer)
6. [Fase 3: diamant](#6-fase-3-diamant)
7. [Fase 4: enchanten en sterker worden](#7-fase-4-enchanten-en-sterker-worden)
8. [Fase 5: het Netherportaal](#8-fase-5-het-netherportaal)
9. [Fase 6: de Nether](#9-fase-6-de-nether)
10. [Fase 7: enderparels en ogen](#10-fase-7-enderparels-en-ogen)
11. [Fase 8: het stronghold](#11-fase-8-het-stronghold)
12. [Fase 9: de Ender Dragon](#12-fase-9-de-ender-dragon)
13. [Na de draak](#13-na-de-draak)
14. [Naslag: mobs](#14-naslag-mobs)
15. [Naslag: grondstoffen en recepten](#15-naslag-grondstoffen-en-recepten)
16. [Naslag: structuren en buit](#16-naslag-structuren-en-buit)
17. [Zijpaden](#17-zijpaden)
18. [Met meer bots op één server](#18-met-meer-bots-op-één-server)

---

## 1. De route in het kort

```
hout → steen → eten → kolen → ijzer → schild + armor + emmer
     → diamant → (enchanten) → obsidiaan → Nether
     → fort: blaze rods ─┐
     → enderparels ──────┴→ ogen → stronghold → End → kristallen → draak
```

"Uitgespeeld" betekent: de Ender Dragon is dood en de speler stapt door het uitgangsportaal (de aftiteling).

### Wat strikt nodig is

Alles hieronder is verplicht. De rest van de gids gaat over het overleven onderweg.

| Nodig | Waarvoor | Minimaal |
|---|---|---|
| Houweel van steen of beter | ijzer mijnen | 1 |
| IJzer | emmer (3) + vuursteen-en-staal (1) | 4 |
| Een brandend Netherportaal | naar de Nether | 10 obsidiaan (zonder hoeken) |
| Blaze rods | blaze powder: 1 rod = 2 powder ✅ | 6 voor 12 ogen |
| Enderparels | 1 per oog ✅ | 12 |
| Ogen van Ender | portaal (12 vakken) + zoeken | 12 tot 16 |
| Iets om de draak te doden | 200 hp ✅ | zwaard of boog |

Diamant is dus **niet** verplicht: obsidiaan kun je met een emmer gieten. Voor een bot is diamant wel verstandig, want het maakt alles daarna veiliger.

### Drie tempo's

| Tempo | Wat | Voor bots |
|---|---|---|
| Veilig | volledig diamant, enchants, brandwerende drankjes | **Aanbevolen als einddoel**: weinig precisie nodig |
| Normaal | volledig ijzer, schild, boog, diamanten houweel en zwaard | Haalbaar, meer doden |
| Speedrun | nauwelijks armor, bedden als bom, ruilen met piglins | Niet doen: draait om timing en improvisatie |

### Poorten tussen de fasen

Een bot gaat pas door als hij aan de eisen voldoet. Zo komt hij niet half voorbereid in de Nether.

| Naar | Minimale eisen |
|---|---|
| IJzer (onder de grond) | stenen houweel, stenen zwaard, 4+ gekookt eten, 8+ fakkels, 32+ blokken |
| Diamant (diep) | ijzeren houweel, 3+ stuks ijzeren armor, schild, 8+ eten, 32 fakkels, emmer water |
| Nether | volledig ijzer of beter, waarvan **1 stuk goud**, schild, zwaard, boog + 32 pijlen, 16+ eten, 64+ cobblestone, vuursteen-en-staal, lege uitrusting-reserve thuis |
| Stronghold | 14+ ogen, bed, 16+ eten, 64+ blokken, houweel, fakkels |
| End | volledig diamant (of ijzer met enchants), boog + 64 pijlen, 128 blokken, 16+ goed eten, emmer water, spawnpunt vlakbij het portaal |

---

## 2. Overleven: regels die altijd gelden

Dit hoofdstuk gaat vóór alles. Een bot verliest veel meer tijd aan doodgaan dan aan langzaam spelen.

### 2.1 Voorrang

Van boven naar beneden: de eerste die waar is, wint.

1. **Vallen in de leegte of in lava staan**: eruit, nu.
2. **Hoofd in een blok** (stikken): vrijhakken.
3. **Lucht bijna op**: naar lucht.
4. **In brand**: water of doorlopen uit het vuur.
5. **Creeper binnen 4 blokken**: weg of schild omhoog.
6. **Hp laag**: weg van de vijand, muurtje bouwen, eten.
7. **Aangevallen**: vechten of vluchten.
8. **Honger onder 18**: eten zodra het veilig is.
9. **Gereedschap bijna op**: vervangen.
10. **Inventaris bijna vol**: opruimen.
11. **Nacht**: slapen of ondergronds werken.
12. Het doel waar hij mee bezig was.

### 2.2 Gezondheid en honger

- 20 hp = 10 hartjes. 20 honger = 10 kippenpootjes.
- **Honger 18 of hoger**: je geneest vanzelf, ongeveer 1 hp per 4 seconden.
- **Honger 20 én saturatie over**: snel genezen, ongeveer 1 hp per halve seconde. Goed eten is dus ook je geneesmiddel.
- **Honger 6 of lager**: niet meer sprinten. Vluchten lukt dan niet.
- **Honger 0**: schade. Op normal stopt dat bij 1 hp, op hard ga je dood.
- Sprinten, springen, vechten en genezen kosten honger. Sprint-springen is het duurst.

| Eten | Honger ✅ | Saturatie ✅ | Oordeel |
|---|---|---|---|
| Gebakken rund- of varkensvlees | 8 | 12,8 | **Beste standaardeten** |
| Gouden wortel | 6 | 14,4 | Beste voor gevechten, kost goud |
| Gebakken schaap, gebakken zalm | 6 | 9,6 | Goed |
| Gebakken kip | 6 | 7,2 | Goed |
| Brood, gebakken aardappel, gebakken kabeljauw of konijn | 5 | 6 | Prima, onbeperkt uit een akker |
| Gouden appel | 4 | 9,6 | Bewaren: geeft regeneratie en extra hartjes |
| Appel | 4 | 2,4 | Nood |
| Rauw vlees | 2 tot 3 | laag | Alleen in nood; rauwe kip kan vergiftigen |
| Rotten flesh | 4 | 0,8 | Alleen als je anders verhongert |

### 2.3 Schade die geen mob is

| Gevaar | Wat er gebeurt | Voorkomen | Als het toch gebeurt |
|---|---|---|---|
| **Vallen** | 1 hp per blok boven de 3 | nooit recht naar beneden graven, sluipen langs randen, trap graven | emmer water onder je, of in water vallen |
| **Lava** | ongeveer 8 hp per seconde, spullen verbranden | niet blind graven onder y=-50; blok eerst bekijken | omhoog en eruit, water plaatsen (werkt niet in de Nether) |
| **Vuur** | 1 hp per seconde, blijft nabranden | niet vechten naast lava | water |
| **Verdrinken** | lucht is na ±15 s op, daarna 2 hp per seconde ✅ (gemeten: 1 hartje) | niet onder een plafond duiken | dichtstbijzijnde lucht zoeken, dán pas hakken |
| **Stikken** | vallend grind of zand op je hoofd | niet onder grind of zand graven | hoofdblok weghakken |
| **De leegte** (End) | dood, spullen weg | sluipen bij randen, reling bouwen | niets meer aan te doen |
| **Bevriezen** | poedersneeuw | leren laarzen, of er omheen | eruit lopen |
| **Bessenstruik, cactus, magmablok** | klein beetje schade | sluipen over magma | doorlopen |
| **Dripstone** | vallen op een punt doet veel meer pijn | niet springen in druipsteengrotten | |
| **Sculk shrieker** | roept na 4 waarschuwingen de Warden | **nooit** een ancient city in | sluipen en weggaan |

Onder water hakken duurt ongeveer 5 keer zo lang als je drijft: steen met een stenen houweel kost op de grond onder water 2,85 s en drijvend 14,1 s ✅.

### 2.4 Vechten

- **Wachten tussen slagen.** Een zwaard is na ±0,6 s weer op volle kracht, een bijl na ±1 s. Sneller klikken doet veel minder schade.
- **Kritieke klap:** slaan terwijl je valt geeft anderhalf keer schade.
- **Schild omhoog** houdt bijna alles van voren tegen: pijlen, vuurballen, creeper-explosies. Een bijl slaat het schild 5 seconden uit.
- **Nooit met de rug naar open terrein.** Een gang van één breed laat maar één vijand tegelijk toe.
- **Twee hoog is genoeg tegen grote mobs.** Endermen en wither skeletons passen niet onder een plafond van 2 blokken.
- **Vluchten doe je vroeg.** Bij 8 hp of minder tegen één vijand, bij 12 of minder tegen meer.

| Wapen | Schade per klap |
|---|---|
| Houten / stenen / ijzeren / diamanten zwaard | 4 / 5 / 6 / 7 |
| Stenen, ijzeren of diamanten bijl | 9 (langzamer) |
| Boog, volledig gespannen | 6 tot 10 |

### 2.5 Noodschuilplaats

De belangrijkste overlevingstruc, en voor een bot goed te programmeren: **bouw jezelf in.** Blokken op de vier zijden en boven je hoofd, 9 tot 10 blokken in totaal. Daarna eten tot je genezen bent. Sneller is: drie blokken de grond in en het gat boven je dichtmaken. Heb dus altijd 20 blokken bij de hand.

Werkt niet tegen: ghasts en creepers bij zwakke blokken (gebruik cobblestone, geen aarde of netherrack), en endermen die al binnen staan.

### 2.6 Licht en spawnen

- In de Overworld en de End spawnen monsters alleen waar **blokverlichting 0** is ✅. Eén fakkel om de 10 à 12 blokken is genoeg.
- **In de Nether helpt verlichting niet goed**: daar mag blokverlichting tot 15 zijn ✅ en geldt een grens van 7 op het totale licht ✅. Bouw daar liever dicht dan dat je op fakkels vertrouwt.
- Monsters spawnen niet binnen 24 blokken van een speler.

### 2.7 Dag en nacht

| Tijd (ticks) | Wat |
|---|---|
| 0 | zonsopgang |
| 12.500 | slapen kan (bij onweer altijd) |
| 13.000 | monsters verschijnen buiten |
| 23.500 | zombies en skeletten verbranden |
| 24.000 | nieuwe dag (20 minuten in het echt) |

- **Slapen zet je spawnpunt.** Doe dat bij elke nieuwe basis.
- **Drie nachten niet slapen** trekt phantoms aan. Bots die 's nachts mijnen, krijgen daar dus last van zodra ze weer buiten komen.
- In de Nether en de End **ontploft een bed** ✅.

### 2.8 Doodgaan

Je spullen liggen 5 minuten op de grond, maar die tijd loopt alleen als de chunk geladen is. Vuistregels:

1. Dood in lava of de leegte: vergeet het, begin opnieuw.
2. Bij het teruggaan nog een keer dood op dezelfde plek: laten liggen.
3. Ga niet terug zonder enig wapen en eten als de spullen in de Nether of diep onder de grond liggen.
4. **Reserve thuis** is belangrijker dan terughalen: een kist met een tweede set ijzer, wapen, eten en houweel. Dan kost een dood tien minuten in plaats van twee uur.

### 2.9 Inventaris

36 vakken. Vaste indeling scheelt veel fouten:

| Altijd houden | Nooit weggooien | Weg als het vol raakt |
|---|---|---|
| houweel, zwaard, bijl, schep | diamant, goud, ijzer, obsidiaan | aarde boven 1 stapel |
| schild (andere hand) | enderparels, blaze rods, ogen | granite, diorite, andesite, tuff |
| eten, fakkels, blokken | **flint, draad, veren** (pijlen en boog) | rotten flesh, zaailingen |
| emmer water, bed | gouden armor (1 stuk) | extra cobblestone boven 3 stapels |

---

## 3. Fase 0: spawn en eerste dag

**Doel:** stenen gereedschap binnen 5 minuten, eten en een plek voor de nacht binnen 10.

1. **Kijk rond.** Zijn er bomen, dieren, water, een dorp? In een woestijn, op zee of in de sneeuw: eerst weglopen naar bos of vlakte.
2. **8 tot 12 boomstammen** hakken met de hand.
3. Werkbank (4 planken), houten houweel.
4. **3 cobblestone** → stenen houweel. Het houten houweel gaat maar 59 keer mee ✅, dus sla de rest van hout over.
5. Stenen zwaard, bijl, schep. Neem 20+ cobblestone mee.
6. Oven (8 cobblestone).

**Let op**
- Hak de hele boom om; een boom half laten staan kost later zoektijd.
- Graaf nooit recht naar beneden of recht naar boven.
- Zie je een dorp: eerst daarheen. Bedden, eten, hooibalen (elk 9 graan) en vaak ijzer in de smederij.

**Klaar als:** stenen houweel, zwaard en bijl, oven, 20+ cobblestone.

**Snelle meevallers in de buurt van spawn**

| Vondst | Oplevert |
|---|---|
| Dorp | bed, brood, handelaren, ijzergolem (3 tot 5 ijzer ✅) |
| Scheepswrak (schatkist) | ijzer 97%, smaragd 74%, diamant 14% ✅ |
| Geruïneerd portaal | obsidiaan 46%, vuursteen-en-staal 46%, gouden spullen ✅ |
| Woestijntempel | 4 kisten met kans op gouden appel, ijzer, goud; pas op voor de TNT-val |

---

## 4. Fase 1: eten, basis en eerste nacht

### Eten
- 4 tot 6 dieren doden en het vlees bakken. Koe en varken geven het beste eten: koe 1 tot 3 stuks, varken 1 tot 3 ✅.
- **Laat altijd 2 dieren per soort leven**, anders is het gebied leeg.
- Voor de lange termijn: akker bij water (graan → brood). Eén waterblok houdt grond tot 4 blokken verderop nat.
- Koeien zijn extra waardevol: leer (0 tot 2 ✅) is nodig voor boeken.

### Bed
3 wol van dezelfde kleur + 3 planken ✅. Met een schaar geeft een schaap 1 tot 3 wol zonder dood te gaan.

### Kolen en fakkels
- Steenkool ligt het meest rond **y=96** en in bergen boven y=136 ✅.
- Geen steenkool: bak boomstammen tot houtskool.
- 1 kool + 1 stok = 4 fakkels ✅.

### Eerste nacht
Drie goede opties, in deze volgorde: slapen, ondergronds werken in een afgesloten gang, jezelf inbouwen. Buiten rondlopen zonder armor is de slechtste keuze.

### Basis
Klein beginnen: bed, werkbank, oven, kist, fakkels, deur. Schrijf de coördinaten op. De basis is waar je reserve ligt (zie 2.8).

**Klaar als:** 8+ gebakken eten, bed, 16 fakkels, basis met kist.

---

## 5. Fase 2: ijzer

### Waar
- **y=16** is de beste hoogte onder de grond, en hoog in de bergen (boven y=80, piek rond y=232) ligt het meeste ✅.
- Grotten zijn sneller dan een tunnel graven, maar gevaarlijker.

### Hoeveel

| Wat | IJzer ✅ |
|---|---|
| Emmer | 3 (neem er 2: 6) |
| Schild | 1 |
| Houweel | 3 |
| Zwaard | 2 |
| Borstplaat / broek / helm / laarzen | 8 / 7 / 5 / 4 = **24** |
| Schaar | 2 |
| Vuursteen-en-staal | 1 |
| **Totaal** | **39** |

### Volgorde
**Schild en emmer eerst.** Een schild kost 1 ijzer en houdt meer schade tegen dan welk stuk armor ook. Een emmer water redt je van lava, vuur en vallen. Daarna houweel, borstplaat, broek, zwaard, helm, laarzen.

Koperen gereedschap en armor (nieuw in deze versie) is een tussenstap: een koperen houweel gaat 190 keer mee tegen 131 voor steen ✅. Alleen doen als je toevallig veel koper hebt.

### Veilig mijnen
1. Trap naar beneden (2 hoog), nooit een schacht.
2. Fakkels altijd aan **dezelfde kant** (rechts heen = links terug). Een bot kan ook gewoon zijn route onthouden.
3. Kom je in een grot: eerst kijken en luisteren, dan fakkel plaatsen, dan pas lopen.
4. Hoor of zie je lava: blok ervoor zetten.
5. Omkeren bij: 2 of minder eten, houweel onder 25 keer, 5 of minder fakkels, of 3 of minder vrije vakken.

**Klaar als:** volledig ijzeren armor, schild, ijzeren houweel en zwaard, emmer water, 16+ eten.

---

## 6. Fase 3: diamant

### Waar
Diamant wordt vaker naarmate je dieper komt, tot aan de bodem (y=-64) ✅. **Graaf op y=-59 tot y=-54**: laag genoeg voor veel diamant, hoog genoeg om niet steeds op bedrock te stuiten. Lavameren in grotten liggen op y=-54 en lager.

Diamant die aan lucht grenst, komt minder vaak voor: een deel wordt bij het genereren weggelaten als er een grot naast zit ✅. Een tunnel graven levert op deze diepte dus relatief meer op dan grotten verkennen.

### Hoe: strookmijnen
- Hoofdgang van 2 hoog, daarna zijgangen met **2 blokken steen ertussen**.
- **Lava is hier de grootste doder.** Voor elk blok: is het blok erachter lava? Dan dichtzetten met cobblestone.
- Draag de emmer water in de snelbalk. Water op lava maakt obsidiaan (stilstaand) of cobblestone (stromend).
- Mijn diamant pas als alle blokken eromheen veilig zijn; valt hij in lava, dan is hij weg.

### Hoeveel

| Wat | Diamant ✅ |
|---|---|
| Houweel | 3 (**altijd eerst**, nodig voor obsidiaan) |
| Zwaard | 2 |
| Enchanttafel | 2 |
| Borstplaat / broek / helm / laarzen | 8 / 7 / 5 / 4 = 24 |
| **Totaal** | **31** |

Onderweg ook meenemen: redstone, lapis (nodig om te enchanten), goud (ijzeren houweel nodig, minstens 4 voor gouden laarzen) en obsidiaan.

**Klaar als:** diamanten houweel, liefst ook zwaard en borstplaat.

---

## 7. Fase 4: enchanten en sterker worden

Niet verplicht, wel de grootste stap in overlevingskans. Een bot mag dit overslaan en er later op terugkomen.

### Enchanttafel
- Tafel: 2 diamant, 4 obsidiaan, 1 boek ✅.
- Voor het hoogste niveau (30): **15 boekenplanken** = 45 boeken = 45 leer + 135 papier + 90 planken ✅.
- Zonder boekenplanken krijg je lage enchants. Dat is al nuttig: Protection I op elk stuk telt op.
- Betalen doe je met levels en lapis.

### Wat eerst

| Voorwerp | Beste keuzes |
|---|---|
| Armor | Protection (max 4 ✅); laarzen ook Feather Falling (max 4 ✅) |
| Zwaard | Sharpness, Looting (max 3 ✅: meer parels en rods) |
| Houweel | Efficiency, Unbreaking, Fortune (max 3 ✅: meer diamant per erts) |
| Boog | Power (max 5 ✅), Infinity (1 pijl is genoeg) |
| Helm | Respiration |

### XP
Kolen, redstone, lapis, diamant en nethererts mijnen, smelten, fokken, vechten. Een spawner met fakkels eromheen gecontroleerd laten werken is het snelst.

### Drankjes
**Brandwerendheid** is veruit het belangrijkst: lava en vuur doen dan niets, en de Nether wordt een ander spel. Brouwstandaard: 1 blaze rod + 3 steen ✅. Volgorde: waterfles → netherwrat → magma cream → redstone (langer).

Voor de draak ook nuttig: **slow falling** (de draak gooit je omhoog) en kracht.

---

## 8. Fase 5: het Netherportaal

### Obsidiaan krijgen

| Manier | Nodig | Tijd |
|---|---|---|
| Mijnen | diamanten houweel, water op een lavameer | 9,4 s per blok ✅, dus ±95 s voor 10 |
| Gieten | emmer water, emmer lava, blokken als mal | geen diamant nodig, wel precies werk |
| Afmaken | geruïneerd portaal in de buurt | hangt van het portaal af |

Met een ijzeren houweel lukt het niet: obsidiaan levert dan niets op ✅.

### Bouwen
- Binnenruimte 2 breed, 3 hoog; buiten 4 bij 5. **10 obsidiaan zonder hoeken**, 14 met.
- Aansteken met vuursteen-en-staal: 1 ijzer + 1 flint ✅. Flint valt uit grind met 10% kans ✅, dus reken op 10 tot 20 grind.
- Bouw het portaal bij je basis, met een hek of muur eromheen: er kunnen zombified piglins uit komen.

### Voor vertrek
- Slapen bij het portaal (spawnpunt).
- Waardevolle spullen die je niet nodig hebt in een kist.
- **Coördinaten van het portaal opslaan.** 1 blok in de Nether is 8 blokken in de Overworld ✅.

---

## 9. Fase 6: de Nether

De gevaarlijkste fase voor een bot. Alles hier is brandbaar, steil of vijandig.

### Wat er anders is
- **Water verdampt** ✅: de emmer water helpt hier niet.
- **Bedden ontploffen** ✅. Slapen kan niet; een respawn anchor (6 crying obsidian + 3 glowstone ✅) wel.
- **Lava stroomt sneller en verder** ✅. De lavazee ligt op y=32 ✅.
- Kompas en klok werken niet. Zelf coördinaten bijhouden dus.
- Het plafond is bedrock op y=127.

### Paklijst

| Wat | Hoeveel | Waarom |
|---|---|---|
| Gouden laarzen of helm **aan** | 1 | piglins laten je met rust ✅ |
| Cobblestone | 128+ | bruggen, muren; ghast-vuurballen breken het niet |
| Eten | 16+ | |
| Schild, zwaard, boog, 32+ pijlen | | blazes en ghasts |
| Houweel | 2 | netherrack hakt in een tel ✅ |
| Vuursteen-en-staal | 1 | **portaal kan door een ghast uitgaan** |
| Obsidiaan | 4+ (liefst 10) | portaal herstellen |
| Brandwerende drankjes | 2+ | als het kan |
| Gouden staven | 16+ | ruilen, of afleiden |

Niet meenemen: diamanten die je niet draagt, je enige bed, ogen.

### Aankomst
1. Blijf 5 seconden bij het portaal en kijk rond.
2. Sla de coördinaten op.
3. Bouw een muurtje van cobblestone om het portaal.
4. Zet een spoor: om de 10 blokken een cobblestone-paaltje.

### Gebieden

| Gebied | Gevaar | Advies |
|---|---|---|
| Nether wastes | zombified piglins, ghasts, piglins | goed doorheen te lopen |
| Crimson forest | hoglins, piglins | gouden stuk aan, hoglins ontwijken |
| **Warped forest** | bijna alleen endermen ✅ | **veiligste plek en de beste voor parels** |
| Soul sand valley | skeletten, ghasts; zand vertraagt | mijden |
| Basalt deltas | magma cubes, ghasts, gaten met lava | mijden |

### Bewegen
- Loop niet over de open lavazee. Graaf liever een **tunnel van 2 hoog** door netherrack: dat gaat snel en beschermt tegen ghasts.
- Bij graven: elk volgend blok kan lava zijn. Eerst controleren, dan hakken.
- Bruggen: sluipend bouwen, 1 breed met een randje, nooit met een ghast in zicht.

### Piglins
- **Draag 1 gouden stuk.** Zonder valt elke piglin aan.
- Ook met goud worden ze boos als je bij hen in de buurt een **kist opent** of **goud, gouderts of gilded blackstone hakt** ✅.
- **Piglin brutes** (50 hp ✅) in bastions vallen altijd aan. Goud helpt niet.
- **Ruilen:** goudstaaf laten vallen, 6 seconden wachten. Kans per staaf ✅: obsidiaan 8,5%, brandwerend drankje 3,4%, parels 2,1% (2 tot 4 stuks).

### Een fort vinden
- Forten en bastions liggen in een raster van 27 chunks (432 blokken) ✅. Per vak is het in 2 van de 5 gevallen een fort en in 3 van de 5 een bastion ✅.
- Loop dus in één rechte lijn, **liefst langs de x- of z-as**, tot er iets donkers van nether bricks opduikt. Na ±450 blokken zonder succes: 430 blokken opzij en terug.
- Zoek op `nether_bricks` in geladen chunks. Een bastion bestaat uit blackstone: dan omdraaien.

### Blaze rods
- Blazes spawnen in het hele fort ✅ en vooral bij de spawner op een open platform.
- **20 hp, slaan voor 6, zien je van 48 blokken** ✅. Ze schieten drie vuurballen en rusten dan even.
- Rod valt met 50% kans, en **alleen als een speler hem doodt** ✅.
- Voor 7 rods: gemiddeld 14 blazes, reken op 19 om het bijna zeker te halen.

**Aanpak voor een bot**
1. Bouw bij de spawner een hokje van cobblestone met een opening van 1 breed en 2 hoog.
2. Schild omhoog; na het derde schot naar voren en slaan.
3. Terug bij 10 hp of minder, dichtmaken, eten.
4. Sneeuwballen doen blazes 3 schade.
5. Met een brandwerend drankje doen de vuurballen niets meer; dan alleen op slagen letten.

**Wither skeletons** in dezelfde gangen zijn gevaarlijker dan blazes: hun klap geeft wither (doorlopende schade). Ze zijn hoger dan 2 blokken: een doorgang van 2 hoog houdt ze tegen.

Neem ook **netherwrat** mee (bij trappen in het fort), voor drankjes.

### Ghasts
10 hp ✅, zien je van 100 blokken ✅. Schuilen, of met de boog schieten. De vuurbal terugslaan werkt ook maar vraagt timing. Een ghast kan je portaal uitblazen.

### Terug
Hou altijd 30% van je eten en blokken over voor de terugweg. Portaal weg of uit? Aansteken; kapot? Herbouwen met je eigen obsidiaan.

**Klaar als:** 7+ blaze rods en levend terug.

---

## 10. Fase 7: enderparels en ogen

### Hoeveel
Elk vak van het eindportaal heeft 10% kans om al gevuld te zijn. Kans dat je genoeg hebt aan 11 ogen: 72%; aan 10: 34%. Reken dus op **12 voor het portaal plus 2 tot 4 om te zoeken** (elk gegooid oog breekt met 20% kans). Doel: **16 parels en 8 rods**.

### Waar

| Bron | Opbrengst | Voor bots |
|---|---|---|
| **Endermen in een warped forest** | 50% kans op 1 parel ✅ | **Beste keuze**: bijna geen andere mobs |
| Endermen 's nachts in de Overworld | 50% ✅ | zeldzaam; vlaktes en woestijn |
| Ruilen met piglins | 0,064 parel per goudstaaf ✅ | 250 goud voor 16 parels: te duur zonder goudfarm |
| Geestelijke in een dorp | 5 smaragd per parel | veilig, maar veel levelen nodig |
| Kist in stronghold | 23% ✅ | alleen meevaller |

16 parels = gemiddeld 32 endermen, 39 om er bijna zeker van te zijn. Met Looting III veel minder.

### Endermen bevechten
- 40 hp, slaan voor 7 ✅, sneller dan jij.
- Worden boos als je **naar hun hoofd kijkt**. Een bot moet zijn blik dus naar beneden houden, behalve als hij wil vechten. Een uitgeholde pompoen op je hoofd voorkomt het ✅.
- **Sta onder een plafond van 2 hoog** en sla op de benen: ze kunnen je dan niet raken.
- Pijlen werken niet: ze teleporteren weg. Water ook: ze vluchten ervoor.

### Ogen maken
1 rod → 2 blaze powder; 1 powder + 1 parel → 1 oog ✅.

---

## 11. Fase 8: het stronghold

### Waar
Er zijn er 128 in ringen ✅. De eerste 3 liggen tussen ongeveer **1.280 en 2.816 blokken** van 0,0.

### Zoeken
1. Gooi een oog **in de Overworld** en noteer positie en richting. Het vliegt omhoog en richting het stronghold (gemeten: een bot kan die richting uit de beweging aflezen ✅).
2. Loop 200+ blokken **dwars** op die richting en gooi nog een keer.
3. Snijpunt van de twee lijnen = ongeveer de plek. Scheelt veel ogen.
   Met punten (x₁,z₁) en (x₂,z₂) en richtingen (a₁,b₁) en (a₂,b₂):
   `t = ((x₂−x₁)·b₂ − (z₂−z₁)·a₂) / (a₁·b₂ − b₁·a₂)`, plek = (x₁+t·a₁, z₁+t·b₁).
4. Loop erheen. Gaat een oog naar beneden in plaats van vooruit, dan sta je erboven.
5. Graaf met een **trap** naar beneden tot je op stone bricks stuit.
6. Raap ogen die niet breken weer op.

Handig: via de Nether reizen is 8 keer zo kort.

### Binnen
- Doolhof van gangen, deuren, trappen, soms een bibliotheek (boeken, papier). Muren markeren of de bezochte kamers onthouden.
- Zoek het blok `end_portal_frame`, of volg een oog op korte afstand.
- **Zilvervissen** zitten in besmette stenen en bij een spawner in de portaalkamer. Hak zo min mogelijk stone bricks en breek die spawner eerst.
- Onder het portaal ligt lava: niet in vallen vóór het open is.

### Portaal openen
12 frames, elk leeg frame een oog erin. Bij het laatste oog gaat het portaal open. Dit werkt met een bot ✅.

### Laatste voorbereiding
1. **Bed in de portaalkamer, slapen.** Als je doodgaat in de End, sta je dan naast het portaal.
2. Kist met reserve: eten, pijlen, blokken, tweede zwaard.
3. Alles vol, dan pas springen. **Terug kan niet** tot de draak dood is of jij.

---

## 12. Fase 9: de Ender Dragon

### Paklijst

| Wat | Hoeveel |
|---|---|
| Beste armor (Feather Falling als het kan) | set |
| Zwaard + boog | 1 + 1 |
| Pijlen | 64 tot 128 |
| Blokken (cobblestone) | 128 |
| Goed eten | 24+ |
| Gouden appels | 2+ |
| Emmer water | 1 (werkt in de End) |
| Ladder of extra blokken | voor torens met kooi |
| Enderparels | 2+ (noodsprong) |
| Slow falling | als het kan |

### Aankomst
Je komt op een platform van obsidiaan rond **x=100, y=49, z=0** ✅, soms los van het eiland of in de steen. **Bouw een brug** richting 0,0 (sluipend) of graaf je uit. De testbot zag hier meteen 53 endermen ✅: **blik naar beneden**.

### Verloop
1. **Kristallen eerst.** Op 10 torens van obsidiaan staat een kristal dat de draak geneest (±2 hp per seconde). Zolang die er zijn, win je niet.
2. **Laagste torens met de boog**, van een afstand. Een kristal ontploft zwaar: **nooit van dichtbij slaan** zonder dekking.
3. **Twee torens hebben ijzeren tralies** om het kristal. Klim ernaast omhoog met blokken, hak een tralie weg, schiet en ga achter de rand staan.
4. **Daarna de draak.** 200 hp ✅. Vliegend: boog. Pijlen op de kop doen het meeste.
5. **Landt ze op de fontein bij 0,0**: naast haar staan en op de kop slaan. Zittend zijn pijlen nutteloos, dus zwaard.
6. Herhalen tot ze dood is.

### Gevaren

| Gevaar | Tegen |
|---|---|
| **Weggeslagen worden de leegte in** | blijf op het midden van het eiland, minstens 20 blokken van de rand |
| Omhoog gegooid (valschade) | emmer water, slow falling, Feather Falling |
| **Drakenadem** (paarse wolk) | eruit lopen; blijft liggen; armor helpt niet |
| Endermen boos | niet omhoog kijken als er één voor staat; water om je heen |
| Kristal ontploft op de toren | afstand of dekking |

### Afbreken
Bij 8 hp of minder: 2 hoog hokje van obsidiaan, end stone of cobblestone. Let op: de draak breekt cobblestone, maar **geen obsidiaan, end stone, ijzeren tralies of bedrock** ✅. Eten tot je vol bent, dan verder.

### Bedden
Een bed ontploft in de End ✅ en doet veel schade aan de draak op de fontein. Speedrunners doen dit, maar één verkeerde plaatsing is je eigen dood. Voor bots: niet doen.

### Overwinning
- 12.000 XP bij de eerste keer, drakenei op de fontein.
- **Uitgangsportaal** in het midden: erin stappen = aftiteling = uitgespeeld. Je komt terug bij je spawnpunt.

---

## 13. Na de draak

| Doel | Wat | Moeite |
|---|---|---|
| **Elytra** | gateway (enderparel erdoor) → end city → schip. Shulkers (30 hp ✅) laten je zweven | hoog |
| Shulker boxes | 2 schelpen + kist: mobiele opslag | middel |
| Netherite | ancient debris op **y=16** ✅ (piek), diamanten houweel; 4 schroot + 4 goud = 1 staaf ✅; upgrade-sjabloon ligt altijd in een bastion-schatkamer ✅ | hoog |
| Wither | 3 wither-schedels + 4 soul sand; 300 hp ✅ | zeer hoog |
| Beacon | Nether star uit de Wither | zeer hoog |
| Draak opnieuw | 4 end crystals (elk: 7 glas, 1 oog, 1 ghast tear ✅) op het uitgangsportaal | middel |

---

## 14. Naslag: mobs

Hp, basisschade en zicht komen uit onze serverversie ✅. Basisschade is zonder wapen op normal. Skelet, piglin, wither skeleton en dergelijke doen met hun wapen meer.

| Mob | Hp | Schade | Ziet je op | Aanpak voor een bot |
|---|---|---|---|---|
| Zombie, husk, drowned | 20 | 3 | 35 | zwaard; husk maakt hongerig, drowned kan een drietand gooien |
| Skelet, stray | 20 | pijl | 16 | schild omhoog en ernaartoe, of om een hoek wachten |
| Bogged, parched | 16 | pijl | 16 | als skelet; bogged-pijlen zijn giftig |
| Spin | 16 | 2 | 16 | overdag vredig; klimt over muren |
| Grotspin | 12 | 2 + gif | 16 | mijden (mijnschachten) |
| **Creeper** | 20 | explosie | 16 | **niet slaan zonder afstand**: raken, 3 stappen terug, herhalen; of schild |
| Enderman | 40 | 7 | 64 | niet aankijken, 2-hoog plafond |
| Heks | 26 | gif | 16 | boog, of mijden |
| Phantom | 20 | 2 | 16 | slapen voorkomt ze |
| Zilvervis | 8 | 1 | 16 | ruimte, niet in een smalle gang |
| Blaze | 20 | 6 + vuur | 48 | hokje, schild |
| Ghast | 10 | explosie | 100 | boog of dekking |
| Piglin | 16 | 5 | 16 | goud dragen |
| Piglin brute | 50 | 7 | 12 | mijden |
| Zombified piglin | 20 | 5 | 35 | **nooit slaan**: de hele groep wordt boos |
| Hoglin | 40 | 6 | 16 | mijden; bang voor warped fungus ✅ |
| Magma cube | 1 tot 16 | varieert | 16 | zwaard, splitst |
| Wither skeleton | 20 | 2 + wapen | 16 | 2-hoog doorgang |
| Shulker | 30 | zweven | 16 | dichtbij slaan als hij open is |
| Pillager / vindicator | 24 | 5 | 32 / 12 | mijden vóór volledig ijzer |
| Ravager | 100 | 12 | 32 | mijden |
| Guardian / elder | 30 / 80 | 6 / 8 | 16 | oceaanmonument mijden |
| Breeze | 30 | 3 | 24 | trial chamber: later |
| **Warden** | 500 | 30 | 24 | **altijd weg** |
| IJzergolem | 100 | 15 | 16 | nooit slaan |
| Ender Dragon | 200 | | | zie fase 9 |
| Wither | 300 | | 40 | na de draak |

---

## 15. Naslag: grondstoffen en recepten

### Ertsen ✅

| Erts | Beste hoogte | Bereik | Minimaal houweel |
|---|---|---|---|
| Steenkool | 96, of boven 136 | 0 tot 320 | hout |
| Koper | 48 | -16 tot 112 | steen |
| IJzer | 16 (grot), 232 (berg) | -64 tot 320 | steen |
| Goud | -16 (badlands: 32 tot 256) | -64 tot 32 | ijzer |
| Lapis | 0 | -64 tot 64 | steen |
| Redstone | zo diep mogelijk | -64 tot 15 | ijzer |
| Diamant | zo diep mogelijk (-59) | -64 tot 16 | ijzer |
| Smaragd | hoog in bergen | -16 tot 320 | ijzer |
| Kwarts, nethergoud | overal in de Nether | 10 tot 117 | hout |
| Ancient debris | 16 | 8 tot 119 | **diamant** |

### Gereedschap ✅

| Materiaal | Houweel gaat mee | Steen hakken | Bijzonderheid |
|---|---|---|---|
| Hout | 59 | 1,15 s | geen ijzer |
| Goud | 32 | 0,2 s | geen ijzer |
| Steen | 131 | 0,6 s | tot en met ijzer |
| Koper | 190 | 0,45 s | als steen |
| IJzer | 250 | 0,4 s | diamant, goud, redstone |
| Diamant | 1561 | 0,3 s | obsidiaan |
| Netherite | 2031 | 0,25 s | brandt niet in lava |

### Belangrijke recepten ✅

| Wat | Ingrediënten |
|---|---|
| Werkbank | 4 planken |
| Oven | 8 cobblestone |
| Schild | 6 planken, 1 ijzer |
| Emmer | 3 ijzer |
| Boog | 3 stokken, 3 draad |
| 4 pijlen | 1 flint, 1 stok, 1 veer |
| Vuursteen-en-staal | 1 ijzer, 1 flint |
| Bed | 3 wol, 3 planken |
| Boek | 3 papier, 1 leer |
| Boekenplank | 6 planken, 3 boeken |
| Enchanttafel | 1 boek, 2 diamant, 4 obsidiaan |
| Aambeeld | 3 ijzerblokken, 4 ijzer (31 samen) |
| Brouwstandaard | 1 blaze rod, 3 steen |
| Gouden appel | 8 goud, 1 appel |
| Gouden wortel | 8 goudklompjes, 1 wortel |
| Magma cream | 1 blaze powder, 1 slijmbal |
| Enderkist | 8 obsidiaan, 1 oog |
| Smederijtafel | 2 ijzer, 4 planken |

Voor de boog zijn 3 draad nodig (spinnen: 0 tot 2 per stuk ✅) en voor 64 pijlen 16 flint, 16 veren en 16 stokken.

---

## 16. Naslag: structuren en buit

Kans dat een kist minstens één van het voorwerp bevat ✅, berekend uit de loot tables. "Raster" is de gemiddelde afstand waarop de structuur kan voorkomen; het juiste biome blijft nodig.

| Structuur | Raster (blokken) | Interessant |
|---|---|---|
| Dorp | 544 | wapensmid: ijzer 41%, elk stuk ijzeren armor 23%, diamant 14%; gereedschapssmid: ijzeren houweel 41% |
| Scheepswrak | 384 | ijzer 97%, smaragd 74%, lapis 62%, diamant 14% |
| Begraven schat | | ijzer 100%, goud 88%, diamant 53% |
| Mijnschacht | | gouden appel 28%, ijzer 27%, diamant 9%; grotspinnen |
| Kerker (spawner) | | gouden appel 19%, brood 34% |
| Woestijntempel | 512 | gouden appel 22%, ijzer 17%, diamant 6% per kist |
| Jungletempel | 512 | goud 51%, ijzer 37%, diamant 13% |
| Iglo (kelder) | 512 | gouden appel 100% |
| Geruïneerd portaal | 640 | obsidiaan 46%, vuursteen-en-staal 46%, gouden armor 20% per stuk |
| Pillagertoren | 512 | kruisboog, ijzer 30%; gevaarlijk |
| Bos-landhuis | 1280 | zeer gevaarlijk |
| Ancient city | 384 | Warden: niet doen |
| Netherfort | 432 (gedeeld met bastion) | goud 47%, diamant 18%, ijzer 18%, netherwrat 18% |
| Bastion | 432 (gedeeld met fort) | schatkamer: upgrade-sjabloon 100%, netherite 35%; zeer gevaarlijk |
| Stronghold | 128 stuks in ringen | gang: parel 23%, ijzer 23%; bibliotheek: boeken 97% |
| End city | 320 | goud 51%, diamant 20%, diamanten armor 13% per stuk |

---

## 17. Zijpaden

Niet nodig om uit te spelen, wel goed voor variatie in gedrag en dus in onze data.

| Zijpad | Levert op | Risico |
|---|---|---|
| Akker en veeteelt | onbeperkt eten, leer | laag |
| Handelen met dorpelingen | smaragd, enchants, diamanten uitrusting, parels | laag |
| Vissen | eten, soms enchanted boeken | laag |
| Huis en opslag | reserve na een dood | laag |
| Verkennen, kaarten, biomes | advancements | middel |
| Dieren temmen (wolf, kat, paard) | hulp; katten jagen creepers en phantoms weg | laag |
| Trial chambers | wind charges, mace | hoog |
| Oceaanmonument | sponzen, prismarine | hoog |
| Raid | Totem of Undying | hoog |

De advancements vormen een kant-en-klare mijlpalenlijst. In volgorde langs de hoofdroute ✅: `story/mine_stone`, `upgrade_tools`, `smelt_iron`, `obtain_armor`, `lava_bucket`, `iron_tools`, `deflect_arrow`, `form_obsidian`, `mine_diamond`, `enter_the_nether`, `shiny_gear`, `enchant_item`, `nether/find_fortress`, `nether/obtain_blaze_rod`, `story/follow_ender_eye`, `story/enter_the_end`, `end/kill_dragon`.

---

## 18. Met meer bots op één server

Een gewone gids gaat uit van één speler. Bij ons niet, en dat verandert een paar dingen:

- **Er is maar één draak.** Is ze dood, dan kan de volgende bot alleen nog door het uitgangsportaal. Voor "elke bot verslaat de draak" moet ze steeds opnieuw opgeroepen worden met 4 end crystals.
- **Het eindportaal blijft open.** De eerste bot betaalt 12 ogen, de rest kan er zo in. Hetzelfde geldt voor Netherportalen.
- **De nacht overslaan** lukt standaard pas als iedereen in de Overworld slaapt. Eén bot in een mijn houdt dus alles op, tenzij we de gamerule voor het slaappercentage aanpassen.
- **Grondstoffen raken op** rond spawn: bomen, dieren, ijzer aan de oppervlakte. Bots moeten zich verspreiden.
- **Taken verdelen** ligt voor de hand: één haalt rods, één parels, één bouwt voorraad. Samen de End in is veel veiliger.
- **Elkaar raken**: pijlen en kristalexplosies treffen ook andere bots.
- **Geladen chunks kosten serverkracht.** De Nether en de End zijn extra werelden; op de kleine VPS (4 GB) eerst met één of twee bots proberen.
