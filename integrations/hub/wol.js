// Wake-on-LAN sender. Runs with the server's own network (network_mode: host), because the
// "magic packet" is a broadcast on the home network, which containers cannot send.
// Only the hub calls it, with the same token.
//
// Environment: TOKEN (or the token file the hub makes in DATA_DIR, default /data),
//              WOL_PORT (default 3009), WOL_BIND (default 0.0.0.0),
//              WOL_BROADCAST (default 255.255.255.255)

const crypto = require('node:crypto');

for (const [key, value] of Object.entries(process.env)) {
  if (value === 'null' || value === 'undefined') process.env[key] = '';
}
const dgram = require('node:dgram');
const fs = require('node:fs');
const http = require('node:http');
const path = require('node:path');

const PORT = Number(process.env.WOL_PORT || 3009);
const BIND = process.env.WOL_BIND || '0.0.0.0';
const BROADCAST = process.env.WOL_BROADCAST || '255.255.255.255';
const TOKEN_FILE = path.join(process.env.DATA_DIR || '/data', 'token');

/** The token from TOKEN, or from the file the hub writes on its first start. */
function token() {
  const given = (process.env.TOKEN || '').trim();
  if (given) return given;
  try {
    return fs.readFileSync(TOKEN_FILE, 'utf8').trim();
  } catch {
    return '';
  }
}

function sameToken(given) {
  const expected = token();
  if (expected.length < 16) return false;
  const a = Buffer.from(given || '');
  const b = Buffer.from(expected);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

/** 6 bytes of 0xFF, then the MAC address 16 times. */
function magicPacket(mac) {
  const hex = mac.replace(/[^0-9a-f]/gi, '');
  if (hex.length !== 12) throw new Error(`Bad MAC address: ${mac}`);
  const address = Buffer.from(hex, 'hex');
  const packet = Buffer.alloc(102, 0xff);
  for (let i = 0; i < 16; i++) address.copy(packet, 6 + i * 6);
  return packet;
}

function send(mac) {
  return new Promise((resolve, reject) => {
    const packet = magicPacket(mac);
    const socket = dgram.createSocket('udp4');
    socket.once('error', reject);
    socket.bind(() => {
      socket.setBroadcast(true);
      // Ports 9 and 7 are the usual ones; sent three times, UDP can get lost
      let pending = 6;
      for (let i = 0; i < 3; i++) {
        for (const port of [9, 7]) {
          socket.send(packet, port, BROADCAST, (error) => {
            if (error) reject(error);
            if (--pending === 0) {
              socket.close();
              resolve();
            }
          });
        }
      }
    });
  });
}

http.createServer((req, res) => {
  const reply = (status, body) => {
    res.writeHead(status, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify(body));
  };
  // For the container's health check; says nothing about the computers
  if (req.method === 'GET' && req.url === '/health') return reply(200, { ok: true });
  if (req.method !== 'POST' || req.url !== '/wake') return reply(404, { ok: false });
  const header = req.headers.authorization || '';
  if (!header.startsWith('Bearer ') || !sameToken(header.slice(7).trim())) return reply(401, { ok: false });
  let body = '';
  req.on('data', (chunk) => {
    body += chunk;
    if (body.length > 1024) req.destroy();
  });
  req.on('end', async () => {
    try {
      const { mac } = JSON.parse(body || '{}');
      await send(String(mac || ''));
      console.log(`Magic packet sent to ${mac}`);
      reply(200, { ok: true });
    } catch (error) {
      console.error(error.message);
      reply(400, { ok: false, error: error.message });
    }
  });
}).listen(PORT, BIND, () => console.log(`Wake-on-LAN service on ${BIND}:${PORT}, broadcast ${BROADCAST}`));
