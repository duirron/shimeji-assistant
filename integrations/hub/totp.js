// The second step of the panel's sign in: the 6 digits of an authenticator app (Google
// Authenticator, Microsoft Authenticator, Aegis, 1Password...). RFC 6238: SHA-1, 30 seconds.
// Each code works once. 8 spare codes, each for one use, for when the phone is lost.

const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');

const ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
const STEP_MS = 30 * 1000;

function base32(bytes) {
  let bits = '';
  for (const byte of bytes) bits += byte.toString(2).padStart(8, '0');
  return bits.match(/.{1,5}/g).map((five) => ALPHABET[parseInt(five.padEnd(5, '0'), 2)]).join('');
}

function unbase32(text) {
  const bits = [...text].map((c) => ALPHABET.indexOf(c).toString(2).padStart(5, '0')).join('');
  return Buffer.from(bits.match(/.{8}/g).map((eight) => parseInt(eight, 2)));
}

function codeAt(secret, step) {
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(step));
  const mac = crypto.createHmac('sha1', unbase32(secret)).update(counter).digest();
  const at = mac[19] & 15;
  return String((mac.readUInt32BE(at) & 0x7fffffff) % 1000000).padStart(6, '0');
}

const hash = (text) => crypto.createHash('sha256').update(text).digest('hex');
const same = (a, b) => a.length === b.length && crypto.timingSafeEqual(Buffer.from(a), Buffer.from(b));

/** The step of the code (one before or after is fine: clocks differ), or -1. Never at or before "after". */
function match(secret, code, after, now) {
  const current = Math.floor(now / STEP_MS);
  for (const step of [current, current - 1, current + 1]) {
    if (step > after && same(codeAt(secret, step), code)) return step;
  }
  return -1;
}

exports.codeAt = codeAt;
exports.STEP_MS = STEP_MS;

exports.create = (dataDir, { now = Date.now } = {}) => {
  const file = path.join(dataDir, 'painel-2fa.json');
  /** { segredo, ultimo, reservas: [hash] } once it is on */
  let state = null;
  if (fs.existsSync(file)) {
    // A file that cannot be read stops the hub: going on would open the panel with the password only
    state = JSON.parse(fs.readFileSync(file, 'utf8'));
    if (!state.segredo) throw new Error(`${file} is damaged`);
  }

  function save() {
    try {
      fs.writeFileSync(`${file}.parte`, JSON.stringify(state), { mode: 0o600 });
      fs.renameSync(`${file}.parte`, file);
    } catch (error) {
      console.error(`Could not save the 2-step settings: ${error.message}`); // a full disk does not stop the hub
    }
  }

  return {
    isOn: () => Boolean(state),
    newSecret: () => base32(crypto.randomBytes(20)),
    address: (secret, host) => `otpauth://totp/${encodeURIComponent(`Aizen:${host}`)}?secret=${secret}&issuer=Aizen&algorithm=SHA1&digits=6&period=30`,

    /** Switches it on if the phone shows the right code. @returns the spare codes, or null */
    turnOn(secret, code) {
      if (state) return null;
      const step = match(secret, String(code).replace(/\D/g, ''), -1, now());
      if (step < 0) return null;
      const spare = Array.from({ length: 8 }, () => base32(crypto.randomBytes(10)).slice(0, 12).toLowerCase().match(/.{4}/g).join('-'));
      state = { segredo: secret, ultimo: step, reservas: spare.map((one) => hash(one.replace(/-/g, ''))) };
      save();
      return spare;
    },

    /** The 6 digits of now, or a spare code (used up). */
    check(given) {
      if (!state) return false;
      const text = String(given || '').toLowerCase().replace(/[\s-]/g, '');
      if (/^\d{6}$/.test(text)) {
        const step = match(state.segredo, text, state.ultimo, now());
        if (step < 0) return false;
        state.ultimo = step;
        save();
        return true;
      }
      const index = text.length === 12 ? state.reservas.indexOf(hash(text)) : -1;
      if (index < 0) return false;
      state.reservas.splice(index, 1);
      save();
      return true;
    },

    turnOff() {
      state = null;
      fs.rmSync(file, { force: true });
    },

    spareLeft: () => (state ? state.reservas.length : 0),
  };
};
