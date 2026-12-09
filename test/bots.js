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
  const a = await connect('UhcA'); const b = await connect('UhcB'); const c = await connect('UhcC'); await sleep(3000)
  const bars = []; const boss = []; const lines = []
  a._client.on('action_bar', p => bars.push(JSON.stringify(p)))
  a._client.on('boss_bar', p => boss.push(p))
  a._client.on('scoreboard_score', p => { if (p.scoreName === 'uhc') lines.push(JSON.stringify(p)) })
  const cfg = 'server/plugins/StarkUHC/config.yml'
  fs.writeFileSync(cfg, fs.readFileSync(cfg, 'utf8').replace(/team-size: 1/, 'team-size: 2').replace(/border-size: 2000/, 'border-size: 400'))
  con('uhc reload'); await sleep(1000)
  { const n = heard('UhcA', 'تم فتح'); con('uhc open'); await until(() => heard('UhcA', 'تم فتح') > n) }
  a.chat('/uhc join'); await sleep(700); b.chat('/uhc join'); await sleep(700); c.chat('/uhc join'); await sleep(700)
  a.chat('/team invite UhcB'); await sleep(1000); b.chat('/team accept UhcA'); await sleep(1000)
  con('uhc start'); await until(() => count(a, 'cooked_beef') === 8 && count(c, 'cooked_beef') === 8); await sleep(4000)
  console.log('actionbar:', bars.slice(-1)[0])
  check('timer above hotbar with gauge', bars.slice(-3).some(m => m.includes('■')))
  check('no boss bar', boss.length === 0, boss.length)
  const mate = lines.filter(l => l.includes('UhcB'))
  check('sidebar lines still sent', lines.length > 0)
  check('no teammate health in sidebar', mate.length === 0, mate.slice(0, 1).join(''))
  fs.writeFileSync(cfg, fs.readFileSync(cfg, 'utf8').replace('timer-position: actionbar', 'timer-position: both'))
  con('uhc reload'); await sleep(4000)
  check('both shows boss bar too', boss.length > 0)
  con('uhc stop'); await sleep(3000)
  const n = bars.length; await sleep(4000)
  check('timer stops after event', bars.length === n)
  con('stop'); await sleep(8000)
  console.log('FAILS ' + fails)
  process.exit(0)
}
main().catch(e => { console.log('FAIL crash', e.stack); con('stop'); setTimeout(() => process.exit(0), 5000) })
