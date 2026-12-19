// Cloudflare in front of the hub: the visitor's real address, and the Turnstile check ("não sou robô")
// on the panel's sign in.
//
// Behind Cloudflare every request seems to come from a few Cloudflare addresses: the blocks for wrong
// passwords would then lock everybody out together. Cloudflare tells the real address in
// CF-Connecting-IP, but anybody can write that header: it is believed only when the request really
// comes from Cloudflare (its published addresses) or from the tunnel's own cloudflared.
//
// Environment:
//   CLOUDFLARE_TUNEL     the name of the cloudflared container that sends the tunnel straight to the hub
//                        (port 3000): only connections coming from it are believed. "sim" believes any
//                        connection: only when the tunnel is the one way in
//   TURNSTILE_SITE       Turnstile site key (Cloudflare > Turnstile); empty: no check
//   TURNSTILE_SEGREDO    its secret key

const net = require('node:net');
const dns = require('node:dns');

// https://www.cloudflare.com/ips/
const RANGES = [
  '173.245.48.0/20', '103.21.244.0/22', '103.22.200.0/22', '103.31.4.0/22', '141.101.64.0/18', '108.162.192.0/18',
  '190.93.240.0/20', '188.114.96.0/20', '197.234.240.0/22', '198.41.128.0/17', '162.158.0.0/15', '104.16.0.0/13',
  '104.24.0.0/14', '172.64.0.0/13', '131.0.72.0/22',
  '2400:cb00::/32', '2606:4700::/32', '2803:f800::/32', '2405:b500::/32', '2405:8100::/32', '2a06:98c0::/29', '2c0f:f248::/32',
];
const cloudflare = new net.BlockList();
for (const range of RANGES) {
  const [address, bits] = range.split('/');
  cloudflare.addSubnet(address, Number(bits), net.isIPv6(address) ? 'ipv6' : 'ipv4');
}

const TUNNEL_SETTING = (process.env.CLOUDFLARE_TUNEL || '').trim();
const TUNNEL_ANY = /^(sim|s|true|1|yes)$/i.test(TUNNEL_SETTING);
const TUNNEL_HOST = !TUNNEL_ANY && /^[a-z0-9][a-z0-9._-]{0,200}$/i.test(TUNNEL_SETTING) ? TUNNEL_SETTING : '';

// The addresses of the cloudflared container, looked up again every minute (it gets a new one when it restarts)
let tunnelAddresses = new Set();
let lookedUp = 0;
function lookUpTunnel(soon = false) {
  if (!TUNNEL_HOST || Date.now() - lookedUp < (soon ? 5_000 : 60_000)) return;
  lookedUp = Date.now();
  dns.lookup(TUNNEL_HOST, { all: true }, (error, found) => {
    if (error) {
      if (tunnelAddresses.size === 0) console.log(`CLOUDFLARE_TUNEL: ${TUNNEL_HOST} not found (${error.code})`);
      return;
    }
    tunnelAddresses = new Set(found.map((entry) => plainAddress(entry.address)));
  });
}
lookUpTunnel();

function plainAddress(address) {
  return String(address || '').replace(/^::ffff:(?=\d+\.)/i, '');
}

/** Whether this connection was opened by the tunnel's cloudflared itself (not what any header says). */
function fromTunnel(req) {
  if (TUNNEL_ANY) return true;
  if (!TUNNEL_HOST) return false;
  const peer = plainAddress(req.socket?.remoteAddress);
  if (tunnelAddresses.has(peer)) {
    lookUpTunnel();
    return true;
  }
  // cloudflared restarted with a new address? Look again soon (this request still counts as its own address)
  lookUpTunnel(true);
  return false;
}
const SITE = (process.env.TURNSTILE_SITE || '').trim();
const SECRET = (process.env.TURNSTILE_SEGREDO || '').trim();

function fromCloudflare(address) {
  const plain = plainAddress(address);
  const kind = net.isIP(plain);
  return kind !== 0 && cloudflare.check(plain, kind === 6 ? 'ipv6' : 'ipv4');
}

/** Middleware: from here on req.ip is the visitor's own address. */
exports.realAddress = (req, _res, next) => {
  const seen = req.ip; // what the proxy before the hub saw (trust proxy)
  const told = String(req.get('cf-connecting-ip') || '').trim();
  if (net.isIP(told) && (fromTunnel(req) || fromCloudflare(seen))) {
    Object.defineProperty(req, 'ip', { value: told, configurable: true });
  }
  next();
};

exports.turnstile = {
  on: Boolean(SITE && SECRET),
  site: SITE,
  /** Whether Cloudflare says this answer of the widget came from a person. */
  async passed(answer, address, host) {
    if (!this.on) return true;
    if (!answer || String(answer).length > 2048) return false;
    try {
      const response = await fetch('https://challenges.cloudflare.com/turnstile/v0/siteverify', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ secret: SECRET, response: String(answer), remoteip: address }),
        signal: AbortSignal.timeout(8000),
      });
      const result = await response.json();
      if (!result.success) console.log(`Turnstile refused: ${(result['error-codes'] || []).join(', ')}`);
      // A token made on another site with the same key does not open this panel
      if (result.success === true && host && result.hostname && result.hostname !== host) {
        console.log(`Turnstile token made for ${result.hostname}, not ${host}`);
        return false;
      }
      return result.success === true;
    } catch (error) {
      console.error(`Turnstile could not be checked: ${error.message}`);
      return false; // without the check nobody passes: never open by mistake
    }
  },
};
