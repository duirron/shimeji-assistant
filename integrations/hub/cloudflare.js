// Cloudflare in front of the hub: the visitor's real address, and the Turnstile check ("não sou robô")
// on the panel's sign in.
//
// Behind Cloudflare every request seems to come from a few Cloudflare addresses: the blocks for wrong
// passwords would then lock everybody out together. Cloudflare tells the real address in
// CF-Connecting-IP, but anybody can write that header: it is believed only when the request really
// comes from Cloudflare (its published addresses), or always with CLOUDFLARE_TUNEL=sim, when the hub
// can only be reached through a Cloudflare Tunnel.
//
// Environment:
//   CLOUDFLARE_TUNEL     "sim" when the only way in is the tunnel
//   TURNSTILE_SITE       Turnstile site key (Cloudflare > Turnstile); empty: no check
//   TURNSTILE_SEGREDO    its secret key

const net = require('node:net');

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

const TUNNEL = /^(sim|s|true|1|yes)$/i.test(process.env.CLOUDFLARE_TUNEL || '');
const SITE = (process.env.TURNSTILE_SITE || '').trim();
const SECRET = (process.env.TURNSTILE_SEGREDO || '').trim();

function fromCloudflare(address) {
  const plain = String(address || '').replace(/^::ffff:(?=\d+\.)/i, '');
  const kind = net.isIP(plain);
  return kind !== 0 && cloudflare.check(plain, kind === 6 ? 'ipv6' : 'ipv4');
}

/** Middleware: from here on req.ip is the visitor's own address. */
exports.realAddress = (req, _res, next) => {
  const seen = req.ip; // what the proxy before the hub saw (trust proxy)
  const told = String(req.get('cf-connecting-ip') || '').trim();
  if (net.isIP(told) && (TUNNEL || fromCloudflare(seen))) {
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
