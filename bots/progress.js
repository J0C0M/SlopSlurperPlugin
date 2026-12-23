// Het doelenpad: van lege handen naar ijzeren gereedschap en armor, zoals een echte speler.
// Daarna nog een schaar (wol scheren), een bed (om 's nachts te slapen), een vishengel (om te
// vissen) en een schoffel (voor een eigen akker, zie farm). Met eten op zak fokken ze ook dieren.
//
// Elke keer dat een bot hieraan werkt, pakt hij het eerste doel dat nog niet gehaald is. Dat wordt
// afgeleid uit zijn inventaris. Er hoeft dus niets bewaard te worden: na uitloggen gaat hij verder
// waar hij was, en wie doodgaat en zijn spullen kwijt is, begint vanzelf weer bij een eerdere stap.
//
// Dit bestand voegt methodes toe aan PlayerBot (zie onderaan).

const { goals } = require('mineflayer-pathfinder')
const { Vec3 } = require('vec3')

const LOG = /^(oak|birch|spruce|jungle|acacia|dark_oak|mangrove|cherry|pale_oak)_log$/
const PLANKS = /_planks$/
const COBBLE = /^cobblestone$/
const COAL = /^(coal|charcoal)$/
const RAW_MEAT = /^(beef|porkchop|mutton|chicken|rabbit)$/
const COOKED_MEAT = /^cooked_(beef|porkchop|mutton|chicken|rabbit)$/
const BAD_FOOD = /rotten_flesh|spider_eye|poisonous|pufferfish|suspicious|chorus|^chicken$/
const GOLDEN_APPLE = /^(enchanted_)?golden_apple$/
const ANIMALS = new Set(['cow', 'pig', 'sheep', 'chicken', 'rabbit'])
const JUNK = /^(dirt|grass_block|gravel|sand|granite|diorite|andesite|tuff|cobbled_deepslate|calcite|rotten_flesh|spider_eye|.*_sapling|leaf_litter)$/
// Van deze bewaart hij één stapel: aarde om te bouwen, draad en veren voor een boog en pijlen.
const KEEP_ONE = /^(dirt|string|feather)$/
const ARMOR = { helmet: 'head', chestplate: 'torso', leggings: 'legs', boots: 'feet' }
// Van slecht naar goed. Niet hetzelfde als gereedschap: leer en maliën bestaan alleen als armor.
const ARMOR_TIERS = ['leather', 'copper', 'golden', 'chainmail', 'iron', 'diamond', 'netherite']
const TIERS = ['wooden', 'stone', 'copper', 'golden', 'iron', 'diamond', 'netherite']
// Bij zoveel keer gebruiken over maakt hij een nieuw houweel. Zonder hout op zak eerder: dan moet hij
// nog naar boven, en onderweg hakt hij ook. Ander gereedschap vervangt hij pas als het bijna op is.
const WORN_PICKAXE = 25
const WORN_PICKAXE_NO_WOOD = 50
const WORN_OTHER = 10
const SAFE_DROP = 3 // zoveel blokken vallen doet geen pijn
const SIDES = [new Vec3(1, 0, 0), new Vec3(-1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, 0, -1)]
const AROUND = [...SIDES, new Vec3(0, 1, 0), new Vec3(0, -1, 0)]
// Valt naar beneden als het blok eronder verdwijnt: een bot die eronder staat, stikt.
const FALLING = /^(gravel|suspicious_gravel|sand|red_sand|suspicious_sand|.*_concrete_powder)$/
const STEP_MS = 6 * 60_000 // zo lang werkt een bot achter elkaar aan zijn doelen
const IRON_Y = 16 // hier ligt het meeste ijzer

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

// Wat er nodig is om iets te maken (planken en stokken telt ensure() zelf uit).
const RECIPES = {
  crafting_table: { planks: 4, table: false },
  wooden_pickaxe: { planks: 3, stick: 2 },
  wooden_sword: { planks: 2, stick: 1 },
  stone_pickaxe: { cobblestone: 3, stick: 2 },
  stone_sword: { cobblestone: 2, stick: 1 },
  stone_axe: { cobblestone: 3, stick: 2 },
  furnace: { cobblestone: 8 },
  stone_shovel: { cobblestone: 1, stick: 2 },
  torch: { coal: 1, stick: 1, table: false },
  iron_pickaxe: { iron_ingot: 3, stick: 2 },
  iron_sword: { iron_ingot: 2, stick: 1 },
  iron_helmet: { iron_ingot: 5 },
  iron_chestplate: { iron_ingot: 8 },
  iron_leggings: { iron_ingot: 7 },
  iron_boots: { iron_ingot: 4 },
  shield: { planks: 6, iron_ingot: 1 },
  fishing_rod: { stick: 3 }, // plus 2 string, zie makeRod
  shears: { iron_ingot: 2, table: false },
  stone_hoe: { cobblestone: 2, stick: 2 }
}

// Zelfde begin voor iedereen; daarna verschilt de volgorde per speelstijl.
const START = ['wooden_pickaxe', 'stone_pickaxe', 'stone_sword', 'stone_axe', 'stone_shovel', 'furnace', 'food', 'coal', 'torch']
const ARMOR_GOALS = ['iron_chestplate', 'iron_leggings', 'iron_helmet', 'iron_boots']
// Na ijzer. Een bed (wol van schapen) en een hengel (draad van spinnen of spinnenwebben) geven
// nieuwe soorten data: slapen en vissen.
const AFTER_IRON = ['shears', 'bed', 'fishing_rod', 'stone_hoe']
const GOALS = {
  miner: [...START, 'iron_pickaxe', 'iron_sword', ...ARMOR_GOALS, 'shield', ...AFTER_IRON],
  builder: [...START, 'building_stock', 'iron_pickaxe', 'iron_sword', ...ARMOR_GOALS, ...AFTER_IRON],
  fighter: [...START, 'iron_sword', 'shield', ...ARMOR_GOALS, 'iron_pickaxe', ...AFTER_IRON],
  explorer: [...START, 'iron_pickaxe', 'iron_boots', 'iron_sword', 'shield', 'iron_helmet', 'iron_chestplate', 'iron_leggings', ...AFTER_IRON],
  lazy: [...START, 'iron_pickaxe', 'iron_sword', 'fishing_rod', 'stone_hoe', 'shears', 'bed']
}
const WOOL = /^([a-z_]+)_wool$/
const STRING = /^string$/
const BED = /_bed$/
// Akker: zaad (item) -> gewas (blok) en de leeftijd waarop het rijp is.
const CROPS = {
  wheat_seeds: { block: 'wheat', ripe: 7 },
  carrot: { block: 'carrots', ripe: 7 },
  potato: { block: 'potatoes', ripe: 7 },
  beetroot_seeds: { block: 'beetroots', ripe: 3 }
}
const CROP_BLOCKS = new Set(Object.values(CROPS).map((c) => c.block))
const RIPE = Object.fromEntries(Object.values(CROPS).map((c) => [c.block, c.ripe]))
const FARM_RADIUS = 3 // akker rond een waterblok: tot 4 blokken van water blijft akkerland nat
const FARM_PLOTS = 12
const GRASS = /^(short_grass|tall_grass|fern)$/
// Waarmee je welk dier lokt om te fokken.
const BREED_FOOD = {
  cow: /^wheat$/,
  sheep: /^wheat$/,
  mooshroom: /^wheat$/,
  goat: /^wheat$/,
  pig: /^(carrot|potato|beetroot)$/,
  chicken: /^(wheat_seeds|beetroot_seeds|melon_seeds|pumpkin_seeds)$/,
  rabbit: /^(carrot|dandelion)$/
}
const BREED_COOLDOWN_MS = 5.5 * 60_000 // na fokken wil een dier 5 minuten niet
const SLEEP_MAX_MS = 9 * 60_000 // ligt niet langer dan dit in bed (een nacht is 7 minuten)

module.exports = function install (PlayerBot, { withTimeout, isProtected, debug, Timeout, REPLACEABLE }) {
  // Telt als "verwacht" (net als een timeout): de activiteit stopt gewoon en de bot kiest opnieuw.
  class Interrupted extends Timeout {}

  Object.assign(PlayerBot.prototype, {
    // ---------- sturing ----------

    // Stopt het huidige werk als de bot uitlogt, doodgaat, wordt aangevallen of lang genoeg bezig is.
    guard () {
      if (!this.online) throw new Interrupted('offline')
      if (this.freeing) throw new Interrupted('hoofd in een blok')
      if (this.surfacing) throw new Interrupted('bijna verdronken')
      if (this.dodging) throw new Interrupted('ontwijkt een creeper')
      if (this.defending) throw new Interrupted('wordt aangevallen')
      if (this.deaths !== this.deathsAtStart) throw new Interrupted('doodgegaan')
      if (Date.now() > this.stepDeadline) throw new Interrupted('tijd om')
      // Een vriend vraagt om af te spreken: na een korte tijd het werk onderbreken.
      const inv = this.invite
      if (inv?.meet && inv.until > Date.now() && this.friends.includes(inv.from) &&
        Date.now() - this.workStartedAt > 15_000) throw new Interrupted('vriend roept')
    },

    startWork (ms = STEP_MS) {
      this.deathsAtStart = this.deaths
      this.workStartedAt = Date.now()
      this.stepDeadline = Date.now() + ms
    },

    isNight () {
      const t = this.bot.time.timeOfDay
      return t > 12800 && t < 23200
    },

    // Hoeveel stukken goede armor hij draagt (ijzer of beter).
    armorPieces () {
      const eq = this.bot.entity.equipment || []
      return eq.filter((it) => it && /^(iron|diamond|netherite)_(helmet|chestplate|leggings|boots)$/.test(it.name)).length
    },

    // Alles wat hij bij zich heeft, ook wat hij draagt of in zijn andere hand houdt.
    owned () {
      const bot = this.bot
      return bot.inventory.slots.filter((it, slot) => it && slot >= 5)
    },

    owns (name) {
      return this.owned().some((it) => it.name === name)
    },

    // Heeft hij dit gereedschap, of een betere versie?
    ownsTier (name) {
      const m = name.match(/^([a-z]+)_(pickaxe|axe|shovel|sword|helmet|chestplate|leggings|boots)$/)
      if (!m) return this.owns(name)
      const min = TIERS.indexOf(m[1])
      return this.owned().some((it) => {
        const o = it.name.match(/^([a-z]+)_([a-z]+)$/)
        return o && o[2] === m[2] && TIERS.indexOf(o[1]) >= min && o[1] !== 'golden'
      })
    },

    foodCount () {
      return this.countItems(COOKED_MEAT) + this.countItems(/^(bread|apple|baked_potato|cooked_cod|cooked_salmon)$/)
    },

    goalDone (goal) {
      switch (goal) {
        case 'food': return this.foodCount() >= 4
        case 'coal': return this.countItems(COAL) >= 4 || this.countItems(/^torch$/) >= 4
        case 'torch': return this.countItems(/^torch$/) >= 4
        case 'building_stock': return this.countItems(COBBLE) >= 64
        case 'bed': return this.owned().some((it) => BED.test(it.name))
        default: return this.ownsTier(goal)
      }
    },

    // Een doel dat nu niet kan (draad zoeken overdag) wordt even overgeslagen.
    currentGoal () {
      const paused = this.goalPaused || {}
      const goal = GOALS[this.personality].find((g) => !this.goalDone(g) && !(paused[g] > Date.now())) || null
      // Houweel gebroken, maar wel steen en hout op zak: niet opnieuw bij hout beginnen.
      if (goal === 'wooden_pickaxe' && this.countItems(COBBLE) >= 3 && this.hasWoodFor()) return 'stone_pickaxe'
      return goal
    },

    pauseGoal (goal, ms) {
      this.goalPaused = this.goalPaused || {}
      this.goalPaused[goal] = Date.now() + ms
    },

    // De activiteit zelf.
    async progress () {
      this.startWork()
      await this.wearBest()
      await this.dropJunk()
      let last = null
      for (;;) {
        this.guard()
        await this.replaceWorn()
        let goal = this.currentGoal()
        if (!goal) {
          // Alles gehaald: nog wat voorraad mijnen.
          await this.mineOre(/^(deepslate_)?(iron|coal)_ore$/, /^(raw_iron|coal)$/, this.countItems(/^(raw_iron|coal)$/) + 12)
          return
        }
        // 's Nachts niet onbeschermd over het gras: dan ondergronds werken of schuilen.
        const surfaceWork = ['wooden_pickaxe', 'food'].includes(goal)
        if (surfaceWork && this.isNight() && this.armorPieces() < 2) {
          if (!this.ownsTier('wooden_pickaxe')) {
            await this.shelter()
            continue
          }
          goal = 'coal_night'
        }
        if (goal !== last) {
          this.log(`doel: ${goal}`)
          last = goal
        }
        await this.workOn(goal)
        this.noteMilestones()
      }
    },

    async workOn (goal) {
      switch (goal) {
        case 'food': return this.getFood()
        case 'coal': return this.getCoal(8)
        case 'coal_night': return this.getCoal(this.countItems(COAL) + 8)
        case 'torch': return this.ensure('torch', 8)
        case 'building_stock': return this.ensure('cobblestone', 64)
        case 'bed': return this.makeBed()
        case 'fishing_rod': return this.makeRod()
        default:
          await this.ensure(goal, 1)
          await this.wearBest()
      }
    },

    // Voor de log: wanneer een bot iets voor het eerst haalde (bewaard in state/<naam>.json).
    noteMilestones () {
      this.state.milestones = this.state.milestones || {}
      for (const goal of GOALS[this.personality]) {
        if (this.state.milestones[goal] || !this.goalDone(goal)) continue
        this.state.milestones[goal] = new Date().toISOString()
        this.log(`mijlpaal: ${goal}`)
        this.stats.milestone(goal)
        this.saveState()
      }
    },

    // ---------- spullen regelen ----------

    // Zorgt dat de bot minstens n van iets heeft: verzamelen, smelten of maken, inclusief alles
    // wat daarvoor nodig is.
    async ensure (name, n) {
      const count = () => this.owned().filter((it) => it.name === name).reduce((s, it) => s + it.count, 0)
      for (let tries = 0; count() < n; tries++) {
        this.guard()
        if (tries > 6) throw new Interrupted(`${name} lukt niet`)
        if (name === 'stick') {
          await this.ensurePlanks(2)
          await this.craft('stick', 1, null)
        } else if (name === 'cobblestone') {
          if (!this.ownsTier('wooden_pickaxe')) await this.ensure('wooden_pickaxe', 1)
          await this.getCobble(n)
        } else if (name === 'coal') {
          await this.getCoal(n)
        } else if (name === 'iron_ingot') {
          await this.getIron(n)
        } else {
          await this.make(name)
        }
      }
    },

    async make (name) {
      const recipe = RECIPES[name]
      if (!recipe) throw new Interrupted(`geen recept voor ${name}`)
      for (const part of ['iron_ingot', 'cobblestone']) {
        if (recipe[part]) await this.ensure(part, recipe[part])
      }
      if (recipe.coal && this.countItems(COAL) < recipe.coal) await this.getCoal(recipe.coal)
      if (recipe.stick) await this.ensure('stick', recipe.stick)
      // Planken als laatste (stokken gebruiken er ook), met genoeg over voor een werkbank.
      const needTable = recipe.table !== false
      const tableNear = needTable && (this.owns('crafting_table') || this.nearBlock('crafting_table', 16))
      const planks = (recipe.planks || 0) + (needTable && !tableNear ? 4 : 0)
      if (planks) await this.ensurePlanks(planks)
      if (!needTable) {
        await this.craft(name, 1, null)
        return
      }
      const table = await this.station('crafting_table')
      const ok = await this.craft(name, 1, table)
      if (ok) this.log(`maakt ${name}`)
      await this.takeStation(table)
    },

    // ---------- versleten gereedschap ----------

    // Hoe vaak hij dit soort gereedschap nog kan gebruiken, alles bij elkaar. Hout telt niet mee: daar
    // kan hij geen ijzer mee mijnen. null = hij heeft er geen.
    usesLeft (kind) {
      const tools = this.bot.inventory.items()
        .filter((it) => it.name.endsWith(`_${kind}`) && !it.name.startsWith('wooden_'))
      return tools.length ? tools.reduce((s, it) => s + it.maxDurability - it.durabilityUsed, 0) : null
    },

    // Genoeg hout op zak voor twee stokken, en voor een werkbank als er geen in de buurt is?
    hasWoodFor () {
      const table = this.owns('crafting_table') || this.nearBlock('crafting_table', 16)
      const need = (this.countItems(/^stick$/) >= 2 ? 0 : 2) + (table ? 0 : 4)
      const kinds = {}
      for (const it of this.bot.inventory.items()) {
        const planks = LOG.test(it.name) ? it.count * 4 : PLANKS.test(it.name) ? it.count : 0
        const kind = it.name.replace(/_(log|planks)$/, '')
        kinds[kind] = (kinds[kind] || 0) + planks
      }
      return Math.max(0, ...Object.values(kinds)) >= need
    },

    // Het soort gereedschap dat nu vervangen moet worden, of null.
    wornTool () {
      if (this.replacing || this.replacePausedUntil > Date.now()) return null
      const pickaxe = this.usesLeft('pickaxe')
      if (pickaxe !== null && pickaxe <= WORN_PICKAXE_NO_WOOD) {
        // Zonder hout moet hij naar boven: niet onbeschermd in het donker.
        if (this.hasWoodFor() ? pickaxe <= WORN_PICKAXE : !(this.isNight() && this.armorPieces() < 2)) return 'pickaxe'
      }
      // De rest is niet nodig om verder te kunnen: alleen als hij het materiaal al bij zich heeft.
      return ['sword', 'axe', 'shovel'].find((kind) => {
        const left = this.usesLeft(kind)
        return left !== null && left <= WORN_OTHER && this.countItems(COBBLE) >= 3 && this.hasWoodFor()
      }) || null
    },

    // Niet verder graven: het houweel is gebroken of moet nu vervangen worden. Met de hand door steen
    // hakken duurt eindeloos en levert niets op.
    mustStopDigging () {
      return !this.hasItem(/_pickaxe$/) || this.wornTool() !== null
    },

    // Maakt nieuw gereedschap voordat het oude breekt. Het oude maakt hij daarna gewoon op. Van ijzer
    // als hij dat had en genoeg ijzer heeft, anders van steen.
    async replaceWorn () {
      const kind = this.wornTool()
      if (!kind) return
      const left = this.usesLeft(kind)
      const iron = RECIPES[`iron_${kind}`]?.iron_ingot
      const name = iron && this.ownsTier(`iron_${kind}`) && this.countItems(/^iron_ingot$/) >= iron ? `iron_${kind}` : `stone_${kind}`
      this.log(`${kind} is bijna op (nog ${left} keer), maakt een nieuwe`)
      this.replacing = true // tijdens het maken hakt hij ook: niet nog een keer beginnen
      try {
        await this.make(name)
      } catch (err) {
        this.guard()
        debug(this.name, `${name} vervangen lukt niet:`, err.message)
      } finally {
        this.replacing = false
      }
      // Niet gelukt: eerst verder met het oude, straks nog een keer.
      if (this.usesLeft(kind) <= left) this.replacePausedUntil = Date.now() + 3 * 60_000
    },

    // Genoeg planken van één houtsoort (een recept mag bij Mineflayer niet mengen).
    async ensurePlanks (n) {
      for (let tries = 0; tries < 8; tries++) {
        this.guard()
        const kinds = {}
        for (const it of this.bot.inventory.items()) {
          if (LOG.test(it.name)) {
            const k = it.name.replace('_log', '')
            kinds[k] = (kinds[k] || 0) + it.count * 4
          } else if (PLANKS.test(it.name)) {
            const k = it.name.replace('_planks', '')
            kinds[k] = (kinds[k] || 0) + it.count
          }
        }
        const best = Object.entries(kinds).sort((a, b) => b[1] - a[1])[0]
        if (best && best[1] >= n) {
          const planks = new RegExp(`^${best[0]}_planks$`)
          for (let i = 0; i < 12 && this.countItems(planks) < n; i++) await this.craft(`${best[0]}_planks`, 1, null)
          if (this.countItems(planks) >= n) return
        }
        await this.surface()
        if (!await this.gather(LOG, LOG, this.countItems(LOG) + 4, { maxDistance: 64 })) await this.explore(70)
      }
      throw new Interrupted('geen hout gevonden')
    },

    async getCobble (n) {
      if (await this.gather(/^(stone|cobblestone)$/, COBBLE, n, { maxDistance: 24, exposed: true })) return
      if (!this.hasItem(/_pickaxe$/)) return // gebroken: ensure() maakt eerst een nieuwe
      // Geen steen aan de oppervlakte: naar beneden graven tot hij erbij kan.
      await this.descend(this.bot.entity.position.y - 8, () => this.exposedNear(/^stone$/, 5))
      await this.gather(/^(stone|cobblestone)$/, COBBLE, n, { maxDistance: 8, exposed: true })
    },

    async getCoal (n) {
      if (this.countItems(COAL) >= n) return
      if (!this.ownsTier('wooden_pickaxe')) await this.ensure('wooden_pickaxe', 1)
      await this.mineOre(/^(deepslate_)?coal_ore$/, COAL, n, 45)
    },

    async getIron (n) {
      const have = () => this.countItems(/^iron_ingot$/)
      if (have() >= n) return
      const need = n - have()
      if (this.countItems(/^raw_iron$/) < need) {
        if (!this.ownsTier('stone_pickaxe')) await this.ensure('stone_pickaxe', 1)
        if (this.countItems(/^torch$/) < 4 && this.countItems(COAL) > 2) await this.ensure('torch', 4)
        await this.mineOre(/^(deepslate_)?iron_ore$/, /^raw_iron$/, need)
      }
      if (this.countItems(/^raw_iron$/) > 0) await this.smelt('raw_iron', this.countItems(/^raw_iron$/))
    },

    async getFood () {
      const raw = this.countItems(RAW_MEAT)
      if (raw + this.foodCount() < 5) {
        await this.surface()
        const animal = this.bot.nearestEntity((e) => ANIMALS.has(e.name) && !this.skipBlocks.has(`mob${e.id}`) &&
          e.position.distanceTo(this.bot.entity.position) < 64 && Math.abs(e.position.y - this.bot.entity.position.y) < 20)
        if (!animal) {
          await this.explore(80)
          return
        }
        const before = this.countItems(RAW_MEAT)
        await this.fight(animal)
        await this.collectAll(this.bot.entity.position, 8)
        if (this.countItems(RAW_MEAT) === before) this.skipBlocks.set(`mob${animal.id}`, Date.now() + 60_000)
        return
      }
      const meat = this.bot.inventory.items().find((it) => RAW_MEAT.test(it.name))
      if (meat) await this.smelt(meat.name, meat.count)
    },

    // Smelten in een oven. Die zet hij neer en neemt hij daarna weer mee.
    async smelt (input, n) {
      const bot = this.bot
      const id = (name) => bot.registry.itemsByName[name].id
      n = Math.min(n, 8)
      const fuelItem = () => bot.inventory.items().find((it) => COAL.test(it.name)) ||
        bot.inventory.items().find((it) => PLANKS.test(it.name) || LOG.test(it.name))
      if (!fuelItem()) await this.ensurePlanks(8)
      const furnaceBlock = await this.station('furnace')
      const furnace = await withTimeout(bot.openFurnace(furnaceBlock), 8000)
      let done = 0
      try {
        if (furnace.outputItem()) await furnace.takeOutput()
        const fuel = fuelItem()
        if (fuel && !furnace.fuelItem()) {
          const each = COAL.test(fuel.name) ? 8 : 1.5
          await furnace.putFuel(fuel.type, null, Math.min(fuel.count, Math.ceil(n / each)))
        }
        if (!furnace.inputItem()) await furnace.putInput(id(input), null, Math.min(n, this.countItems(new RegExp(`^${input}$`)) || n))
        const end = Date.now() + n * 10_500 + 5000
        while (Date.now() < end && furnace.inputItem()) {
          this.guard()
          await sleep(1000)
        }
        await sleep(500)
        done = furnace.outputItem()?.count || 0
      } finally {
        try {
          if (furnace.outputItem()) await furnace.takeOutput()
          if (furnace.inputItem()) await furnace.takeInput()
          if (furnace.fuelItem()) await furnace.takeFuel()
        } catch {}
        furnace.close()
        await sleep(400)
      }
      if (done) this.log(`smelt ${done}x ${input}`)
      await this.takeStation(furnaceBlock)
    },

    // ---------- na ijzer: bed en hengel ----------

    // Een bed is 3 wol van dezelfde kleur en 3 planken. Wol komt van schapen.
    async makeBed () {
      const colors = {}
      for (const it of this.bot.inventory.items()) {
        const m = it.name.match(WOOL)
        if (m) colors[m[1]] = (colors[m[1]] || 0) + it.count
      }
      const color = Object.keys(colors).find((c) => colors[c] >= 3)
      if (!color) return this.owns('shears') ? this.shearSheep() : this.huntFor('sheep', WOOL, 'wol')
      const planks = 3 + (this.owns('crafting_table') || this.nearBlock('crafting_table', 16) ? 0 : 4)
      await this.ensurePlanks(planks)
      const table = await this.station('crafting_table')
      if (await this.craft(`${color}_bed`, 1, table)) this.log(`maakt een ${color}_bed`)
      await this.takeStation(table)
    },

    // Een hengel is 3 stokken en 2 draad. Draad komt van spinnen (vooral 's nachts) of spinnenwebben.
    async makeRod () {
      if (this.countItems(STRING) < 2) {
        const web = this.candidates(/^cobweb$/, 32, false)[0]
        if (web) {
          // Met een zwaard levert een spinnenweb draad op, met de hand niets.
          await this.goto(new goals.GoalLookAtBlock(web, this.bot.world), 25_000)
          const sword = this.bot.inventory.items().find((it) => /_sword$/.test(it.name))
          const block = this.bot.blockAt(web)
          if (sword && block?.name === 'cobweb') {
            await this.bot.equip(sword, 'hand')
            await withTimeout(this.bot.dig(block), 10_000, () => this.bot.stopDigging())
            await this.collectAll(web, 4)
          }
          return
        }
        if (!this.isNight() && !this.bot.nearestEntity((e) => /spider$/.test(e.name))) {
          // Overdag zijn er nauwelijks spinnen: eerst iets anders doen.
          this.pauseGoal('fishing_rod', 3 * 60_000)
          return
        }
        return this.huntFor(/spider$/, STRING, 'draad')
      }
      await this.make('fishing_rod')
    },

    // ---------- dieren: scheren en fokken ----------

    // Een schaap scheren in plaats van doden. Een geschoren schaap (zonder wol) slaat hij over.
    async shearSheep () {
      const bot = this.bot
      await this.surface()
      const sheep = bot.nearestEntity((e) => e.name === 'sheep' && !this.isSheared(e) && !this.skipBlocks.has(`mob${e.id}`) &&
        e.position.distanceTo(bot.entity.position) < 64 && Math.abs(e.position.y - bot.entity.position.y) < 20)
      if (!sheep) {
        await this.explore(80)
        return
      }
      const before = this.countItems(WOOL)
      await this.goto(new goals.GoalFollow(sheep, 1.5), 30_000).catch(() => this.guard())
      const shears = bot.inventory.items().find((it) => it.name === 'shears')
      if (!shears || !sheep.isValid || sheep.position.distanceTo(bot.entity.position) > 4) return
      await bot.equip(shears, 'hand')
      await bot.lookAt(sheep.position.offset(0, sheep.height * 0.7, 0), true)
      await bot.activateEntity(sheep)
      await this.collectAll(sheep.position, 6)
      if (this.countItems(WOOL) > before) this.log('scheert een schaap')
      else this.skipBlocks.set(`mob${sheep.id}`, Date.now() + 5 * 60_000)
    },

    // Metadata van een schaap: bit 0x10 van het wol-veld = geschoren.
    isSheared (sheep) {
      const flags = sheep.metadata?.[17]
      return typeof flags === 'number' && (flags & 0x10) !== 0
    },

    // Twee dieren van dezelfde soort voeren, zodat ze een jong krijgen.
    async breed () {
      const bot = this.bot
      await this.surface()
      this.bredAt = this.bredAt || new Map()
      const now = Date.now()
      for (const [kind, food] of Object.entries(BREED_FOOD)) {
        const item = () => bot.inventory.items().find((it) => food.test(it.name))
        if (!item() || this.countItems(food) < 2) continue
        const pair = Object.values(bot.entities)
          .filter((e) => e.name === kind && !(this.bredAt.get(e.id) > now) && !this.isBaby(e) &&
            e.position.distanceTo(bot.entity.position) < 32 && Math.abs(e.position.y - bot.entity.position.y) < 6)
          .sort((a, b) => a.position.distanceTo(bot.entity.position) - b.position.distanceTo(bot.entity.position))
          .slice(0, 2)
        if (pair.length < 2) continue
        this.log(`gaat ${kind}s fokken`)
        for (const animal of pair) {
          this.guard()
          await this.goto(new goals.GoalFollow(animal, 1.5), 25_000).catch(() => this.guard())
          if (!animal.isValid || !item()) return
          await bot.equip(item(), 'hand')
          await bot.lookAt(animal.position.offset(0, animal.height * 0.7, 0), true)
          await bot.activateEntity(animal)
          this.bredAt.set(animal.id, now + BREED_COOLDOWN_MS)
          await sleep(600)
        }
        await this.lookAround(3) // even kijken hoe het jong verschijnt
        return
      }
      // Geen twee dieren in de buurt die hij kan voeren: zaadjes halen (voor kippen) en verder zoeken.
      debug(this.name, 'geen dieren om te fokken in de buurt')
      if (this.countItems(/^wheat_seeds$/) < 2) await this.gatherSeeds(3)
      await this.explore(60)
    },

    // Metadata van een dier: veld 16 = jong. Jonge dieren kun je niet laten fokken.
    isBaby (entity) {
      return entity.metadata?.[16] === true
    },

    // ---------- akker ----------

    // Een eigen akkertje naast water: omploegen, zaaien, rijp gewas oogsten, bottenmeel gebruiken
    // en brood of gebakken aardappels maken. De plek staat in state/<naam>.json.
    async farm () {
      const bot = this.bot
      if (!this.owned().some((it) => /_hoe$/.test(it.name))) return this.progress()
      await this.surface()
      if (!this.state.farm || !this.farmStillThere()) {
        const water = this.findFarmSpot()
        if (!water) {
          await this.explore(80)
          return
        }
        this.state.farm = { x: water.x, y: water.y, z: water.z }
        this.saveState()
        this.log(`legt een akker aan bij ${water.x} ${water.y} ${water.z}`)
      }
      const center = new Vec3(this.state.farm.x, this.state.farm.y, this.state.farm.z)
      if (!await this.walkTo(center, 3, 120_000)) return
      this.guard()
      await this.makeBoneMeal()
      // Graanzaad halen als hij dat niet heeft, ook als hij wel wortels heeft: anders komt er nooit graan
      if (this.countItems(/^wheat_seeds$/) < 2) await this.gatherSeeds(4)
      let harvested = 0
      let planted = 0
      let boneMealed = 0
      for (const plot of this.farmPlots(center)) {
        this.guard()
        const above = bot.blockAt(plot.offset(0, 1, 0))
        if (!above) continue
        if (CROP_BLOCKS.has(above.name)) {
          const age = above.getProperties().age
          if (age >= RIPE[above.name]) {
            if (await this.farmReach(plot)) {
              await withTimeout(bot.dig(above), 5000, () => bot.stopDigging())
              harvested++
              if (await this.plant(plot)) planted++
            }
          } else if (this.countItems(/^bone_meal$/) > 0 && Math.random() < 0.5 && await this.farmReach(plot)) {
            await this.useOn(/^bone_meal$/, above)
            if ((bot.blockAt(above.position)?.getProperties().age ?? 0) > age) boneMealed++
          }
        } else if (REPLACEABLE.has(above.name) && this.hasSeed()) {
          if (!await this.farmReach(plot)) continue
          const ground = bot.blockAt(plot)
          if (/^(dirt|grass_block)$/.test(ground?.name)) await this.useOn(/_hoe$/, ground)
          if (await this.plant(plot)) planted++
        }
      }
      await this.collectAll(center, FARM_RADIUS + 3)
      if (harvested || planted || boneMealed) {
        this.log(`akker: ${harvested} geoogst, ${planted} gezaaid` + (boneMealed ? `, ${boneMealed}x bottenmeel` : ''))
      }
      await this.cookFarmFood()
    },

    farmStillThere () {
      const f = this.state.farm
      const b = this.bot.blockAt(new Vec3(f.x, f.y, f.z))
      return !b || b.name === 'water' // niet geladen telt als "nog daar"
    },

    // Water aan de oppervlakte met genoeg gras of aarde eromheen op dezelfde hoogte.
    findFarmSpot () {
      const bot = this.bot
      const water = bot.findBlocks({ matching: bot.registry.blocksByName.water.id, maxDistance: 48, count: 300 })
        .filter((p) => bot.blockAt(p.offset(0, 1, 0))?.name === 'air' && !isProtected(p))
        .sort((a, b) => a.distanceTo(bot.entity.position) - b.distanceTo(bot.entity.position))
      return water.find((w) => this.farmPlots(w).length >= 6) || null
    },

    // Akkerplekken: aarde, gras of akkerland rond het water, met ruimte erboven. Hooguit FARM_PLOTS.
    farmPlots (water) {
      const bot = this.bot
      const plots = []
      for (let dx = -FARM_RADIUS; dx <= FARM_RADIUS; dx++) {
        for (let dz = -FARM_RADIUS; dz <= FARM_RADIUS; dz++) {
          if (!dx && !dz) continue
          const p = water.offset(dx, 0, dz)
          const ground = bot.blockAt(p)
          const above = bot.blockAt(p.offset(0, 1, 0))
          if (!ground || !above || isProtected(p)) continue
          if (!/^(dirt|grass_block|farmland)$/.test(ground.name)) continue
          if (!REPLACEABLE.has(above.name) && !CROP_BLOCKS.has(above.name)) continue
          plots.push(p)
        }
      }
      return plots.sort((a, b) => a.distanceTo(water) - b.distanceTo(water)).slice(0, FARM_PLOTS)
    },

    async farmReach (plot) {
      if (this.bot.entity.position.distanceTo(plot.offset(0.5, 1, 0.5)) < 4) return true
      try {
        await this.goto(new goals.GoalNear(plot.x, plot.y + 1, plot.z, 2), 15_000)
        return true
      } catch {
        this.guard()
        return false
      }
    },

    hasSeed () {
      return this.bot.inventory.items().some((it) => CROPS[it.name])
    },

    // Het gewas dat er het minst staat, zodat de akker gemengd blijft (wortels vermenigvuldigen
    // zich anders zo snel dat er nooit graan komt). Eén wortel of aardappel bewaart hij om te eten.
    async plant (plot) {
      const bot = this.bot
      const ground = bot.blockAt(plot)
      if (ground?.name !== 'farmland' || !REPLACEABLE.has(bot.blockAt(plot.offset(0, 1, 0))?.name)) return false
      const onFarm = {}
      for (const p of this.farmPlots(new Vec3(this.state.farm.x, this.state.farm.y, this.state.farm.z))) {
        const crop = bot.blockAt(p.offset(0, 1, 0))?.name
        if (CROP_BLOCKS.has(crop)) onFarm[crop] = (onFarm[crop] || 0) + 1
      }
      const seed = Object.keys(CROPS)
        .map((n) => bot.inventory.items().find((it) => it.name === n))
        .filter((it) => it && (it.name.endsWith('_seeds') || it.count > 1))
        .sort((a, b) => (onFarm[CROPS[a.name].block] || 0) - (onFarm[CROPS[b.name].block] || 0))[0]
      if (!seed) return false
      try {
        await bot.equip(seed, 'hand')
        await bot.lookAt(plot.offset(0.5, 1, 0.5), true)
        await bot.activateBlock(ground, new Vec3(0, 1, 0))
        await sleep(250)
        return CROP_BLOCKS.has(bot.blockAt(plot.offset(0, 1, 0))?.name)
      } catch {
        return false
      }
    },

    // Een item gebruiken op een blok (schoffel op aarde, bottenmeel op een gewas).
    async useOn (itemRe, block) {
      const bot = this.bot
      const item = bot.inventory.items().find((it) => itemRe.test(it.name))
      if (!item) return
      try {
        await bot.equip(item, 'hand')
        await bot.lookAt(block.position.offset(0.5, 0.9, 0.5), true)
        await bot.activateBlock(block, new Vec3(0, 1, 0))
        await sleep(300)
      } catch {}
    },

    // Zaadjes komen uit gras (niet altijd). Geeft true als hij er nu heeft.
    async gatherSeeds (want) {
      const bot = this.bot
      for (let i = 0; i < want * 4 && this.countItems(/^wheat_seeds$/) < want; i++) {
        this.guard()
        const grass = bot.findBlock({ matching: this.blockIds(GRASS), maxDistance: 24 })
        if (!grass) break
        try {
          await this.goto(new goals.GoalLookAtBlock(grass.position, bot.world), 15_000)
          await withTimeout(bot.dig(bot.blockAt(grass.position)), 3000, () => bot.stopDigging())
          await this.collectAll(grass.position, 3)
        } catch {
          this.guard()
          this.skipBlocks.set(grass.position.toString(), Date.now() + 5 * 60_000)
        }
      }
      return this.hasSeed()
    },

    // Botten (van skeletten) worden bottenmeel: 1 bot is 3 bottenmeel, zonder werkbank.
    async makeBoneMeal () {
      for (let i = 0; i < 3 && this.countItems(/^bone$/) > 0 && this.countItems(/^bone_meal$/) < 6; i++) {
        if (!await this.craft('bone_meal', 1, null)) return
      }
    },

    // Graan wordt brood, aardappels gebakken aardappels.
    async cookFarmFood () {
      if (this.countItems(/^wheat$/) >= 3 + 2) { // 2 graan bewaren om koeien te fokken
        const table = await this.station('crafting_table').catch(() => null)
        if (table) {
          let made = 0
          while (this.countItems(/^wheat$/) >= 5 && made < 4 && await this.craft('bread', 1, table)) made++
          if (made) this.log(`bakt ${made} brood`)
          await this.takeStation(table)
        }
      }
      if (this.countItems(/^potato$/) >= 4) await this.smelt('potato', this.countItems(/^potato$/) - 2)
    },

    // Jaagt op een dier of mob tot de buit binnen is (één poging per keer).
    async huntFor (mob, itemRe, what) {
      const bot = this.bot
      await this.surface()
      const matches = (name) => typeof mob === 'string' ? name === mob : mob.test(name)
      const target = bot.nearestEntity((e) => matches(e.name) && !this.skipBlocks.has(`mob${e.id}`) &&
        e.position.distanceTo(bot.entity.position) < 64 && Math.abs(e.position.y - bot.entity.position.y) < 20)
      if (!target) {
        await this.explore(80)
        return
      }
      debug(this.name, `jaagt op ${target.name} voor ${what}`)
      const before = this.countItems(itemRe)
      await this.fight(target)
      await this.collectAll(bot.entity.position, 8)
      if (this.countItems(itemRe) === before) this.skipBlocks.set(`mob${target.id}`, Date.now() + 60_000)
    },

    // 's Nachts: bed neerzetten, slapen tot het dag is, en het bed weer meenemen.
    async sleepNight () {
      const bot = this.bot
      const bed = bot.inventory.items().find((it) => BED.test(it.name))
      if (!bed || !this.isNight()) return
      this.sleptOn = bot.time.day
      const block = await this.placeBed(bed)
      if (!block) {
        debug(this.name, 'geen plek voor een bed')
        return
      }
      try {
        await bot.sleep(block)
        this.log('gaat slapen')
        const end = Date.now() + SLEEP_MAX_MS
        while (this.online && bot.isSleeping && Date.now() < end) await sleep(1000)
        if (this.online && bot.isSleeping) await bot.wake()
        if (this.online) this.log('wordt wakker')
      } catch (err) {
        // Monsters in de buurt, of net weer dag
        debug(this.name, 'kan niet slapen:', err.message)
      } finally {
        if (this.online) {
          await sleep(500)
          const current = bot.blockAt(block.position)
          if (current && BED.test(current.name)) {
            try {
              await withTimeout(bot.dig(current), 5000, () => bot.stopDigging())
              await this.collectAll(block.position, 4)
            } catch {}
          }
        }
      }
    },

    // Een bed is twee blokken lang, in de richting waarin de bot kijkt.
    async placeBed (item) {
      const bot = this.bot
      const feet = bot.entity.position.floored()
      const free = (p) => REPLACEABLE.has(bot.blockAt(p)?.name) && REPLACEABLE.has(bot.blockAt(p.offset(0, 1, 0))?.name) &&
        bot.blockAt(p.offset(0, -1, 0))?.boundingBox === 'block' && !isProtected(p)
      for (const d of SIDES) {
        const foot = feet.plus(d)
        const head = foot.plus(d)
        if (!free(foot) || !free(head)) continue
        try {
          await bot.equip(item, 'hand')
          await bot.lookAt(head.offset(0.5, 0, 0.5), true)
          await withTimeout(bot.placeBlock(bot.blockAt(foot.offset(0, -1, 0)), new Vec3(0, 1, 0)), 3000)
        } catch {}
        await sleep(300)
        const placed = bot.blockAt(foot)
        if (placed && BED.test(placed.name)) return placed
      }
      return null
    },

    // Vissen bij open water in de buurt.
    async fish () {
      const bot = this.bot
      if (!this.owns('fishing_rod')) return this.progress()
      await this.surface()
      const spot = this.fishingSpot()
      if (!spot) {
        await this.explore(80)
        return
      }
      await this.goto(new goals.GoalBlock(spot.stand.x, spot.stand.y, spot.stand.z), 45_000)
      const rod = bot.inventory.items().find((it) => it.name === 'fishing_rod')
      if (!rod) return
      await bot.equip(rod, 'hand')
      await bot.lookAt(spot.water.offset(0.5, 0.9, 0.5), true)
      this.log('gaat vissen')
      const casts = Math.floor(Math.random() * 7) + 4
      let caught = 0
      for (let i = 0; i < casts && this.online && !this.defending && !this.freeing; i++) {
        const before = bot.inventory.items().length + bot.inventory.items().reduce((s, it) => s + it.count, 0)
        try {
          await withTimeout(bot.fish(), 60_000, () => bot.activateItem())
        } catch {
          break
        }
        await sleep(600)
        if (bot.inventory.items().length + bot.inventory.items().reduce((s, it) => s + it.count, 0) > before) caught++
        if (Math.random() < 0.3) await bot.look(bot.entity.yaw + (Math.random() - 0.5) * 0.6, bot.entity.pitch, false)
      }
      this.log(`klaar met vissen: ${caught} gevangen`)
      await this.eatIfHungry()
    },

    // Een droge plek naast water, met minstens 3x3 water ervoor (in een plas van één blok bijt niks).
    fishingSpot () {
      const bot = this.bot
      const water = bot.findBlocks({ matching: bot.registry.blocksByName.water.id, maxDistance: 48, count: 400 })
        .filter((p) => bot.blockAt(p.offset(0, 1, 0))?.name === 'air')
        .sort((a, b) => a.distanceTo(bot.entity.position) - b.distanceTo(bot.entity.position))
      const isWater = (p) => bot.blockAt(p)?.name === 'water'
      for (const w of water.slice(0, 80)) {
        for (const d of SIDES) {
          const ground = w.minus(d)
          const stand = ground.offset(0, 1, 0)
          if (bot.blockAt(ground)?.boundingBox !== 'block' || !REPLACEABLE.has(bot.blockAt(stand)?.name) ||
            !REPLACEABLE.has(bot.blockAt(stand.offset(0, 1, 0))?.name) || isProtected(stand)) continue
          const ahead = w.plus(d).plus(d)
          if ([w.plus(d), ahead, ahead.plus(new Vec3(d.z, 0, d.x)), ahead.minus(new Vec3(d.z, 0, d.x))].every(isWater)) {
            return { stand, water: w.plus(d) }
          }
        }
      }
      return null
    },

    // ---------- werkbank en oven ----------

    nearBlock (name, maxDistance) {
      const type = this.bot.registry.blocksByName[name].id
      return this.bot.findBlock({ matching: type, maxDistance })
    },

    // Een werkbank of oven binnen bereik: een bestaande in de buurt, of de eigen neerzetten.
    async station (name) {
      const existing = this.nearBlock(name, 16)
      if (existing) {
        try {
          await this.goto(new goals.GoalNear(existing.position.x, existing.position.y, existing.position.z, 2), 20_000)
          return existing
        } catch {
          this.guard()
        }
      }
      if (!this.owns(name)) await this.make(name)
      let block = null
      for (let i = 0; i < 3 && block?.name !== name; i++) {
        this.guard()
        // Lukt het hier niet (in water, tussen planten, op een helling): een stukje verderop.
        if (i > 0) await this.explore(10).catch(() => this.guard())
        block = await this.placeStation(name)
        if (block?.name !== name) block = await this.placeInWall(name)
      }
      if (block?.name !== name) throw new Interrupted(`kan ${name} niet neerzetten`)
      return block
    },

    // Op een vrije plek om de bot heen. Bloemen, gras en bladeren haalt hij eerst weg.
    async placeStation (name) {
      const bot = this.bot
      const feet = bot.entity.position.floored()
      for (const dy of [0, -1, 1]) {
        for (let dx = -2; dx <= 2; dx++) {
          for (let dz = -2; dz <= 2; dz++) {
            const spot = feet.offset(dx, dy, dz)
            const at = bot.blockAt(spot)
            const below = bot.blockAt(spot.offset(0, -1, 0))
            if (!at || at.boundingBox !== 'empty' || /water|lava|torch/.test(at.name)) continue
            if (!below || below.boundingBox !== 'block' || /chest|crafting_table|furnace|leaves/.test(below.name)) continue
            if (isProtected(spot) || this.overlapsMe(spot)) continue
            this.guard()
            try {
              if (!/air$/.test(at.name)) await withTimeout(bot.dig(at), 4000, () => bot.stopDigging())
              const item = bot.inventory.items().find((it) => it.name === name)
              if (!item) return null
              await bot.equip(item, 'hand')
              await withTimeout(bot.placeBlock(below, new Vec3(0, 1, 0)), 3000)
              return bot.blockAt(spot)
            } catch (err) {
              debug(this.name, `${name} neerzetten op ${spot} (${at.name} op ${below.name}):`, err.message)
              // Soms staat hij er toch, maar kwam de melding te laat.
              await sleep(300)
              if (bot.blockAt(spot)?.name === name) return bot.blockAt(spot)
            }
          }
        }
      }
      return null
    },

    // In een smalle gang is er geen plek naast de bot: een blok uit de muur hakken en hem daar zetten.
    async placeInWall (name) {
      const bot = this.bot
      const feet = bot.entity.position.floored()
      for (const d of SIDES) {
        const spot = feet.plus(d)
        const block = bot.blockAt(spot)
        const below = bot.blockAt(spot.offset(0, -1, 0))
        if (!block || block.boundingBox !== 'block' || below?.boundingBox !== 'block') continue
        if (isProtected(spot) || this.liquidAt(spot)) continue
        if (!await this.digBlock(block)) continue
        const item = bot.inventory.items().find((it) => it.name === name)
        if (item && await this.placeAt(spot, item)) return bot.blockAt(spot)
      }
      return null
    },

    async takeStation (block) {
      const bot = this.bot
      const current = block && bot.blockAt(block.position)
      if (!current || current.name !== block.name || isProtected(block.position)) return
      if (current.name === 'furnace' && !this.ownsTier('wooden_pickaxe')) return
      try {
        if (await this.digBlock(current)) await this.collectAll(block.position, 4)
      } catch (err) {
        this.guard()
      }
    },

    // ---------- verzamelen ----------

    toolFor (block) {
      const kind = /_log$|_planks$|crafting_table|chest/.test(block.name)
        ? 'axe'
        : /^(dirt|grass_block|sand|red_sand|gravel|clay)$/.test(block.name) ? 'shovel' : 'pickaxe'
      // Het beste, en van twee dezelfde eerst het meest versleten.
      return this.bot.inventory.items()
        .filter((it) => it.name.endsWith(`_${kind}`))
        .sort((a, b) => TIERS.indexOf(b.name.split('_')[0]) - TIERS.indexOf(a.name.split('_')[0]) ||
          b.durabilityUsed - a.durabilityUsed)[0]
    },

    async digBlock (block) {
      const bot = this.bot
      if (!block || isProtected(block.position) || !bot.canDigBlock(block)) return false
      const tool = this.toolFor(block)
      if (tool && bot.heldItem?.type !== tool.type) await bot.equip(tool, 'hand')
      await withTimeout(bot.dig(block), 20_000, () => bot.stopDigging())
      return true
    },

    isExposed (pos) {
      return AROUND.some((d) => {
        const b = this.bot.blockAt(pos.plus(d))
        return b && b.boundingBox !== 'block' && !/water|lava/.test(b.name)
      })
    },

    // Is er naast dit blok een plek met grond eronder? Hoog in de wand of het plafond van een grot moet hij
    // bouwen om erbij te komen, en dan valt hij makkelijk dood.
    hasFooting (pos) {
      const solid = (p) => this.bot.blockAt(p)?.boundingBox === 'block'
      return AROUND.some((d) => {
        const p = pos.plus(d)
        if (solid(p)) return false
        for (let y = 1; y <= SAFE_DROP + 1; y++) if (solid(p.offset(0, -y, 0))) return true
        return false
      })
    },

    liquidAt (pos) {
      return AROUND.some((d) => /water|lava/.test(this.bot.blockAt(pos.plus(d))?.name || ''))
    },

    blockIds (re) {
      return this.bot.registry.blocksArray.filter((b) => re.test(b.name)).map((b) => b.id)
    },

    candidates (re, maxDistance, exposed) {
      const now = Date.now()
      return this.bot.findBlocks({ matching: this.blockIds(re), maxDistance, count: 200 })
        .filter((p) => !isProtected(p) && !(this.skipBlocks.get(p.toString()) > now) &&
          !this.fallsOn(p) && (!exposed || (this.isExposed(p) && this.hasFooting(p))))
    },

    exposedNear (re, maxDistance) {
      return this.candidates(re, maxDistance, true).length > 0
    },

    // Verzamelt blokken tot hij `want` stuks van `itemRe` heeft. Met `exposed` alleen blokken die
    // aan lucht grenzen: een speler ziet ook geen erts dwars door steen heen.
    async gather (blockRe, itemRe, want, { maxDistance = 32, exposed = false } = {}) {
      const bot = this.bot
      const needsPickaxe = itemRe !== LOG
      let failed = 0
      while (this.countItems(itemRe) < want) {
        this.guard()
        if (failed > 6) return false
        if (needsPickaxe) {
          await this.replaceWorn()
          if (!this.hasItem(/_pickaxe$/)) return false
        }
        const pos = this.candidates(blockRe, maxDistance, exposed)[0]
        if (!pos) return false
        const skip = () => {
          this.skipBlocks.set(pos.toString(), Date.now() + 5 * 60_000)
          failed++
        }
        const before = this.countItems(itemRe)
        try {
          // Op weg naar het blok hakt de pathfinder ook door steen: het houweel in de gaten houden.
          await this.goto(new goals.GoalLookAtBlock(pos, bot.world), 25_000, needsPickaxe ? () => this.mustStopDigging() : null)
          this.guard()
          const block = bot.blockAt(pos)
          if (!block || !blockRe.test(block.name)) continue
          if (!await this.digBlock(block)) {
            skip()
            continue
          }
          await this.collectAll(pos, 6)
        } catch (err) {
          this.guard()
          if (!needsPickaxe || !this.mustStopDigging()) skip()
          continue
        }
        if (this.countItems(itemRe) > before) failed = 0
        else skip()
      }
      return true
    },

    // Raapt alles op wat in de buurt ligt.
    async collectAll (around, radius) {
      const bot = this.bot
      await sleep(400)
      for (let i = 0; i < 5; i++) {
        const drop = bot.nearestEntity((e) => e.name === 'item' && e.position.distanceTo(around) < radius)
        if (!drop) return
        try {
          await this.goto(new goals.GoalNear(drop.position.x, drop.position.y, drop.position.z, 0), 8000)
        } catch {
          this.guard()
          return
        }
        await sleep(300)
      }
    },

    // ---------- ondergronds ----------

    underground () {
      const bot = this.bot
      const p = bot.entity.position.floored()
      for (let y = 2; y <= 50; y++) {
        const b = bot.blockAt(p.offset(0, y, 0))
        if (b && b.boundingBox === 'block' && !/leaves|log|glass/.test(b.name)) return true
      }
      return false
    },

    // Terug naar boven, naar de plek waar hij naar beneden ging.
    async surface () {
      if (!this.underground()) return
      const e = this.state.entrance
      if (e && await this.walkTo(new Vec3(e.x, e.y, e.z), 2, 90_000)) {
        this.guard()
        if (!this.underground()) return
      }
      const worn = () => this.wornTool() === 'pickaxe'
      for (let tries = 0; tries < 3; tries++) {
        this.guard()
        await this.replaceWorn()
        try {
          await this.goto(new goals.GoalY(Math.max(70, Math.floor(this.bot.entity.position.y) + 10)), 60_000, worn)
          return
        } catch (err) {
          this.guard()
          if (worn()) continue // onderweg versleten: eerst een nieuwe, dan verder omhoog
          debug(this.name, 'komt niet boven de grond:', err.message)
          return
        }
      }
    },

    // Mijnt erts: eerst wat er zichtbaar is, anders dieper graven of een gang maken.
    async mineOre (oreRe, itemRe, want, targetY = IRON_Y) {
      while (this.countItems(itemRe) < want) {
        this.guard()
        await this.dropJunk()
        await this.eatIfHungry()
        if (!this.hasItem(/_pickaxe$/)) await this.ensure('stone_pickaxe', 1)
        await this.replaceWorn()
        if (await this.gather(oreRe, itemRe, want, { maxDistance: 20, exposed: true })) return
        if (this.mustStopDigging()) continue
        const stop = () => this.exposedNear(oreRe, 8) || this.mustStopDigging()
        if (this.bot.entity.position.y > targetY + 2) await this.descend(targetY, stop)
        else await this.tunnel(14, stop)
      }
    },

    // Een trap naar beneden, tot targetY of tot stop() waar is.
    async descend (targetY, stop) {
      if (!this.underground()) {
        const p = this.bot.entity.position.floored()
        this.state.entrance = { x: p.x, y: p.y, z: p.z }
        this.saveState()
      }
      let dir = this.safeDir(true)
      let steps = 0
      for (let blocked = 0; this.bot.entity.position.y > targetY && blocked < 4;) {
        this.guard()
        if (this.stepLoose(dir, true)) dir = this.safeDir(true)
        if (await this.digStep(dir, true)) {
          blocked = 0
          if (++steps % 8 === 0) await this.placeTorch()
          if (stop && stop()) return
        } else {
          blocked++
          dir = this.safeDir(true, dir)
        }
      }
      // Steeds water of lava in de weg: ergens anders opnieuw beginnen.
      if (this.bot.entity.position.y > targetY) await this.tunnel(8, stop)
    },

    // Een rechte gang van twee hoog.
    async tunnel (length, stop) {
      let dir = this.safeDir(false)
      for (let i = 0, blocked = 0; i < length && blocked < 4; i++) {
        this.guard()
        if (this.stepLoose(dir, false)) dir = this.safeDir(false)
        if (await this.digStep(dir, false)) {
          if (i % 8 === 7) await this.placeTorch()
          if (stop && stop()) return
        } else {
          blocked++
          dir = this.safeDir(false, dir)
        }
      }
      // Helemaal ingesloten: een eind verderop verder.
      if (this.stepBlocked) {
        this.stepBlocked = false
        await this.explore(25)
      }
    },

    // Een richting die niet meteen vastloopt; liefst rechtdoor, anders een andere dan `not`.
    safeDir (down, not = null) {
      const keep = this.digDir
      const options = SIDES.filter((d) => d !== not)
      const safe = options.filter((d) => this.stepSafe(d, down))
      // Liever niet onder grind of zand door.
      const firm = safe.filter((d) => !this.stepLoose(d, down))
      const ok = firm.length ? firm : safe
      if (!not && keep && ok.includes(keep)) return keep
      const list = ok.length ? ok : options
      this.stepBlocked = ok.length === 0
      this.digDir = list[Math.floor(Math.random() * list.length)]
      return this.digDir
    },

    stepCells (dir, down) {
      const front = this.bot.entity.position.floored().plus(dir)
      const cells = [front.offset(0, 1, 0), front]
      if (down) cells.push(front.offset(0, -1, 0))
      return cells
    },

    // Geen water of lava ernaast, geen huis, en een vloer om op te staan.
    stepSafe (dir, down) {
      const bot = this.bot
      const cells = this.stepCells(dir, down)
      const floor = bot.blockAt(cells[cells.length - 1].offset(0, -1, 0))
      if (!floor || floor.boundingBox !== 'block') return false
      return cells.every((c) => {
        const b = bot.blockAt(c)
        return b && !isProtected(c) && !/water|lava|bedrock/.test(b.name) && !this.liquidAt(c)
      })
    },

    // Ligt er grind of zand op dit blok, of is het dat zelf?
    fallsOn (pos) {
      return [pos, pos.offset(0, 1, 0)].some((p) => FALLING.test(this.bot.blockAt(p)?.name || ''))
    },

    stepLoose (dir, down) {
      return this.stepCells(dir, down).some((c) => this.fallsOn(c))
    },

    // Hakt de cellen voor de bot leeg en wacht tot er niets meer navalt. De bot blijft staan: wat
    // valt, komt vóór hem terecht en niet op zijn hoofd.
    async clearCells (cells) {
      const bot = this.bot
      const top = cells[0]
      for (let i = 0; i < 24; i++) {
        this.guard()
        const block = cells.map((c) => bot.blockAt(c)).find((b) => b && b.boundingBox === 'block')
        if (block) {
          if (!await this.digBlock(block)) return false
          await sleep(FALLING.test(block.name) ? 400 : 100)
          continue
        }
        const falling = bot.nearestEntity((e) => e.name === 'falling_block' && Math.abs(e.position.x - top.x - 0.5) < 1 &&
          Math.abs(e.position.z - top.z - 0.5) < 1)
        if (!falling && !FALLING.test(bot.blockAt(top.offset(0, 1, 0))?.name || '')) return true
        await sleep(300)
      }
      return false
    },

    async digStep (dir, down) {
      const bot = this.bot
      if (!this.stepSafe(dir, down)) return false
      const cells = this.stepCells(dir, down)
      if (!await this.clearCells(cells)) return false
      const to = cells[cells.length - 1]
      // Tijdens het graven kan er lava of water zichtbaar zijn geworden.
      if (!this.stepSafe(dir, down)) return false
      try {
        await this.goto(new goals.GoalBlock(to.x, to.y, to.z), 8000)
      } catch {
        this.guard()
        return false
      }
      return true
    },

    // Vangnet: zit zijn hoofd in een blok, dan laat hij alles vallen en hakt zich vrij.
    headBlock () {
      const p = this.bot.entity?.position
      if (!p) return null
      for (const [dx, dz] of [[0, 0], [0.23, 0], [-0.23, 0], [0, 0.23], [0, -0.23]]) {
        const b = this.bot.blockAt(p.offset(dx, 1.62, dz))
        if (b && b.boundingBox === 'block' && b.diggable && !/leaves|glass|slab|stairs|chest/.test(b.name)) return b
      }
      return null
    },

    // Vangnet: Mineflayer zwemt niet vanzelf omhoog als de bot stilstaat (vissen, akker). Is zijn
    // hoofd onder water, dan houdt hij springen ingedrukt tot hij boven is; anders verdrinkt hij.
    swimUp () {
      const bot = this.bot
      const p = bot.entity?.position
      if (!p || !this.online || bot.health <= 0 || this.surfacing) return
      const underwater = /water/.test(bot.blockAt(p.offset(0, 1.62, 0))?.name || '')
      if (underwater && !bot.getControlState('jump')) {
        bot.setControlState('jump', true)
        this.swimming = true
      } else if (!underwater && this.swimming) {
        bot.setControlState('jump', false)
        this.swimming = false
      }
    },

    async freeHead () {
      const bot = this.bot
      if (this.freeing || !this.online || bot.health <= 0 || !this.headBlock()) return
      this.freeing = true // houdt al het andere werk tegen (zie guard)
      try {
        bot.pathfinder.setGoal(null)
        bot.clearControlStates()
        bot.stopDigging()
        for (let i = 0; i < 20 && this.online && bot.health > 0; i++) {
          const block = this.headBlock()
          if (!block) break
          debug(this.name, `zit met zijn hoofd in een blok (${block.name}), hakt zich los`)
          const tool = this.toolFor(block)
          try {
            if (tool && bot.heldItem?.type !== tool.type) await bot.equip(tool, 'hand')
            await withTimeout(bot.dig(block, true), 6000, () => bot.stopDigging())
          } catch {}
          await sleep(150)
        }
      } catch {} finally {
        this.freeing = false
      }
    },

    async placeTorch () {
      const bot = this.bot
      const torch = bot.inventory.items().find((it) => it.name === 'torch')
      if (!torch) return
      const feet = bot.entity.position.floored()
      const floor = bot.blockAt(feet.offset(0, -1, 0))
      if (!floor || floor.boundingBox !== 'block' || bot.blockAt(feet)?.name !== 'air') return
      try {
        await bot.equip(torch, 'hand')
        await withTimeout(bot.placeBlock(floor, new Vec3(0, 1, 0)), 3000)
      } catch {}
    },

    // Zonder pickaxe de nacht door: een gat van drie diep graven, dichtmaken en wachten.
    async shelter () {
      const bot = this.bot
      debug(this.name, 'schuilt voor de nacht')
      const start = bot.entity.position.floored()
      for (let i = 1; i <= 3; i++) {
        this.guard()
        const b = bot.blockAt(start.offset(0, -i, 0))
        const below = bot.blockAt(start.offset(0, -i - 1, 0))
        if (!b || !below || below.boundingBox !== 'block' || this.liquidAt(b.position)) break
        if (!await this.digBlock(b)) break
        await sleep(700)
      }
      const lid = bot.entity.position.floored().offset(0, 2, 0)
      const item = bot.inventory.items().find((it) => /^(dirt|cobblestone)$/.test(it.name) || PLANKS.test(it.name))
      if (item && REPLACEABLE.has(bot.blockAt(lid)?.name)) await this.placeAt(lid, item)
      while (this.isNight()) {
        this.guard()
        if (Math.random() < 0.1) await bot.look(Math.random() * 6.28, 0, false)
        await sleep(3000)
      }
      await this.surface()
    },

    // ---------- overleven ----------

    async wearBest () {
      const bot = this.bot
      const tier = (it) => ARMOR_TIERS.indexOf(it.name.split('_')[0])
      const gold = await this.wearGold()
      for (const [piece, dest] of Object.entries(ARMOR)) {
        if (piece === gold) continue
        const best = bot.inventory.items()
          .filter((it) => it.name.endsWith(`_${piece}`))
          .sort((a, b) => tier(b) - tier(a))[0]
        const worn = bot.inventory.slots[bot.getEquipmentDestSlot(dest)]
        if (best && (!worn || tier(best) > tier(worn))) {
          try { await bot.equip(best, dest) } catch {}
        }
      }
      const shield = bot.inventory.items().find((it) => it.name === 'shield')
      if (shield && !bot.inventory.slots[bot.getEquipmentDestSlot('off-hand')]) {
        try { await bot.equip(shield, 'off-hand') } catch {}
      }
    },

    // In de Nether vallen piglins iedereen aan die geen goud draagt. Eén stuk is genoeg; liefst laarzen,
    // want die beschermen het minst. Geeft terug welk stuk van goud moet blijven, of null.
    async wearGold () {
      const bot = this.bot
      if (!/nether/.test(bot.game.dimension)) return null
      const pieces = Object.keys(ARMOR).reverse()
      const slot = (piece) => bot.getEquipmentDestSlot(ARMOR[piece])
      const worn = pieces.find((piece) => bot.inventory.slots[slot(piece)]?.name === `golden_${piece}`)
      if (worn) return worn
      const piece = pieces.find((p) => this.hasItem(new RegExp(`^golden_${p}$`)))
      if (!piece) return null
      try { await bot.equip(bot.inventory.items().find((it) => it.name === `golden_${piece}`), ARMOR[piece]) } catch { return null }
      return piece
    },

    async eatIfHungry () {
      const bot = this.bot
      const hurt = bot.health < 14 && bot.food < 20
      // Een gouden appel geneest, ook met een volle maag: alleen voor nood.
      // Na een appel duurt genezen even: niet meteen de volgende opeten.
      const apple = bot.health <= 6 && !(this.appleAt > Date.now() - 20_000) && bot.inventory.items().find((it) => GOLDEN_APPLE.test(it.name))
      if (bot.food >= 15 && !hurt && !apple) return
      const foods = bot.registry.foodsByName
      const food = apple || bot.inventory.items()
        .filter((it) => foods[it.name] && !GOLDEN_APPLE.test(it.name) && (!BAD_FOOD.test(it.name) || bot.food < 6))
        .sort((a, b) => foods[b.name].foodPoints - foods[a.name].foodPoints)[0]
      if (!food) return
      this.holdShield(false)
      try {
        await bot.equip(food, 'hand')
        if (food === apple) this.appleAt = Date.now()
        await withTimeout(bot.consume(), 5000)
        debug(this.name, `eet ${food.name}`)
      } catch {}
    },

    // Rommel weggooien als de inventaris bijna vol is.
    async dropJunk () {
      const bot = this.bot
      if (bot.inventory.emptySlotCount() > 6) return
      const seen = {}
      for (const it of bot.inventory.items()) {
        seen[it.name] = (seen[it.name] || 0) + 1
        const tooMuch = (JUNK.test(it.name) && !KEEP_ONE.test(it.name)) || (KEEP_ONE.test(it.name) && seen[it.name] > 1) || (it.name === 'cobblestone' && seen[it.name] > 3)
        if (!tooMuch) continue
        try { await bot.tossStack(it) } catch {}
        await sleep(200)
      }
    },

    // Na een dood terug naar de plek om de spullen op te rapen. Eén poging per dood.
    async recover () {
      const spot = this.deathSpot
      this.deathSpot = null
      this.startWork(3 * 60_000)
      if (!spot || Date.now() - spot.t > 4 * 60_000) return
      if (spot.pos.distanceTo(this.bot.entity.position) > 200) return
      this.log('gaat zijn spullen ophalen')
      const before = this.owned().length
      if (await this.walkTo(spot.pos, 3, 150_000)) {
        this.guard()
        for (let i = 0; i < 4; i++) await this.collectAll(spot.pos, 10)
      }
      const got = this.owned().length - before
      this.log(got > 0 ? `heeft ${got} stapels terug` : 'spullen niet teruggevonden')
      await this.wearBest()
    }
  })
}
