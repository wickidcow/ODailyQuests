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
const input = readline.createInterface({ input: process.stdin })
client.on('login', () => console.log('ODQ_WIRE_LOGIN 1.21.11' + (username === 'ODQCrateProbe' ? '' : ' ' + username)))
client.on('position', packet => client.write('teleport_confirm', { teleportId: packet.teleportId }))
client.on('error', error => { failed = true; console.error('ODQ_WIRE_FAIL', String(error)) })
client.on('kick_disconnect', packet => { failed = true; console.error('ODQ_WIRE_FAIL kick', JSON.stringify(packet)) })
client.on('end', reason => {
  if (!closing) { failed = true; console.error('ODQ_WIRE_FAIL unexpected end', String(reason)) }
  else console.log('ODQ_WIRE_QUIT' + (username === 'ODQCrateProbe' ? '' : ' ' + username))
  input.close()
  process.exit(failed ? 1 : 0)
})
input.on('line', line => {
  if (line !== 'quit' || closing) { failed = true; client.end('Invalid fixture command'); return }
  closing = true
  client.end('Disposable crate fixture complete')
})
input.on('close', () => { if (!closing) { failed = true; client.end('Controller closed') } })
