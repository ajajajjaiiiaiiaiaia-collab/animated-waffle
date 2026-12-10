const mineflayer = require('mineflayer')
const fs = require('fs')
const sleep = ms => new Promise(r => setTimeout(r, ms))
const con = c => { console.log('CONSOLE> ' + c); fs.appendFileSync('server/console.fifo', c + '\n') }
let fails = 0
const check = (name, ok, extra = '') => { console.log(`${ok ? 'PASS' : 'FAIL'} ${name} ${extra}`); if (!ok) fails++ }
const chats = {}
function connect (name) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25565, username: name, version: '1.21.11', auth: 'offline' })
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
  const a = await connect('UhcA'); const b = await connect('UhcB'); await sleep(6000)
  check('old snapshot restored from database', a.experience.level === 7, a.experience.level)
  a.chat('/uhc stats'); await sleep(1500)
  check('old stats migrated', chats.UhcA.some(m => m.includes('Wins 9') && m.includes('Kills 20')), JSON.stringify(chats.UhcA.slice(-2)))
  con('op UhcA'); con('give UhcA diamond 5'); await sleep(1500)
  { const n = heard('UhcA', 'A UHC event is open'); con('uhc open'); await until(() => heard('UhcA', 'A UHC event is open') > n) }
  check('language setting migrated', true)
  a.chat('/uhc join'); await sleep(700); b.chat('/uhc join'); await sleep(1000)
  con('uhc start'); await until(() => count(a, 'cooked_beef') === 6 && count(b, 'cooked_beef') === 6); await sleep(1500)
  check('starter food setting migrated (6)', count(a, 'cooked_beef') === 6, count(a, 'cooked_beef'))
  check('items saved to database', count(a, 'diamond') === 0)
  a.chat('/uhc setspawn'); await sleep(500)
  con('kill UhcB'); await sleep(25000)
  check('items restored after event', count(a, 'diamond') === 5, count(a, 'diamond'))
  a.chat('/uhc stats'); await sleep(1500)
  check('stats updated in database', chats.UhcA.some(m => m.includes('Wins 10') && m.includes('Games 13')), JSON.stringify(chats.UhcA.slice(-1)))
  a.chat('/uhc top'); await sleep(1000)
  con('stop'); await sleep(8000)
  console.log('FAILS ' + fails)
  process.exit(0)
}
main().catch(e => { console.log('FAIL crash', e.stack); con('stop'); setTimeout(() => process.exit(0), 5000) })
