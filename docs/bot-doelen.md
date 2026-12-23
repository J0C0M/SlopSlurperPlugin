# Doelen voor de bots: van spawn tot Ender Dragon

Dit is de vertaling van [minecraft-uitspelen.md](minecraft-uitspelen.md) naar doelen die je in `bots/progress.js` kunt bouwen. De gids legt uit *waarom*; hier staat *wat en wanneer klaar*.

**Status:** ✅ werkt nu · 🟡 deels · ❌ nog niet · 🔬 eerst een proef nodig

## Waar de bots nu staan

Het pad stopt bij volledig ijzer, bed, hengel en schoffel (`GOALS` in `progress.js`). Alles vanaf diamant is nieuw.

Gemeten op een testserver (1.21.11, normal, zonder mobs), één keer per onderdeel:

| Proef | Uitkomst |
|---|---|
| Door een Netherportaal lopen | ✅ 5,7 s, bot staat in `the_nether` |
| Lopen in de Nether met de pathfinder | 🔬 bleef in het portaal hangen: 1,2 blok verplaatst in 20 s |
| Oog van Ender gooien en de richting aflezen | ✅ |
| Laatste oog in een frame zetten | ✅ portaal ging open |
| De End in | ✅ bot ziet draak, kristal en 53 endermen |
| Naar het hoofdeiland lopen met de pathfinder | 🔬 na 22 s 10,6 blok verplaatst, doel niet gehaald |

Er is dus geen technische muur; navigatie in de Nether en de End is het grootste werk.

## Opgelost: fouten die tijd of levens kostten

Opgelost op `fix/bots-survival`. De tabel beschrijft de situatie ervoor; de laatste kolom wat er nu gebeurt.

| # | Wat | Bewijs | Gevolg | Nu |
|---|---|---|---|---|
| B1 | **Bots hakken ertsen veel te langzaam.** Mineflayer rekent voor ijzer, koper, goud, lapis, redstone, diamant en obsidiaan zonder de snelheid van het houweel (`material` staat verkeerd in `minecraft-data`) | IJzererts met stenen houweel: 4,55 s nu, 1,2 s met de juiste formule, server accepteert het. Obsidiaan: 75 s verwacht, 9,5 s gemeten | IJzer hakken kost 4 keer zoveel tijd; obsidiaan is bijna onhaalbaar | 1,3 tot 1,4 s per ijzererts in het echte botprogramma, was 4,7 tot 4,9 s |
| B2 | Het **schild wordt aangetrokken maar nooit omhoog gehouden** | Geen `activateItem(true)` in de code | Skeletten waren in de laatste test van een uur de grootste doodsoorzaak (4 van 9) | Per gevecht met een skelet gemiddeld 2 treffers, was 6,5 |
| B3 | Bots reageren op een creeper pas **nadat ze geraakt zijn** (`onHurt`) | code | Te laat bij een explosie | Met schild 0 schade, zonder schild 3 tot 5 hp; was 17 hp |
| B4 | `wearBest` ruilt goud altijd in voor iets beters | `TIERS`-volgorde | Trekt in de Nether de gouden laarzen uit: piglins vallen aan | Eén gouden stuk blijft aan in de Nether |
| B5 | `armorPieces` telt alleen ijzer | code | Met diamanten armor denkt de bot dat hij onbeschermd is | IJzer, diamant en netherite tellen |
| B6 | `JUNK` gooit draad en veren weg | code | Geen boog en pijlen mogelijk | Bewaart van allebei één stapel |
| B7 | `eatIfHungry` eet een gouden appel als gewoon eten | code | Dure noodvoorraad weg | Alleen bij 6 hp of minder. Eet nu ook tijdens stilstaan en na een gevecht |

Let op: snellere bots veranderen de meetwaarden, dus vergelijk nieuwe runs niet met oude. De gevechten zijn één tegen één gemeten, 4 per versie.

## Hoe een doel eruitziet

Nu is een doel een naam in een lijst met een `goalDone`. Voor het lange pad is iets meer nodig:

```js
{
  id: 'blaze_rods',
  dimension: 'the_nether',
  needs: ['nether_kit', 'fortress_found'],   // eerst deze doelen
  done: (bot) => bot.countItems(/^blaze_rod$/) >= 8,
  abort: (bot) => bot.health <= 10 || bot.foodCount() < 4,  // terug naar veilige plek
  onAbort: 'retreat_to_portal',
  timeoutMs: 20 * 60_000,
  run: async (bot) => { /* ... */ }
}
```

Drie keuzes die hierbij horen:

1. **Afleiden uit de inventaris blijft de basis** (na een dood begint hij vanzelf eerder), maar **plekken moeten bewaard worden** in `bots/state/`: basis, portalen, fort, stronghold, sterfplek.
2. **Een doel dat drie keer mislukt, wordt even overgeslagen** (`pauseGoal` bestaat al).
3. **Poorten zijn doelen**: `nether_kit` is pas klaar als alles op de paklijst er is, en wordt opnieuw gecontroleerd vóór elk vertrek.

---

## A. Overlevingsregels

Deze lopen altijd mee en onderbreken elk doel. Volgorde = voorrang.

| ID | Wanneer | Wat doet de bot | Status |
|---|---|---|---|
| `escape_lava` | in lava, of lava binnen 1 blok op zijn pad | omhoog en eruit; in de Overworld water plaatsen | ❌ |
| `free_head` | hoofd in een blok | vrijhakken | ✅ |
| `get_air` | lucht ≤ 10 (≤ 14 onder een plafond) | naar lucht zwemmen, dan pas hakken | ✅ op `fix/bots-survival`, nog niet gemerged |
| `extinguish` | in brand | water plaatsen of opzoeken | ❌ |
| `avoid_creeper` | creeper ≤ 5 blokken | achteruit; anders schild | ✅ op `fix/bots-survival` |
| `shield_up` | projectiel of skelet/blaze in zicht | schild omhoog en naderen of dekking | 🟡 tijdens gevechten en na een treffer, nog niet vooraf; blaze nog niet |
| `retreat` | hp ≤ 8 (≤ 12 bij meer vijanden) | vluchten | 🟡 |
| `panic_room` | hp ≤ 8 en vluchten lukt niet | inbouwen, eten tot hp ≥ 16 | 🟡 `shelter` bestaat, alleen voor de nacht |
| `eat` | honger < 15, of < 20 bij schade | beste eten; gouden appel alleen bij hp ≤ 6 | ✅ op `fix/bots-survival` |
| `edge_guard` | rand met val > 3, of leegte | sluipen | ❌ |
| `no_eye_contact` | enderman in zicht | blik omlaag | ❌ |
| `replace_worn` | houweel ≤ 25 keer | nieuwe maken | ✅ |
| `skip_dangerous_loot` | tweede dood bij dezelfde plek | spullen laten liggen | ✅ op `fix/bots-survival` |
| `sleep` | nacht | bed neerzetten en slapen, spawnpunt zetten | ✅ |
| `clear_inventory` | ≤ 6 vakken vrij | rommel weg, later: naar de kist | 🟡 kist ontbreekt |
| `never_dig_down` | altijd | trap in plaats van schacht | ✅ `descend` |
| `forbidden_zone` | sculk, bastion, oceaanmonument | omkeren | ❌ |

---

## B. Hoofdpad

### Fase 0-2: spawn tot ijzer

| ID | Klaar als | Afbreken bij | Status |
|---|---|---|---|
| `wooden_pickaxe` | houweel | nacht zonder armor | ✅ |
| `stone_tools` | houweel, zwaard, bijl, schep van steen | | ✅ |
| `furnace` | oven | | ✅ |
| `food` | 4+ gekookt (later 8+, 16+) | | ✅ |
| `coal`, `torch` | 8+ fakkels | | ✅ |
| `bed` | bed | | ✅, staat nu na ijzer; beter **vóór** ijzer |
| `base` | kist + bed + oven, plek bewaard | | 🟡 `-Homes`, experimenteel |
| `shield` | schild aan | | 🟡 zit laat in het pad; beter **eerste** ijzer |
| `bucket` | 2 emmers, waarvan 1 met water | | ❌ |
| `iron_pickaxe`, `iron_sword`, `iron_armor` | set | hp ≤ 8, eten ≤ 2, fakkels ≤ 5 | ✅ |
| `spare_kit` | in de kist: houweel, zwaard, 8 eten, 1+ armor | | ❌ |

### Fase 3-4: diamant en sterker worden

| ID | Klaar als | Vereist | Afbreken bij | Status |
|---|---|---|---|---|
| `bow_arrows` | boog + 32 pijlen | draad, flint, veren | | ❌ |
| `safe_deep_mine` | gang op y=-59 met controle op lava | ijzeren houweel, water, 64 blokken | lava in de gang, hp ≤ 10 | 🟡 `tunnel` bestaat |
| `diamond_pickaxe` | houweel (3 diamant) | `safe_deep_mine` | | ❌ |
| `gold_boots` | gouden laarzen (4 goud), bewaard | ijzeren houweel | | ❌ |
| `diamond_sword`, `diamond_armor` | 26 diamant extra | | | ❌ |
| `lapis` | 16+ | | | ❌ |
| `enchant_table` | tafel (2 diamant, 4 obsidiaan, boek) | | | ❌ |
| `enchant_gear` | Protection op armor, Sharpness, Power | levels, lapis | | ❌ optioneel |

### Fase 5-6: de Nether

| ID | Klaar als | Vereist | Afbreken bij | Status |
|---|---|---|---|---|
| `obsidian` | 14+ (10 portaal, 4 reserve) | diamanten houweel, water | lava onder je voeten | ❌ |
| `flint_and_steel` | 1 | 1 ijzer, 1 flint | | ❌ |
| `portal_built` | brandend portaal, plek bewaard | | | ❌ |
| `nether_kit` | paklijst uit de gids compleet | | | ❌ |
| `enter_nether` | dimensie = `the_nether`, uit het portaal gestapt | | | 🔬 portaal ja, lopen nee |
| `portal_secured` | muurtje, plek bewaard | 24 cobblestone | ghast in zicht | ❌ |
| `fortress_found` | `nether_bricks` gezien, plek bewaard | | eten < 8, hp ≤ 10, 1000 blokken | ❌ |
| `blaze_rods` | 8 | schild | hp ≤ 10 | ❌ |
| `nether_wart` | 4+ | fort | | ❌ optioneel |
| `fire_resistance` | 2+ drankjes | brouwstandaard, wrat, magma cream | | ❌ optioneel |
| `return_home` | terug in de Overworld | | | ❌ |

### Fase 7-8: ogen en stronghold

| ID | Klaar als | Vereist | Afbreken bij | Status |
|---|---|---|---|---|
| `warped_forest` | biome gevonden, plek bewaard | | | ❌ |
| `enderman_trap` | plafond van 2 hoog, 3 bij 3 | 20 blokken | | ❌ |
| `ender_pearls` | 16 | zwaard | hp ≤ 12 | ❌ |
| `eyes_of_ender` | 14 of meer | 7 rods, 14 parels | | ❌ eenvoudig recept |
| `triangulate` | geschatte plek bewaard | 2 worpen, 200+ blokken uit elkaar | | 🟡 worp en richting werken |
| `stronghold_found` | `end_portal_frame` gezien | trap naar beneden | hp ≤ 8 | ❌ |
| `end_portal_open` | blok `end_portal` | genoeg ogen | | 🟡 oog plaatsen werkt |
| `end_spawnpoint` | geslapen in de portaalkamer | bed | | 🟡 `sleepNight` bestaat |

### Fase 9: de End

| ID | Klaar als | Vereist | Afbreken bij | Status |
|---|---|---|---|---|
| `end_kit` | paklijst compleet | | | ❌ |
| `enter_end` | dimensie = `the_end` | `end_spawnpoint` | | ✅ |
| `reach_main_island` | binnen 60 blokken van 0,0 | 64+ blokken | rand of leegte | 🔬 |
| `crystals` | geen `end_crystal` meer | boog, 40+ pijlen | hp ≤ 10 | ❌ |
| `caged_crystals` | de twee met tralies weg | blokken, houweel | | ❌ moeilijkste stuk |
| `kill_dragon` | advancement `end/kill_dragon` | geen kristallen | hp ≤ 10 | ❌ |
| `exit_portal` | terug in de Overworld | | | ❌ **uitgespeeld** |

---

## C. Zijdoelen

Voor variatie tussen de speelstijlen. Niet nodig om uit te spelen.

| ID | Past bij | Status |
|---|---|---|
| `farm`, `breed`, `fish`, `shear` | builder, lazy | ✅ |
| `villager_trading` | builder, lazy | ❌ |
| `loot_structure` (dorp, wrak, geruïneerd portaal) | explorer | ❌ |
| `visit_biomes` | explorer | ❌ |
| `trial_chamber` | fighter | ❌ |
| `netherite` | miner | ❌ |
| `elytra` | explorer | ❌ |
| `wither` | fighter | ❌ |
| `tame_animal` | lazy, builder | ❌ |

Einddoel per stijl, zodat niet iedereen hetzelfde doet: `fighter` en `miner` gaan voor de draak, `explorer` voor stronghold en biomes, `builder` voor basis, akker en handel, `lazy` stopt bij ijzer of diamant.

## D. Samen spelen

| ID | Klaar als | Waarom |
|---|---|---|
| `shared_places` | portaal, fort en stronghold gedeeld tussen vrienden | niet elke bot hoeft te zoeken |
| `role_split` | één haalt rods, één parels, één voorraad | sneller |
| `group_end_run` | 3+ bots met `end_kit` bij het portaal | veel grotere kans |
| `respawn_dragon` | draak terug met 4 end crystals | anders kan maar één bot winnen |

---

## Voorstel voor de volgorde

Elke stap is los te testen en levert ook zonder de volgende iets op.

| Stap | Inhoud | Meetbaar succes |
|---|---|---|
| 1 | B1 tot en met B7 (gedaan) | ijzererts in ±1,3 s; minder schade door skeletten en creepers |
| 2 | Lava, vuur, noodhokje, randen (deel A) | doden per uur omlaag ten opzichte van nu |
| 3 | Volgorde: bed en schild eerder, emmer, reservekist | tijd tot volledig ijzer; herstel na een dood |
| 4 | Diep mijnen, diamant, boog | bot haalt diamanten houweel zonder dood |
| 5 | Obsidiaan, portaal | brandend portaal |
| 6 | 🔬 Lopen in de Nether, daarna fort en rods | 8 rods en levend terug |
| 7 | Warped forest, parels, ogen | 14 ogen |
| 8 | Stronghold en portaal | portaal open |
| 9 | 🔬 Kristallen en draak | `end/kill_dragon` |

Begin pas aan stap 6 als stap 2 aantoonbaar werkt. De Nether straft elke zwakte in het overleven af.

## Nog niet zeker

- **Pathfinder in de Nether en de End**: één proef elk, beide haalden hun doel niet. Oorzaak niet uitgezocht.
- **Boogschieten**: Mineflayer richt niet zelf. Er is een eigen berekening of een plugin nodig, en kristallen op hoge torens vragen precisie.
- **De testproeven waren zonder mobs.** Of een bot het fort of de draak overleeft, is niet getest.
- **Serverbelasting** van drie werelden tegelijk met meer bots is niet gemeten.
- In de gids zijn alleen de punten met ✅ nagekeken in de speldata of gemeten; de rest is algemene spelkennis.
