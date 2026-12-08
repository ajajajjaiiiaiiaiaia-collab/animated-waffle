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
  const a = await connect('UhcA'); let b = await connect('UhcB'); await sleep(3000)
  con('op UhcA'); con('give UhcA diamond 5'); con('give UhcB emerald 7'); await sleep(1500)
  con('execute at UhcA run tp UhcA ~40 120 ~40'); con('execute at UhcA run fill ~-4 119 ~-4 ~4 119 ~4 stone'); con('execute at UhcA run fill ~-4 120 ~-4 ~4 124 ~4 air'); await sleep(3000)
  const S = a.entity.position.clone()
  a.chat('/uhc setspawn'); await sleep(1500)
  check('spawn saved', chats.UhcA.some(m => m.includes('تم تحديد السبون')), S.toString())
  const away = async () => { con('effect give @a minecraft:resistance 600 4 true'); con('tp UhcA 300 150 300'); con('tp UhcB 320 150 320'); await sleep(2500) }
  const at = bot => dist(bot.entity.position, S) < 3
  await away()
  { const n = heard('UhcA', 'تم فتح'); con('uhc open'); await until(() => heard('UhcA', 'تم فتح') > n) }
  a.chat('/uhc join'); await sleep(1000); b.chat('/uhc join'); await sleep(2500)
  check('join teleports to spawn', at(a) && at(b), `${a.entity.position} ${b.entity.position}`)
  con('uhc start'); await until(() => count(a, 'cooked_beef') === 8 && count(b, 'cooked_beef') === 8); await sleep(2000)
  const inGame = a.entity.position.clone()
  a.chat('/uhc spawn'); await sleep(2000)
  check('no /uhc spawn while fighting', dist(a.entity.position, inGame) < 3 && count(a, 'cooked_beef') === 8)
  con('kill UhcB'); await sleep(25000)
  check('event end returns to spawn', at(a) && at(b), `${a.entity.position} ${b.entity.position}`)
  check('items restored', count(a, 'diamond') === 5 && count(b, 'emerald') === 7, `d=${count(a, 'diamond')} e=${count(b, 'emerald')}`)
  await away(); a.chat('/uhc spawn'); await sleep(2000)
  check('/uhc spawn works after', at(a))
  await away(); b.quit(); await sleep(2000); b = await connect('UhcB'); await sleep(3000)
  check('server join does not move by default', !at(b), b.entity.position.toString())
  const cfg = 'server/plugins/StarkUHC/config.yml'
  fs.writeFileSync(cfg, fs.readFileSync(cfg, 'utf8').replace('spawn-on-server-join: false', 'spawn-on-server-join: true'))
  con('uhc reload'); await sleep(1000); b.quit(); await sleep(2000); b = await connect('UhcB'); await sleep(4000)
  check('server join option moves to spawn', at(b), b.entity.position.toString())
  con('stop'); await sleep(8000)
  console.log('FAILS ' + fails)
  process.exit(0)
}
main().catch(e => { console.log('FAIL crash', e.stack); con('stop'); setTimeout(() => process.exit(0), 5000) })
