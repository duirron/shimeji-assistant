// Who may try to open the panel. 3 errors (password or code) and the address waits 30 minutes;
// 3 more and it is blocked until somebody frees it, in the panel (from another address) or with
// PAINEL_ZERAR. A right sign in forgets the errors. The blocks survive a restart.

const fs = require('node:fs');
const net = require('node:net');
const path = require('node:path');

const ERRORS = 3;
const WAIT_MS = 30 * 60 * 1000;
const FORGET_MS = 7 * 24 * 60 * 60 * 1000;
const MAX_ADDRESSES = 10000;

/** One home has a whole IPv6 /64: blocking a single address of it would be useless. */
function normalize(address) {
  const text = String(address || 'unknown').replace(/^::ffff:(?=\d+\.)/i, '').split('%')[0];
  if (!net.isIPv6(text)) return text;
  const [head, tail] = text.split('::');
  const left = head ? head.split(':') : [];
  const right = tail ? tail.split(':') : [];
  const groups = tail === undefined ? left : [...left, ...Array(Math.max(0, 8 - left.length - right.length)).fill('0'), ...right];
  return `${groups.slice(0, 4).map((g) => (parseInt(g, 16) || 0).toString(16)).join(':')}::/64`;
}

/** An address of the proxy or of the home network stands for everybody: never blocked for good. */
const isShared = (address) => address === 'unknown' || /^(127\.|10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|f[cd]|fe80|0:0:0:0)/i.test(address);

exports.create = (dataDir, { warn = () => {}, now = Date.now } = {}) => {
  const file = path.join(dataDir, 'bloqueios.json');
  /** address -> { erros, rodada, ate, bloqueado, ultimo } */
  let list = new Map();
  try {
    list = new Map(Object.entries(JSON.parse(fs.readFileSync(file, 'utf8'))));
  } catch { /* nobody yet */ }

  function save() {
    try {
      fs.writeFileSync(`${file}.parte`, JSON.stringify(Object.fromEntries(list)), { mode: 0o600 });
      fs.renameSync(`${file}.parte`, file);
    } catch (error) {
      console.error(`Could not save the blocked addresses: ${error.message}`);
    }
  }

  function forgetOld() {
    for (const [address, entry] of list) if (!entry.bloqueado && now() - entry.ultimo > FORGET_MS) list.delete(address);
    for (const [address, entry] of list) {
      if (list.size <= MAX_ADDRESSES) break;
      if (!entry.bloqueado) list.delete(address);
    }
  }

  /** Why this address may not try now, or ''. */
  function refused(raw) {
    const entry = list.get(normalize(raw));
    if (!entry) return '';
    if (entry.bloqueado) return 'Este endereço foi bloqueado por excesso de erros. Para liberar, entre no painel por outra rede.';
    if (entry.ate > now()) {
      const minutes = Math.ceil((entry.ate - now()) / 60000);
      return `Muitos erros. Espere ${minutes} ${minutes === 1 ? 'minuto' : 'minutos'}. Mais ${ERRORS} erros depois disso bloqueiam este endereço de vez.`;
    }
    return '';
  }

  /** @returns what to say to whoever got it wrong */
  function failed(raw) {
    forgetOld();
    const address = normalize(raw);
    const entry = list.get(address) || { erros: 0, rodada: 0, ate: 0, bloqueado: false, ultimo: 0 };
    entry.erros++;
    entry.ultimo = now();
    if (entry.erros >= ERRORS) {
      entry.erros = 0;
      if (entry.rodada >= 1 && !isShared(address)) {
        entry.bloqueado = true;
        warn('Bloqueei um endereço no painel.', `${address} errou a senha ou o código 6 vezes. Se foi você, libere no painel por outra rede.`);
      } else {
        entry.ate = now() + WAIT_MS;
        entry.rodada++;
        warn('Alguém errou a senha do painel 3 vezes.', `Endereço ${address}. Ele vai esperar 30 minutos.`);
      }
    }
    list.set(address, entry);
    save();
    return refused(address) || `Senha ou código errado. ${ERRORS - entry.erros === 1 ? 'Falta 1 tentativa' : `Faltam ${ERRORS - entry.erros} tentativas`}.`;
  }

  return {
    refused,
    failed,
    succeeded(raw) {
      if (list.delete(normalize(raw))) save();
    },
    free(address) {
      const found = list.delete(String(address));
      if (found) save();
      return found;
    },
    freeAll() {
      list.clear();
      save();
    },
    /** For the Aizens: who got it wrong lately (whoever got in afterwards is not here). */
    summary() {
      const wrong = [...list].filter(([, e]) => now() - e.ultimo < FORGET_MS).sort((a, b) => b[1].ultimo - a[1].ultimo);
      const blocked = [...list.values()].filter((e) => e.bloqueado).length;
      const end = blocked ? ` ${blocked === 1 ? '1 endereço está bloqueado' : `${blocked} endereços estão bloqueados`}.` : '';
      if (!wrong.length) return `Ninguém errou a senha do painel nos últimos 7 dias.${end}`;
      const minutes = Math.round((now() - wrong[0][1].ultimo) / 60000); // no date: each computer may be in another time zone
      const some = (n, one, many) => `há ${n} ${n === 1 ? one : many}`;
      const when = minutes < 1 ? 'agora há pouco' : minutes < 60 ? some(minutes, 'minuto', 'minutos')
        : minutes < 48 * 60 ? some(Math.round(minutes / 60), 'hora', 'horas') : some(Math.round(minutes / 1440), 'dia', 'dias');
      const who = wrong.length === 1 ? 'Sim: 1 endereço errou' : `Sim: ${wrong.length} endereços erraram`;
      return `${who} a senha do painel nos últimos 7 dias. O mais recente foi ${wrong[0][0]}, ${when}.${end}`;
    },
    list: () => [...list].filter(([, e]) => e.bloqueado || e.ate > now()).map(([endereco, e]) => ({ endereco, ate: e.bloqueado ? 0 : e.ate, ultimo: e.ultimo })),
  };
};
exports.normalize = normalize;
