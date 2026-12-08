const mineflayer = require('mineflayer')
const fs = require('fs')
const sleep = ms => new Promise(r => setTimeout(r, ms))
const con = c => { console.log('CONSOLE> ' + c); fs.appendFileSync('server/console.fifo', c + '\n') }
let fails = 0
const check = (name, ok, extra = '') => { console.log(`${ok ? 'PASS' : 'FAIL'} ${name} ${extra}`); if (!ok) fails++ }
const chats = {}
function connect (name) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25565, username: name, version: '26.1', auth: 'offline' })
    chats[name] = chats[name] || []
    bot.on('messagestr', m => chats[name].push(m))
    bot.on('kicked', r => console.log('KICKED', name, JSON.stringify(r)))
    bot.on('error', e => console.log('ERR', name, e.message))
    bot.once('spawn', () => resolve(bot))
    setTimeout(() => reject(new Error('no spawn ' + name)), 60000)
  })
}
async function until (fn, ms = 90000) { const t = Date.now(); while (Date.now() - t < ms) { if (fn()) return true; await sleep(500) } return false }
const heard = (name, text) => chats[name].filter(m => m.includes(text)).length
const count = (bot, item) => bot.inventory.items().filter(i => i.name === item).reduce((a, i) => a + i.count, 0)
const dist = (a, b) => Math.hypot(a.x - b.x, a.z - b.z)
async function menu (bot, command) {
  const opened = new Promise(resolve => { bot.once('windowOpen', resolve); setTimeout(() => resolve(null), 5000) })
  bot.chat(command)
  return opened
}
async function main () {
  let a = await connect('UhcA'); let b = await connect('UhcB')
  await sleep(3000)
  con('op UhcA'); con('give UhcA diamond 5'); con('give UhcB emerald 7'); await sleep(2000)
  check('items given', count(a, 'diamond') === 5 && count(b, 'emerald') === 7)
  let w = await menu(a, '/uhc'); check('main menu opens', !!w)
  if (w) a.closeWindow(w)
  w = await menu(a, '/uhc panel'); check('host panel opens', !!w)
  if (w) a.closeWindow(w)
  { const n = heard('UhcA', 'تم فتح'); con('uhc open'); await until(() => heard('UhcA', 'تم فتح') > n) }
  const scores = []
  a._client.on('scoreboard_score', p => scores.push(p))
  a.chat('/uhc join'); await sleep(1000); b.chat('/uhc join'); await sleep(2000)
  const homeA = a.entity.position.clone()
  con('uhc start'); await until(() => count(a, 'cooked_beef') === 8); await sleep(2000)
  check('inventory cleared for event', count(a, 'diamond') === 0 && count(b, 'emerald') === 0)
  check('starter food', count(a, 'cooked_beef') === 8, count(a, 'cooked_beef'))
  check('scattered apart', dist(a.entity.position, b.entity.position) > 50, dist(a.entity.position, b.entity.position))
  check('sidebar visible', !!a.scoreboard.sidebar)
  a.chat('/spawn'); await sleep(1000)
  check('foreign command blocked', chats.UhcA.some(m => m.includes('ممنوع')))
  // CutClean: break an iron ore with a pickaxe
  const p = a.entity.position.floored()
  con('give UhcA iron_pickaxe 1')
  con(`execute at UhcA run setblock ~1 ~ ~ iron_ore`); await sleep(2000)
  try {
    const pick = a.inventory.items().find(i => i.name === 'iron_pickaxe'); await a.equip(pick, 'hand')
    const ore = a.blockAt(p.offset(1, 0, 0)); await a.dig(ore, true); await sleep(1000)
    con('execute at UhcA run tp @e[type=item,distance=..8] UhcA'); await sleep(2500)
    check('cutclean gives ingot', count(a, 'iron_ingot') >= 1, `ingot=${count(a, 'iron_ingot')} raw=${count(a, 'raw_iron')} block=${ore.name}`)
  } catch (e) { console.log('SKIP dig:', e.message) }
  // disconnect and rejoin
  b.quit(); await sleep(3000); b = await connect('UhcB'); await sleep(3000)
  check('rejoin keeps event inventory', count(b, 'cooked_beef') === 8 && count(b, 'emerald') === 0)
  con('uhc skip'); await sleep(1500); con('uhc skip'); await sleep(1500)
  con('uhc status'); await sleep(1000)
  con('uhc skip'); await sleep(3000); con('uhc skip'); await sleep(1500)
  con('uhc status'); await sleep(1000)
  await sleep(5000)
  check('health scores sent', scores.some(p => p.scoreName === 'hp_tab' && p.itemName === 'UhcB' && p.value === 20))
  check('sidebar lines sent', scores.some(p => p.scoreName === 'uhc'))
  check('nobody died from skipping', !chats.UhcA.some(m => m.includes('☠')) && a.health > 0 && b.health > 0, `${a.health} ${b.health} ${a.entity.position}`)
  con('kill UhcB'); await sleep(4000)
  con('data get entity UhcB playerGameType'); con('data get entity UhcB Dimension'); await sleep(1500)
  check('loser told they spectate', chats.UhcB.some(m => m.includes('تشاهد')), b.game.gameMode)
  check('winner announced', chats.UhcA.some(m => m.includes('ملخص')))
  await sleep(18000)
  check('winner restored', count(a, 'diamond') === 5 && count(a, 'cooked_beef') === 0, `d=${count(a, 'diamond')}`)
  check('loser restored', count(b, 'emerald') === 7 && b.game.gameMode === 'survival', `e=${count(b, 'emerald')} ${b.game.gameMode}`)
  check('returned to origin', dist(a.entity.position, homeA) < 3)
  // team event: 2 v 1 with Timebomb on a small pre-generated world
  const c = await connect('UhcC'); await sleep(2000)
  const cfg = 'server/plugins/StarkUHC/config.yml'
  fs.writeFileSync(cfg, fs.readFileSync(cfg, 'utf8').replace(/team-size: 1/, 'team-size: 2').replace(/border-size: 2000/, 'border-size: 200').replace('- HASTEY_BOYS', '- TIMEBOMB\n- BACKPACK'))
  con('uhc reload'); await sleep(1000)
  { const n = heard('UhcA', 'تم فتح'); con('uhc open'); await until(() => heard('UhcA', 'تم فتح') > n) }
  con('uhc pregen'); await sleep(2000)
  check('pregen finishes', await until(() => { con('uhc status'); return fs.readFileSync('out/server.log', 'utf8').includes('العالم جاهز') }, 120000))
  a.chat('/uhc join'); await sleep(700); b.chat('/uhc join'); await sleep(700); c.chat('/uhc join'); await sleep(700)
  a.chat('/team invite UhcB'); await sleep(1000); b.chat('/team accept UhcA'); await sleep(1000)
  check('team formed', chats.UhcA.some(m => m.includes('انضم للفريق')))
  con('uhc start'); await until(() => count(a, 'cooked_beef') === 8 && count(c, 'cooked_beef') === 8); await sleep(1000)
  w = await menu(a, '/bp'); check('backpack opens', !!w); if (w) a.closeWindow(w)
  con('uhc skip'); await sleep(1200); con('uhc skip'); await sleep(1500)
  // open a clean platform so suffocation or falls cannot be mistaken for a hit
  con('execute at UhcA run fill ~-3 ~-1 ~-3 ~3 ~-1 ~3 stone'); con('execute at UhcA run fill ~-3 ~ ~-3 ~3 ~2 ~3 air'); await sleep(1000)
  const hit = async (victim, name) => {
    con(`execute at UhcA run tp ${name} ~1.5 ~ ~`); await sleep(3000)
    const before = victim.health
    con(`damage ${name} 4 minecraft:player_attack by UhcA`); await sleep(1500)
    return before - victim.health
  }
  const friendly = await hit(b, 'UhcB'); check('no friendly fire', friendly === 0, friendly)
  const enemy = await hit(c, 'UhcC'); check('enemy takes damage', enemy > 0, enemy)
  con('kill UhcC'); await sleep(2000)
  con('execute in minecraft:overworld run tp UhcC 0 150 0'); await sleep(1500)
  con('data get entity UhcC Dimension'); await sleep(1500)
  check('spectator cannot leave event world', /UhcC has the following entity data: "minecraft:uhc_/.test(fs.readFileSync('out/server.log', 'utf8')))
  const chest = c.findBlock ? a.findBlock({ matching: bl => bl.name === 'chest', maxDistance: 12 }) : null
  check('timebomb chest', !!chest)
  check('kill credited', chats.UhcB.some(m => m.includes('على يد')))
  check('team wins', chats.UhcB.some(m => m.includes('الفائز') || m.includes('UhcA, UhcB')))
  await sleep(20000)
  check('team event restored', count(a, 'diamond') === 5 && count(b, 'emerald') === 7)
  // last event, ended by a server stop
  { const n = heard('UhcA', 'تم فتح'); con('uhc open'); await until(() => heard('UhcA', 'تم فتح') > n) }
  a.chat('/uhc join'); await sleep(500); b.chat('/uhc join'); await sleep(1500)
  c.quit(); fs.writeFileSync(cfg, fs.readFileSync(cfg, 'utf8').replace(/team-size: 2/, 'team-size: 1')); con('uhc reload'); await sleep(500)
  w = await menu(a, '/uhc panel')
  if (w) { await a.clickWindow(32, 0, 0).catch(() => {}); await sleep(1500); check('scenario menu', !!a.currentWindow); if (a.currentWindow) { await a.clickWindow(11, 0, 0).catch(() => {}); await sleep(1000); a.closeWindow(a.currentWindow) } }
  con('uhc start'); await until(() => count(a, 'cooked_beef') === 8); await sleep(2000)
  check('second start', count(a, 'cooked_beef') === 8 && count(a, 'diamond') === 0, `beef=${count(a, 'cooked_beef')} d=${count(a, 'diamond')}`)
  const lost = []
  a.on('end', () => lost.push('a'))
  con('stop'); await sleep(8000)
  b = null
  console.log('FAILS ' + fails)
  process.exit(0)
}
main().catch(e => { console.log('FAIL crash', e.stack); con('stop'); setTimeout(() => process.exit(0), 5000) })
