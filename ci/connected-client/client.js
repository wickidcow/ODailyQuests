'use strict'

const readline = require('node:readline')
const protocol = require('minecraft-protocol')
const mcData = require('minecraft-data')('1.21.11')
const port = Number(process.argv[2])
const username = process.argv[3] || 'ODQCrateProbe'
if (!['ODQCrateProbe', 'ODQRegionA', 'ODQRegionB', 'ODQEcoProbe'].includes(username) &&
    !/^ODQLoad0[0-9]$/.test(username)) throw new Error('Unapproved fixture player')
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
const regionClient = username === 'ODQRegionA' || username === 'ODQRegionB' ||
  /^ODQLoad0[0-9]$/.test(username)
let openWindowId = null
let openWindowState = null
let windowsOpened = 0
let guiClickSent = false
let digSent = false
let craftClicks = 0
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
  const click = slot => {
    if (openWindowId === null || !Number.isInteger(openWindowState)) {
      throw new Error('Cannot click before inventory state is synchronized')
    }
    client.write('window_click', {
      windowId: openWindowId,
      stateId: openWindowState,
      slot,
      mouseButton: 0,
      mode: 0,
      changedSlots: [],
      cursorItem: null
    })
    console.log('ODQ_WIRE_GUI_CLICK ' + username + ' slot=' + slot
      + ' count=' + windowsOpened)
  }
  client.on('open_window', packet => {
    // The same player subsequently opens claim/reroll menus.
    openWindowId = packet.windowId
    openWindowState = null
    windowsOpened++
    console.log('ODQ_WIRE_GUI_OPEN ' + username + ' window=' + openWindowId
      + ' count=' + windowsOpened)
  })
  client.on('window_items', packet => {
    if (openWindowId === null || packet.windowId !== openWindowId) return
    if (!Number.isInteger(packet.stateId)) throw new Error('Missing container state ID')
    openWindowState = packet.stateId
    console.log('ODQ_WIRE_GUI_READY ' + username + ' count=' + windowsOpened)
    if (!guiClickSent) {
      guiClickSent = true
      click(36)
    }
  })
  client.on('set_slot', packet => {
    if (packet.windowId === openWindowId && Number.isInteger(packet.stateId)) {
      openWindowState = packet.stateId
    }
  })
  client.on('close_window', packet => {
    if (openWindowId === packet.windowId) {
      openWindowId = null
      openWindowState = null
    }
  })
  // The controller calls this only after the corresponding server-side fixture
  // has opened its menu, and the client received the matching window_items.
  client.odqClick = click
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
  if (regionClient && line === 'craft') {
    try {
      if (++craftClicks > 2) throw new Error('Unexpected third craft attempt')
      client.odqClick(0)
      console.log('ODQ_WIRE_CRAFT_CLICK ' + username + ' attempt=' + craftClicks
        + ' count=' + windowsOpened + ' mode=SURVIVAL')
    } catch (error) {
      failed = true
      console.error('ODQ_WIRE_FAIL craft', String(error))
      client.end('Invalid CI survival-crafting click')
    }
    return
  }
  if (regionClient && /^click (10|11)$/.test(line)) {
    try {
      client.odqClick(Number(line.split(' ')[1]))
    } catch (error) {
      failed = true
      console.error('ODQ_WIRE_FAIL click', String(error))
      client.end('Invalid CI menu click')
    }
    return
  }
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
