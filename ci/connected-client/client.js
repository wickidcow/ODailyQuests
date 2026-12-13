'use strict'

const readline = require('node:readline')
const protocol = require('minecraft-protocol')
const mcData = require('minecraft-data')('1.21.11')
const port = Number(process.argv[2])
const username = process.argv[3] || 'ODQCrateProbe'
if (!['ODQCrateProbe', 'ODQRegionA', 'ODQRegionB'].includes(username)) throw new Error('Unapproved fixture player')
if (!Number.isInteger(port) || port < 1 || port > 65535 ||
    require('minecraft-protocol/package.json').version !== '1.68.0' ||
    mcData.version.minecraftVersion !== '1.21.11') throw new Error('Invalid pinned wire client')
const client = protocol.createClient({
  host: '127.0.0.1', port, username, version: '1.21.11',
  auth: 'offline', disableChatSigning: true,
  clientSettings: { viewDistance: 2, enableServerListing: false }
})
let closing = false
let failed = false
const regionClient = username === 'ODQRegionA' || username === 'ODQRegionB'
let openWindowId = null
let guiClickSent = false
let digSent = false
let worldReady = false
let tickTimer = null
const input = readline.createInterface({ input: process.stdin })
client.on('login', () => console.log('ODQ_WIRE_LOGIN 1.21.11' + (username === 'ODQCrateProbe' ? '' : ' ' + username)))
client.on('position', packet => {
  client.write('teleport_confirm', { teleportId: packet.teleportId })
  if (regionClient && !worldReady) {
    worldReady = true
    // Vanilla clients signal when their loading screen has finished, then
    // delimit player ticks. A bare protocol client can open GUIs but may have
    // block actions ignored before the player has started simulating.
    client.write('player_loaded', {})
    tickTimer = setInterval(() => {
      if (!closing && !failed) client.write('tick_end', {})
    }, 50)
    tickTimer.unref()
    console.log('ODQ_WIRE_READY ' + username + ' loaded=true')
  }
})
// Real network click, not a Bukkit-synthesized InventoryClickEvent.
// The CI-only server probe opens the default /dquests menu with Close at slot 36.
if (regionClient) {
  client.on('open_window', packet => {
    if (openWindowId !== null) return
    openWindowId = packet.windowId
    console.log('ODQ_WIRE_GUI_OPEN ' + username + ' window=' + openWindowId)
  })
  client.on('window_items', packet => {
    if (guiClickSent || openWindowId === null || packet.windowId !== openWindowId) return
    if (!Number.isInteger(packet.stateId)) throw new Error('Missing container state ID')
    guiClickSent = true
    client.write('window_click', {
      windowId: openWindowId,
      stateId: packet.stateId,
      slot: 36,
      mouseButton: 0,
      mode: 0,
      changedSlots: [],
      cursorItem: null
    })
    console.log('ODQ_WIRE_GUI_CLICK ' + username + ' slot=36')
  })
}
client.on('error', error => { failed = true; console.error('ODQ_WIRE_FAIL', String(error)) })
client.on('kick_disconnect', packet => { failed = true; console.error('ODQ_WIRE_FAIL kick', JSON.stringify(packet)) })
client.on('end', reason => {
  if (tickTimer) clearInterval(tickTimer)
  if (!closing) { failed = true; console.error('ODQ_WIRE_FAIL unexpected end', String(reason)) }
  else console.log('ODQ_WIRE_QUIT' + (username === 'ODQCrateProbe' ? '' : ' ' + username))
  input.close()
  process.exit(failed ? 1 : 0)
})
input.on('line', line => {
  if (regionClient && !digSent && /^dig -?\d+ -?\d+ -?\d+$/.test(line)) {
    const [x, y, z] = line.split(' ').slice(1).map(Number)
    if (!Number.isSafeInteger(x) || !Number.isSafeInteger(y) || !Number.isSafeInteger(z) ||
        Math.abs(x) > 100000 || y < -64 || y > 319 || Math.abs(z) > 100000) {
      failed = true
      client.end('Invalid isolated mine coordinates')
      return
    }
    digSent = true
    // Creative-mode block break is triggered by START_DIGGING alone.
    client.write('block_dig', { status: 0, location: { x, y, z }, face: 1, sequence: 1 })
    console.log('ODQ_WIRE_MINE ' + username + ' ' + x + ' ' + y + ' ' + z)
    return
  }
  if (line !== 'quit' || closing) { failed = true; client.end('Invalid fixture command'); return }
  closing = true
  client.end('Disposable crate fixture complete')
})
input.on('close', () => { if (!closing) { failed = true; client.end('Controller closed') } })
