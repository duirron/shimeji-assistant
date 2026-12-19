// Aizen hub: the part of the assistant that lives on your server (Coolify).
//
// Every Shimeji-ee connects to it by itself (HTTPS, only outgoing, like a browser): nothing
// to install or open on the computers. Through the hub the Aizens talk to each other
// ("manda mensagem pro pedro", "abre o acesso remoto em casa"), and the hub also:
//  - watches Coolify deployments: "Começou o build do X", "Subiu o build do X!", "falhou";
//  - wakes computers that are off (Wake-on-LAN, through the wol service next to it; each
//    Shimeji tells the hub its network card's MAC, so there is nothing to set up);
//  - tells how the server is doing;
//  - is the endpoint of an Alexa skill.
//
// How the computers get their commands: each one keeps asking GET /poll (long polling,
// the request waits up to 25 s for something to do), runs what comes and answers POST /reply.
//
// Environment:
//   SENHA          the password typed in the Aizens to join. Empty: one is made on the
//                  first start, saved in /data and shown in the log.
//   PAINEL_ZERAR   locked out of the panel? "ips" frees every blocked address, "2fa" asks for a new
//                  phone. Acts once for each different value ("2fa", "2fa de novo"...).
//   TOKEN          internal secret between the hub and the wol service (default: made in /data)
//   PAINEL_SENHA   password of the web panel (/painel) where the Aizens are listed and can be
//                  deactivated or removed. Empty: one is made, saved in /data and shown in the log.
//   NOTIFY_PEERS   computers that hear about builds, "trabalho,casa" (default: all)
//   COOLIFY_URL    for example http://host.docker.internal:8000
//   COOLIFY_TOKEN  Coolify API token (Keys & Tokens > API tokens), read access is enough
//   WATCH_PROJECTS only these Coolify projects, "minha-loja" (default: all)
//   POLL_SECONDS   how often deployments are checked (default 15)
//   BUILD_START    "false" to stay quiet when a build starts (default true)
//   NTFY_URL       optional ntfy topic URL, to also send build results to your phone
//   NTFY_TOKEN     optional ntfy access token
//   WOL_URL        the wol service (default http://host.docker.internal:3009)
//   SKILL_ID       Alexa skill ID (amzn1.ask.skill....); without it there is no /alexa
//   DEFAULT_PEER   computer for Alexa when none is said (default: casa)
//   BACKUP_DIR     where a daily copy of DATA_DIR is kept, 14 days (empty: no backup)
//   DATA_DIR       where the token and the known computers are kept (default /data)
//   RELEASE_KEY    public key that signs the Aizen updates (default: release-key.pub)
//   PROXIES        proxies in front of the hub, to read the visitors' addresses (default 1)
//   CLOUDFLARE_TUNEL, TURNSTILE_SITE, TURNSTILE_SEGREDO   Cloudflare in front of the hub (cloudflare.js)
//   ENDERECO            the address the Aizens should use; those on another one move there
//   PORT           default 3000

const crypto = require('node:crypto');

// Coolify can hand empty variables over as the text "null": treat that as empty
for (const [key, value] of Object.entries(process.env)) {
  if (value === 'null' || value === 'undefined') process.env[key] = '';
}
const fs = require('node:fs');
const path = require('node:path');
const http = require('node:http');
const express = require('express');
const { normalize } = require('./guard');
const { WebSocketServer, WebSocket } = require('ws');

const DATA_DIR = process.env.DATA_DIR || '/data';
const BACKUP_DIR = process.env.BACKUP_DIR || '';
const NOTIFY_PEERS = (process.env.NOTIFY_PEERS || '').split(',').map((s) => s.trim().toLowerCase()).filter(Boolean);
const COOLIFY_URL = (process.env.COOLIFY_URL || '').replace(/\/+$/, '');
const COOLIFY_TOKEN = process.env.COOLIFY_TOKEN || '';
const WATCH_PROJECTS = (process.env.WATCH_PROJECTS || '').split(',').map((s) => s.trim().toLowerCase()).filter(Boolean);
const POLL_SECONDS = Math.max(5, Number(process.env.POLL_SECONDS || 15));
const BUILD_START = process.env.BUILD_START !== 'false';
const NTFY_URL = process.env.NTFY_URL || '';
const NTFY_TOKEN = process.env.NTFY_TOKEN || '';
const WOL_URL = (process.env.WOL_URL || 'http://host.docker.internal:3009').replace(/\/+$/, '');
const SKILL_ID = process.env.SKILL_ID || '';
const DEFAULT_PEER = (process.env.DEFAULT_PEER || 'casa').toLowerCase();
const PORT = Number(process.env.PORT || 3000);

const POLL_WAIT_MS = 25000;
const ONLINE_MS = 45000;

fs.mkdirSync(DATA_DIR, { recursive: true });
const backups = require('./backup');

// A request that fails in an unexpected place is written in the log, and the hub goes on
process.on('unhandledRejection', (error) => console.error('Unhandled error:', error));
backups.restore(DATA_DIR, BACKUP_DIR);
const TOKEN = loadToken();
const PASSWORD = loadPassword();

/**
 * Joining without the password on the wire (it would be read by whoever opens the HTTPS on the way,
 * like a Cloudflare proxy): the hub gives a one-time challenge, the Aizen answers
 * HMAC(PBKDF2(password, salt), challenge and name), and gets its key back encrypted with a key that
 * also comes from the password. Who only sees the traffic learns neither.
 */
const LOGIN_ROUNDS = 210000;
const LOGIN_SALT = (() => {
  const file = path.join(DATA_DIR, 'senha-sal');
  if (!fs.existsSync(file)) fs.writeFileSync(file, crypto.randomBytes(16).toString('hex'), { mode: 0o600 });
  return fs.readFileSync(file, 'utf8').trim();
})();
const LOGIN_KEY = crypto.pbkdf2Sync(PASSWORD, Buffer.from(LOGIN_SALT, 'hex'), LOGIN_ROUNDS, 32, 'sha256');
const challenges = new Map(); // challenge -> { expires, address }
const CHALLENGE_MS = 2 * 60 * 1000;

/** A new challenge, or '' when this address (or everybody together) already has too many open. */
function newChallenge(address) {
  for (const [old, { expires }] of challenges) if (expires < Date.now()) challenges.delete(old);
  let mine = 0;
  for (const one of challenges.values()) if (one.address === address) mine++;
  if (mine >= 10 || challenges.size >= 5000) return '';
  const challenge = crypto.randomBytes(32).toString('hex');
  challenges.set(challenge, { expires: Date.now() + CHALLENGE_MS, address });
  return challenge;
}

const loginMac = (label, ...parts) => crypto.createHmac('sha256', LOGIN_KEY).update([label, ...parts].join('|')).digest();

/** The proof of an Aizen that knows the password; the challenge works only once. */
function provesPassword(challenge, proof, name) {
  challenge = String(challenge || '');
  const expires = challenges.get(challenge)?.expires;
  challenges.delete(challenge);
  if (!expires || expires < Date.now() || !/^[0-9a-f]{64}$/.test(String(proof || ''))) return false;
  return crypto.timingSafeEqual(Buffer.from(String(proof), 'hex'), loginMac('aizen-login', challenge, String(name || '')));
}

/** The new key of an Aizen: encrypted when it proved the password with a challenge. */
function keyAnswer(key, challenge, extra = {}) {
  if (!challenge) return { ok: true, token: key, ...extra };
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv('aes-256-gcm', loginMac('aizen-token', challenge), iv);
  const sealed = Buffer.concat([iv, cipher.update(key, 'utf8'), cipher.final(), cipher.getAuthTag()]);
  return { ok: true, cifrado: sealed.toString('base64'), ...extra };
}

/**
 * The password typed in the Aizens to join (SENHA). The computers never keep the token in
 * plain text: they get it with this password and keep it encrypted with it, so a copied
 * settings file or installer is useless without the password.
 */
function loadPassword() {
  const given = (process.env.SENHA || '').trim();
  if (given) {
    if (given.length < 10) console.log('SENHA is short: whoever guesses it can join, and see the computers that allow remote access. Use 10 characters or more.');
    return given;
  }
  const file = path.join(DATA_DIR, 'senha');
  if (!fs.existsSync(file)) {
    const letters = 'abcdefghjkmnpqrstuvwxyz23456789';
    const random = [...crypto.randomBytes(12)].map((b) => letters[b % letters.length]).join('');
    fs.writeFileSync(file, `${random.slice(0, 4)}-${random.slice(4, 8)}-${random.slice(8)}`, { mode: 0o600 });
  }
  const password = fs.readFileSync(file, 'utf8').trim();
  console.log(`Password of your Aizens (type it in the Aizen): ${password}`);
  return password;
}

/** Wrong passwords per address: after 5 in 15 minutes, that address waits. */
const loginFailures = new Map();
const LOGIN_WAIT_MS = 15 * 60 * 1000;

function tooManyFailures(address) {
  const now = Date.now();
  for (const [other, times] of loginFailures) if (now - times.at(-1) >= LOGIN_WAIT_MS) loginFailures.delete(other);
  const recent = (loginFailures.get(address) || []).filter((time) => now - time < LOGIN_WAIT_MS);
  return recent.length >= 5;
}

function loadToken() {
  const given = (process.env.TOKEN || process.env.REMOTE_TOKEN || '').trim();
  if (given) {
    if (given.length < 16) {
      console.error('TOKEN must have at least 16 characters');
      process.exit(1);
    }
    return given;
  }
  const file = path.join(DATA_DIR, 'token');
  if (!fs.existsSync(file)) fs.writeFileSync(file, crypto.randomBytes(20).toString('hex'), { mode: 0o600 });
  const token = fs.readFileSync(file, 'utf8').trim();
  return token;
}

function sameToken(given) {
  const a = Buffer.from(given || '');
  const b = Buffer.from(TOKEN);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

/** What a person compares to know a key, the same the Aizen shows: "3f2a 91c0 ..." */
function fingerprint(key) {
  return crypto.createHash('sha256').update(Buffer.from(String(key), 'base64url')).digest('hex').slice(0, 16).match(/.{4}/g).join(' ');
}

function hash(text) {
  return crypto.createHash('sha256').update(String(text)).digest('hex');
}

/**
 * Every Aizen has its own key, given by /login: the panel can deactivate or remove one
 * without touching the others. Only a hash of each key is kept. The internal TOKEN is
 * accepted too (scripts on the server).
 */
function keyOf(header) {
  header = header || '';
  return header.startsWith('Bearer ') ? header.slice(7).trim() : '';
}

/** The name of the active Aizen with this Authorization header, or ''. */
function findDevice(header) {
  const given = keyOf(header);
  const keyHash = given ? hash(given) : '';
  for (const [name, known] of devices) {
    if (keyHash && known.keyHash === keyHash && !known.disabled) return name;
  }
  return '';
}

/**
 * The second step of joining: the password is not enough. Until the code of the authenticator app
 * is given, or somebody approves it in the panel, the key of a computer opens nothing.
 */
const WAITING = 'Este computador espera a sua aprovação no painel do servidor.';
const WAITING_MS = 24 * 60 * 60 * 1000;
const MAX_WAITING = 10;

function dropOldRequests() {
  for (const [name, known] of devices) {
    if (!known.pending || Date.now() - known.pending.at < WAITING_MS) continue;
    known.pending = null;
    if (!known.keyHash && !known.disabled) devices.delete(name);
  }
}

/** From now on this key is the one of the computer (an older one with the same name stops). */
function letIn(name, keyHash) {
  const known = device(name);
  const again = Boolean(known.keyHash);
  remote.closeFor(name);
  kick(name, 401, { ok: false, removido: true, resposta: 'Este Aizen entrou de novo em outro lugar.' });
  known.keyHash = keyHash;
  known.publicKey = ''; // a new login brings its own key on its first connection
  known.pending = null;
  saveDevices();
  console.log(`${name} joined`);
  announce(again ? `O computador ${name} entrou de novo no servidor.` : `Um computador novo entrou no servidor: ${name}.`,
    'Se não foi você, remova ele no painel e troque a senha dos Aizens.', '');
}

/** Wrong codes of everybody together: 10 in an hour, and for that hour only the panel lets a computer in. */
let wrongCodes = [];
function codesAreOff() {
  wrongCodes = wrongCodes.filter((time) => Date.now() - time < 60 * 60 * 1000);
  return wrongCodes.length >= 10;
}

const requestNews = new Map(); // name -> when the others last heard that it wants to come in

/**
 * Who has this Authorization header: { name } of an active Aizen ('' for the internal TOKEN), or the
 * { status, body } to refuse with.
 */
function whoIs(header) {
  const given = keyOf(header);
  if (given && sameToken(given)) return { name: '' };
  const keyHash = given ? hash(given) : '';
  for (const [name, known] of devices) {
    if (keyHash && known.pending?.keyHash === keyHash && !known.disabled) {
      // "desativado" is for the versions from before this: they wait and try again
      return { status: 403, body: { ok: false, aguardando: true, desativado: true, resposta: WAITING } };
    }
    if (keyHash && known.keyHash === keyHash) {
      if (known.disabled) return { status: 403, body: { ok: false, desativado: true, resposta: 'Este Aizen foi desativado no painel do servidor.' } };
      return { name };
    }
  }
  return { status: 401, body: { ok: false, removido: true, resposta: 'Este Aizen não está mais no servidor.' } };
}

function requireToken(req, res, next) {
  const who = whoIs(req.get('authorization'));
  if (who.status) return res.status(who.status).json(who.body);
  req.deviceName = who.name;
  next();
}

function cleanName(name) {
  return String(name || '').trim().toLowerCase().replace(/[^\p{L}0-9 _-]/gu, '').slice(0, 40);
}

// ---------------------------------------------------------------- the computers

/** name -> { lastSeen, mac, keyHash, pending: { keyHash, at, from }, disabled, createdAt, queue, waiting, wakeWatchers } */
const devices = new Map();
const pendingReplies = new Map(); // command id -> resolve(reply)
const DEVICES_FILE = path.join(DATA_DIR, 'devices.json');

/** Written whole or not at all: a restart in the middle never leaves half a file. */
function writeJson(file, data) {
  try {
    fs.writeFileSync(`${file}.parte`, JSON.stringify(data, null, 2), { mode: 0o600 });
    fs.renameSync(`${file}.parte`, file);
  } catch (error) {
    console.error(`Could not save ${path.basename(file)}: ${error.message}`);
  }
}

/** The list of computers; a damaged one is kept aside and the newest good copy of the backup is used. */
function readDevices() {
  if (!fs.existsSync(DEVICES_FILE)) return {}; // first start
  try {
    return JSON.parse(fs.readFileSync(DEVICES_FILE, 'utf8'));
  } catch (error) {
    const aside = `${DEVICES_FILE}.estragado-${Date.now()}`;
    fs.renameSync(DEVICES_FILE, aside);
    console.error(`devices.json is damaged (${error.message}): kept as ${path.basename(aside)}`);
  }
  for (const day of BACKUP_DIR && fs.existsSync(BACKUP_DIR) ? fs.readdirSync(BACKUP_DIR).filter((name) => /^\d{4}-\d{2}-\d{2}$/.test(name)).sort().reverse() : []) {
    try {
      const data = JSON.parse(fs.readFileSync(path.join(BACKUP_DIR, day, 'devices.json'), 'utf8'));
      console.error(`Using the computers of the backup of ${day}`);
      return data;
    } catch {
      // not in this copy, or damaged too
    }
  }
  return {};
}

function loadDevices() {
  try {
    for (const [name, info] of Object.entries(readDevices())) {
      devices.set(name, {
        lastSeen: info.lastSeen || 0, version: info.version || '', mac: info.mac || '', publicKey: info.publicKey || '', keyHash: info.keyHash || '', pending: info.pending || null, disabled: Boolean(info.disabled),
        createdAt: info.createdAt || Date.now(), queue: [], waiting: null, socket: null, wakeWatchers: [],
      });
    }
  } catch (error) {
    console.error(`Could not read the computers: ${error.message}`);
  }
}

function saveDevices() {
  const data = {};
  for (const [name, known] of devices) {
    data[name] = { version: known.version, mac: known.mac, publicKey: known.publicKey || undefined, keyHash: known.keyHash, pending: known.pending || undefined, disabled: known.disabled, createdAt: known.createdAt, lastSeen: known.lastSeen };
  }
  writeJson(DEVICES_FILE, data);
}

function device(name) {
  if (!devices.has(name)) {
    devices.set(name, { lastSeen: 0, version: '', mac: '', keyHash: '', pending: null, disabled: false, createdAt: Date.now(), queue: [], waiting: null, socket: null, wakeWatchers: [] });
  }
  return devices.get(name);
}

function isOnline(name) {
  const known = devices.get(name);
  return Boolean(known && !known.disabled && (known.socket || known.waiting || Date.now() - known.lastSeen < ONLINE_MS));
}

/** Sends to the open channel of an Aizen (/ws/aizen); false if it has none. */
function push(known, body) {
  if (known?.socket?.readyState !== WebSocket.OPEN) return false;
  known.socket.send(JSON.stringify(body));
  return true;
}

/** The active Aizens (deactivated ones are hidden from the others). */
function names() {
  return [...devices].filter(([, known]) => !known.disabled && known.keyHash).map(([name]) => name).sort();
}

/** Ends the waiting /poll of an Aizen with this status (deactivated, removed). */
function kick(name, status, body) {
  const known = devices.get(name);
  if (known?.socket) {
    push(known, { fim: true, status, ...body });
    known.socket.close(4000 + status);
    known.socket = null;
  }
  if (!known || !known.waiting) return;
  clearTimeout(known.waiting.timer);
  known.waiting.res.status(status).json(body);
  known.waiting = null;
}

// The address the Aizens should use (ENDERECO, e.g. the one through Cloudflare). An Aizen on another
// address of this same hub moves there by itself, after its own key works there.
const ADDRESS = (() => {
  const value = (process.env.ENDERECO || '').trim().replace(/\/+$/, '');
  try {
    const url = new URL(value);
    if (url.protocol === 'https:' && url.pathname === '/' && !url.search && !url.hash) return value;
  } catch {}
  if (value) console.log('ENDERECO is not an https address: ignored');
  return '';
})();

/** The body of a /poll answer: commands, the other computers and the newest version. */
function pollAnswer(commands) {
  // The public key of each Aizen, for the end-to-end encryption between them (the private one never leaves it)
  const chaves = Object.fromEntries(names().map((name) => [name, devices.get(name).publicKey]).filter(([, key]) => key));
  return { comandos: commands, computadores: names(), chaves, versao: releases.offer() || undefined, endereco: ADDRESS || undefined };
}

/** Answers every waiting /poll now (a version was published). */
function wakeAll() {
  for (const known of devices.values()) {
    if (push(known, pollAnswer(known.queue.splice(0)))) continue;
    if (!known.waiting) continue;
    clearTimeout(known.waiting.timer);
    known.waiting.res.json(pollAnswer(known.queue.splice(0)));
    known.waiting = null;
    known.lastSeen = Date.now();
  }
}

/** Hands the waiting /poll of a computer its queued commands. */
function flush(name) {
  const known = devices.get(name);
  if (!known || known.queue.length === 0) return;
  if (known.socket?.readyState === WebSocket.OPEN) {
    push(known, pollAnswer(known.queue.splice(0)));
    return;
  }
  if (!known.waiting) return;
  const { res, timer } = known.waiting;
  clearTimeout(timer);
  known.waiting = null;
  res.json(pollAnswer(known.queue.splice(0)));
}

/**
 * Runs an action on a computer's Shimeji-ee; resolves with its answer, or null if the
 * computer is not connected or did not answer in time.
 */
function command(name, body, timeoutMs = 12000) {
  name = cleanName(name);
  if (!isOnline(name)) return Promise.resolve(null);
  const id = crypto.randomUUID();
  device(name).queue.push({ id, ...body });
  flush(name);
  return new Promise((resolve) => {
    const timer = setTimeout(() => {
      pendingReplies.delete(id);
      // Not to be run hours later, when the computer comes back
      const known = devices.get(name);
      if (known) known.queue = known.queue.filter((item) => item.id !== id);
      resolve(null);
    }, timeoutMs);
    pendingReplies.set(id, (reply) => {
      clearTimeout(timer);
      pendingReplies.delete(id);
      resolve(reply);
    });
  });
}

/** A notice for a computer that does not need an answer (kept while it is offline for a while). */
function notice(name, body) {
  if (!devices.has(cleanName(name)) || devices.get(cleanName(name)).disabled) return;
  const known = device(cleanName(name));
  known.queue.push({ id: crypto.randomUUID(), ...body });
  if (known.queue.length > 50) known.queue.splice(0, known.queue.length - 50);
  flush(cleanName(name));
}

/** A notice said by the Aizens of NOTIFY_PEERS, or of all (and sent to the phone, if NTFY_URL is set). */
async function announce(title, text, mood) {
  console.log(`Announce: ${title} ${text || ''}`);
  const targets = NOTIFY_PEERS.length ? NOTIFY_PEERS : names().filter(isOnline);
  for (const name of targets) notice(name, { acao: 'aviso', de: 'servidor', titulo: title, texto: text || '', humor: mood || '' });
  if (NTFY_URL) {
    const headers = { Title: encodeHeader(title), Tags: { triste: 'x', feliz: 'tada' }[mood] || 'hammer' };
    if (NTFY_TOKEN) headers.Authorization = `Bearer ${NTFY_TOKEN}`;
    await fetch(NTFY_URL, { method: 'POST', headers, body: text || title, signal: AbortSignal.timeout(8000) })
      .catch((error) => console.log(`ntfy failed: ${error.message}`));
  }
}

function encodeHeader(text) {
  return `=?UTF-8?B?${Buffer.from(text, 'utf8').toString('base64')}?=`;
}

// ---------------------------------------------------------------- Coolify

async function coolify(apiPath) {
  const response = await fetch(`${COOLIFY_URL}/api/v1${apiPath}`, {
    headers: { Authorization: `Bearer ${COOLIFY_TOKEN}`, Accept: 'application/json' },
    signal: AbortSignal.timeout(10000),
  });
  if (!response.ok) throw new Error(`Coolify ${apiPath}: HTTP ${response.status}`);
  return response.json();
}

/** Deployments being watched: uuid -> application name. */
const watching = new Map();
let coolifyErrorShown = false;

/**
 * The applications of the watched projects (WATCH_PROJECTS): their ids, uuids and names,
 * read again every 5 minutes. null = watch everything.
 */
let projectApps = null;
let projectAppsAt = 0;

async function watchedApps() {
  if (WATCH_PROJECTS.length === 0) return null;
  if (projectApps && Date.now() - projectAppsAt < 5 * 60 * 1000) return projectApps;
  const found = new Set();
  const projects = await coolify('/projects');
  for (const project of Array.isArray(projects) ? projects : []) {
    if (!WATCH_PROJECTS.includes(String(project.name || '').toLowerCase())) continue;
    const details = await coolify(`/projects/${project.uuid}`);
    for (const environment of details.environments || []) {
      const env = await coolify(`/projects/${project.uuid}/${encodeURIComponent(environment.uuid || environment.name)}`)
        .catch(() => coolify(`/projects/${project.uuid}/${encodeURIComponent(environment.name)}`));
      for (const kind of ['applications', 'services']) {
        for (const item of env[kind] || []) {
          for (const key of [item.id, item.uuid, item.name]) if (key !== undefined && key !== null) found.add(String(key));
        }
      }
    }
  }
  projectApps = found;
  projectAppsAt = Date.now();
  return found;
}

function isWatched(apps, item) {
  if (!apps) return true;
  return [item.application_id, item.application_uuid, item.application?.uuid, item.uuid, item.application_name, item.name]
    .some((key) => key !== undefined && key !== null && apps.has(String(key)));
}

function appName(deployment) {
  return deployment.application_name || deployment.application?.name || deployment.name || 'um projeto';
}

// ---- the last builds, for the panel and for "qual build quebrou?"
const BUILDS_FILE = path.join(DATA_DIR, 'builds.json');
let builds = [];
try { builds = JSON.parse(fs.readFileSync(BUILDS_FILE, 'utf8')); } catch { /* none yet */ }

// The hub restarted in the middle of a build (often its own): go on watching it
for (const build of builds) {
  if (build.situacao === 'rodando' && Date.now() - build.inicio < 2 * 3600 * 1000) watching.set(build.id, build.nome);
}

function rememberBuild(id, change) {
  let build = builds.find((b) => b.id === id);
  if (!build) {
    build = { id, inicio: Date.now() };
    builds.unshift(build);
    builds.splice(60);
  }
  Object.assign(build, change);
  writeJson(BUILDS_FILE, builds);
}

/** The last error line of a deployment's log (needs a Coolify token that can read logs), or ''. */
function failureReason(deployment) {
  let lines = deployment?.logs;
  try { if (typeof lines === 'string') lines = JSON.parse(lines); } catch { return ''; }
  if (!Array.isArray(lines)) return '';
  const texts = lines.filter((l) => l && !l.hidden).flatMap((l) => String(l.output || '').split('\n')).map((t) => t.trim()).filter(Boolean);
  const errors = texts.filter((t) => /\b(error|erro|failed|fatal|cannot|not found|exception)\b/i.test(t) && !/^(deployment failed|gracefully)/i.test(t));
  return (errors.at(-1) || '').replace(/\u001b\[[0-9;]*m/g, '').slice(0, 220);
}

/** "qual build quebrou?" */
function brokenBuilds() {
  const last = new Map();
  for (const build of builds) if (!last.has(build.nome) && build.situacao !== 'rodando') last.set(build.nome, build);
  const broken = [...last.values()].filter((b) => b.situacao === 'failed');
  if (!COOLIFY_URL || !COOLIFY_TOKEN) return 'Ainda não vejo os builds: falta configurar o Coolify no servidor.';
  if (broken.length === 0) return 'Nenhum build quebrado.';
  return broken.slice(0, 4).map((b) => `O build do ${b.nome} falhou${b.motivo ? `: ${b.motivo}` : '.'}`).join('\n');
}

function deploymentResult(status, name, reason) {
  if (status === 'finished') return [`Subiu o build do ${name}!`, 'Já está no ar.', 'feliz'];
  if (status === 'failed') return [`O build do ${name} falhou.`, reason || 'Veja os logs no Coolify.', 'triste'];
  if (status.startsWith('cancel')) return [`O build do ${name} foi cancelado.`, '', ''];
  return [`O build do ${name} terminou.`, `Situação: ${status}.`, ''];
}

let watchingNow = false;
/** One round at a time: a slow Coolify would otherwise tell about the same build twice. */
async function watchDeployments() {
  if (watchingNow) return;
  watchingNow = true;
  try {
    await watchRound();
  } finally {
    watchingNow = false;
  }
}

async function watchRound() {
  try {
    const running = await coolify('/deployments');
    const apps = await watchedApps();
    coolifyErrorShown = false;
    const runningIds = new Set();
    for (const deployment of Array.isArray(running) ? running : []) {
      const id = deployment.deployment_uuid || deployment.uuid;
      if (!id || !isWatched(apps, deployment)) continue;
      runningIds.add(id);
      if (!watching.has(id)) {
        watching.set(id, appName(deployment));
        rememberBuild(id, { nome: appName(deployment), situacao: 'rodando' });
        if (BUILD_START) await announce(`Começou o build do ${appName(deployment)}.`, 'Eu te aviso quando terminar.', '');
      }
    }
    const finished = [...watching].filter(([id]) => !runningIds.has(id));
    const results = await Promise.all(finished.map(([id]) => coolify(`/deployments/${id}`).then((d) => ({ status: d.status || 'unknown', reason: failureReason(d) }), () => ({ status: 'unknown', reason: '' }))));
    for (let i = 0; i < finished.length; i++) {
      const [id, name] = finished[i];
      const { status, reason } = results[i];
      if (status === 'in_progress' || status === 'queued') continue;
      watching.delete(id);
      rememberBuild(id, { nome: name, situacao: status, fim: Date.now(), motivo: status === 'failed' ? reason : '' });
      await announce(...deploymentResult(status, name, reason));
    }
  } catch (error) {
    if (!coolifyErrorShown) console.error(`Could not read Coolify deployments: ${error.message}`);
    coolifyErrorShown = true;
  }
}

async function serverStatus() {
  const online = names().filter(isOnline);
  const computers = online.length ? ` Computadores conectados: ${online.join(', ')}.` : '';
  if (!COOLIFY_URL || !COOLIFY_TOKEN) return `O servidor está no ar.${computers}`;
  try {
    const [apps, services] = await Promise.all([coolify('/applications'), coolify('/services').catch(() => [])]);
    const watched = await watchedApps();
    const all = [...(Array.isArray(apps) ? apps : []), ...(Array.isArray(services) ? services : [])]
      .filter((item) => !watched || watched.has(String(item.uuid)) || watched.has(String(item.id)) || watched.has(String(item.name)));
    const bad = all.filter((item) => item.status && !String(item.status).startsWith('running'));
    let builds = '';
    if (watching.size === 1) builds = ' Tem 1 build rodando.';
    else if (watching.size > 1) builds = ` Tem ${watching.size} builds rodando.`;
    if (bad.length === 0) return `O servidor está bem: ${all.length === 1 ? "1 app rodando" : `${all.length} apps rodando`}.${builds}${computers}`;
    const list = bad.slice(0, 5).map((item) => `${item.name} (${item.status})`).join(', ');
    return `O servidor está no ar, mas ${bad.length} de ${all.length} apps não estão rodando: ${list}.${builds}${computers}`;
  } catch (error) {
    console.error(error.message);
    return `O servidor está no ar, mas não consegui falar com o Coolify.${computers}`;
  }
}

// ---------------------------------------------------------------- Wake-on-LAN

async function wake(name, requester) {
  name = cleanName(name);
  if (devices.get(name)?.disabled) return `O computador ${name} está desativado no painel.`;
  if (isOnline(name)) return `O computador ${name} já está ligado.`;
  const mac = devices.get(name)?.mac;
  if (!mac) return `Ainda não sei o endereço do computador ${name}: abra o Shimeji nele uma vez com ele ligado.`;
  try {
    const response = await fetch(`${WOL_URL}/wake`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${TOKEN}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ mac }),
      signal: AbortSignal.timeout(5000),
    });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
  } catch (error) {
    console.error(`Wake-on-LAN failed: ${error.message}`);
    return 'Não consegui mandar o sinal para ligar (o serviço wol está rodando?).';
  }
  const known = device(name);
  known.wakeWatchers = known.wakeWatchers.filter((watcher) => watcher.until > Date.now()).slice(-9);
  if (requester) known.wakeWatchers.push({ requester: cleanName(requester), until: Date.now() + 15 * 60 * 1000 });
  return `Mandei o sinal para ligar o computador ${name}. Leva uns 2 minutos; o AnyDesk já funciona na tela de login.`;
}

/** A computer that was asked to wake up connected: tell whoever asked. */
function cameOnline(name) {
  const known = devices.get(name);
  for (const watcher of known.wakeWatchers.splice(0)) {
    if (Date.now() < watcher.until) {
      notice(watcher.requester, { acao: 'aviso', de: 'servidor', titulo: `O computador ${name} ligou!`, texto: 'O Aizen de lá já acordou.', humor: 'feliz' });
    }
  }
}

// ---------------------------------------------------------------- HTTP

const app = express();
app.disable('x-powered-by');
// Behind one proxy (Coolify's): only the address it adds to X-Forwarded-For counts. Trusting the
// whole header would let anybody invent addresses and keep guessing passwords.
app.set('trust proxy', Number(process.env.PROXIES || 1));
// Behind Cloudflare: the visitor's own address, from CF-Connecting-IP when it really comes from Cloudflare
app.use(require('./cloudflare').realAddress);
app.use((_req, res, next) => {
  res.set({ 'X-Content-Type-Options': 'nosniff', 'Strict-Transport-Security': 'max-age=31536000' }); // browsers ignore the last one without HTTPS
  next();
});
let backup = null;
// Also says if the daily copy is working: only the day, nothing about the computers
app.get('/health', (_req, res) => res.json({ ok: true, ...(backup && { backup: backup.state() }) }));

app.get('/login/desafio', (req, res) => {
  const desafio = newChallenge(normalize(req.ip));
  if (!desafio) return res.status(429).json({ ok: false, resposta: 'Muitos pedidos para entrar. Espere 2 minutos.' });
  res.set('Cache-Control', 'no-store').json({ ok: true, desafio, sal: LOGIN_SALT, voltas: LOGIN_ROUNDS });
});

// An Aizen joins with the password and gets its key. With the code of the authenticator app
// ("codigo") the key works at once; without it, only after somebody approves it in the panel.
app.post('/login', express.json({ limit: '4kb' }), async (req, res) => {
  const address = normalize(req.ip);
  const challenge = req.body?.prova ? String(req.body?.desafio || '') : '';
  const given = Buffer.from(String(req.body?.senha || ''));
  const expected = Buffer.from(PASSWORD);
  await new Promise((resolve) => setTimeout(resolve, 400)); // slows down guessing
  // From here to the answer nothing waits: many requests at once cannot get extra tries
  if (tooManyFailures(address)) {
    return res.status(429).json({ ok: false, resposta: 'Muitas senhas erradas. Espere 15 minutos.' });
  }
  const right = challenge ? provesPassword(challenge, req.body?.prova, req.body?.nome)
    : given.length === expected.length && crypto.timingSafeEqual(given, expected); // Aizens from before the challenge
  if (!right) {
    loginFailures.set(address, [...(loginFailures.get(address) || []), Date.now()].slice(-5));
    console.log(`Wrong password from ${address} (${cleanName(req.body?.nome) || 'no name'})`);
    return res.status(401).json({ ok: false, resposta: 'Senha errada.' });
  }
  const name = cleanName(req.body?.nome);
  if (['painel', 'servidor', 'alexa'].includes(name)) return res.status(400).json({ ok: false, resposta: 'Esse nome é reservado. Escolha outro.' });
  if (!name) return res.status(400).json({ ok: false, resposta: 'Falta o nome do computador.' });
  if (devices.get(name)?.disabled) {
    return res.status(403).json({ ok: false, desativado: true, resposta: 'Este Aizen foi desativado no painel do servidor.' });
  }
  const code = String(req.body?.codigo || '').trim();
  const codes = panel.twoSteps() && !codesAreOff();
  if (code && codes && !panel.checkCode(code)) {
    loginFailures.set(address, [...(loginFailures.get(address) || []), Date.now()].slice(-5));
    wrongCodes.push(Date.now());
    console.log(`Right password, wrong code from ${address} (${name})`);
    if (codesAreOff()) announce('Muitos códigos errados para entrar no servidor.', 'Alguém sabe a senha dos Aizens. Se não foi você, troque a SENHA.', 'triste');
    return res.status(401).json({ ok: false, codigo: true, resposta: 'Código errado ou já usado.' });
  }
  if (!code && codes && req.body?.etapas && !req.body?.aprovar) {
    return res.status(401).json({ ok: false, codigo: true, resposta: 'Falta o código do autenticador.' });
  }
  // A key only for this Aizen (a new one replaces the old: the old installation stops)
  const key = crypto.randomBytes(24).toString('hex');
  if (code && codes) {
    letIn(name, hash(key));
    return res.json(keyAnswer(key, challenge));
  }
  dropOldRequests();
  if (!devices.get(name)?.pending && [...devices.values()].filter((known) => known.pending).length >= MAX_WAITING) {
    return res.status(429).json({ ok: false, resposta: 'Já tem muitos computadores esperando aprovação no painel.' });
  }
  // The one that already has this name goes on working until this one is approved
  device(name).pending = { keyHash: hash(key), at: Date.now(), from: address };
  saveDevices();
  console.log(`${name} waits for approval in the panel (${address})`);
  res.json(keyAnswer(key, challenge, { aguardando: true, resposta: WAITING }));
  // Once a minute for each name (at most 10 wait): a second computer asking is always told
  if (Date.now() - (requestNews.get(name) || 0) < 60 * 1000) return;
  for (const [old, when] of requestNews) if (Date.now() - when > 60 * 1000) requestNews.delete(old);
  requestNews.set(name, Date.now());
  announce(`O computador ${name} quer entrar no servidor.`, 'Se é você, aprove no painel. Se não, recuse e troque a senha dos Aizens.', '');
});

// A computer waits here for commands
/** The version, the network card and the public key an Aizen tells about itself. */
function learn(known, version, mac, publicKey) {
  publicKey = String(publicKey || '');
  // One key for each login: whoever only stole the server key of a computer cannot swap the key that
  // the others use to seal for it. A reinstall logs in again (letIn), and then brings its new key.
  if (/^[A-Za-z0-9_-]{43}$/.test(publicKey) && publicKey !== known.publicKey) {
    if (known.publicKey) {
      if (known.keyWarned !== publicKey) console.log(`Refused another key for an Aizen (${fingerprint(publicKey)}; it has ${fingerprint(known.publicKey)}): log in again to change it`);
      known.keyWarned = publicKey;
    } else {
      known.publicKey = publicKey;
      saveDevices();
    }
  }
  version = String(version || '');
  if (/^\d{14}$/.test(version)) known.version = version;
  mac = String(mac || '').toUpperCase();
  if (/^([0-9A-F]{2}[:-]){5}[0-9A-F]{2}$/.test(mac) && mac !== known.mac) {
    known.mac = mac;
    saveDevices();
  }
}

/** A computer that was off connected: whoever asked to wake it hears it, and the others learn it exists. */
function arrived(name) {
  console.log(`${name} connected`);
  cameOnline(name);
  files.cameOnline(name);
  // For "manda mensagem pro ..."
  for (const [other, info] of devices) {
    if (other === name) continue;
    push(info, pollAnswer(info.queue.splice(0)));
    if (info.waiting) {
      clearTimeout(info.waiting.timer);
      info.waiting.res.json(pollAnswer(info.queue.splice(0)));
      info.waiting = null;
      info.lastSeen = Date.now();
    }
  }
}

// ---- the open channel (/ws/aizen): the hub sends the commands the moment they exist, instead of
// every Aizen asking every 25 seconds. It answers with POST /reply, as before.
const channel = new WebSocketServer({ noServer: true, perMessageDeflate: false, maxPayload: 64 * 1024 });

function openChannel(req, socket, head, refuse) {
  const who = whoIs(req.headers.authorization);
  if (who.status) return refuse(who.status === 401 ? '401 Unauthorized' : '403 Forbidden');
  if (!who.name) return refuse('401 Unauthorized'); // the internal TOKEN is no computer
  channel.handleUpgrade(req, socket, head, (ws) => {
    const name = who.name;
    const known = device(name);
    const wasOnline = isOnline(name);
    if (known.socket) known.socket.close(4409); // the same Aizen again: the old connection is dead
    if (known.waiting) {
      clearTimeout(known.waiting.timer);
      known.waiting.res.json(pollAnswer([]));
      known.waiting = null;
    }
    known.socket = ws;
    known.lastSeen = Date.now();
    ws.isAlive = true;
    learn(known, req.headers['x-aizen-versao'], req.headers['x-aizen-mac'], req.headers['x-aizen-chave']);
    ws.on('pong', () => {
      ws.isAlive = true;
      known.lastSeen = Date.now();
    });
    ws.on('error', () => {});
    ws.on('close', () => {
      if (known.socket !== ws) return;
      known.socket = null;
      known.lastSeen = Date.now(); // a short drop does not count as off
      console.log(`${name} disconnected`);
    });
    if (!wasOnline) arrived(name);
    push(known, pollAnswer(known.queue.splice(0)));
  });
}

// Every 20 s: a connection that did not answer the last ping is gone (also keeps proxies from closing it)
setInterval(() => {
  for (const ws of channel.clients) {
    if (!ws.isAlive) {
      ws.terminate();
      continue;
    }
    ws.isAlive = false;
    ws.ping();
  }
}, 20000).unref();

app.get('/poll', requireToken, (req, res) => {
  const name = req.deviceName; // from its key, never from the request
  // An Aizen with the old shared key (before each one had its own): join again with the password
  if (!name) return res.status(401).json({ ok: false, removido: true, resposta: 'O servidor mudou: entre de novo com a senha.' });
  const known = device(name);
  const wasOnline = isOnline(name);
  known.lastSeen = Date.now();
  // Newer Aizens say it in headers: the address of a request stays in the logs of every proxy
  learn(known, req.get('x-aizen-versao') || req.query.versao, req.get('x-aizen-mac') || req.query.mac, req.get('x-aizen-chave'));
  if (!wasOnline) {
    arrived(name);
    // And this one gets the list right away
    if (known.waiting) {
      clearTimeout(known.waiting.timer);
      known.waiting = null;
    }
    return res.json(pollAnswer(known.queue.splice(0)));
  }
  if (known.waiting) {
    clearTimeout(known.waiting.timer);
    known.waiting.res.json(pollAnswer([]));
  }
  const timer = setTimeout(() => {
    if (known.waiting?.res === res) {
      known.waiting = null;
      known.lastSeen = Date.now();
      res.json(pollAnswer([]));
    }
  }, POLL_WAIT_MS);
  known.waiting = { res, timer };
  req.on('close', () => {
    if (known.waiting?.res === res) {
      clearTimeout(timer);
      known.waiting = null;
    }
  });
  flush(name);
});

// A computer answers a command
app.post('/reply', requireToken, express.json({ limit: '4mb' }), // answers can be pictures (Claude's window)
   (req, res) => {
  const resolve = pendingReplies.get(String(req.body?.id || ''));
  if (resolve) resolve(String(req.body?.resposta || ''));
  res.json({ ok: true });
});

// A computer (or a script) asks another one to do something
app.post('/send', requireToken, express.json({ limit: '64kb' }) /* sealed requests are bigger */, async (req, res) => {
  const to = cleanName(req.body?.para);
  const body = { acao: String(req.body?.acao || ''), de: req.deviceName || String(req.body?.de || ''), texto: req.body?.texto ? String(req.body.texto) : '' };
  if (!devices.has(to) || devices.get(to).disabled) return res.json({ ok: false, resposta: `Não conheço o computador ${to}.` });
  const reply = await command(to, body);
  if (reply === null) {
    const hint = devices.get(to)?.mac ? ` Peça "liga o computador ${to}".` : '';
    return res.json({ ok: false, resposta: `O computador ${to} não está conectado: deve estar desligado ou sem o Shimeji aberto.${hint}` });
  }
  res.json({ ok: true, resposta: reply });
});

app.get('/computadores', requireToken, (_req, res) => res.json({ ok: true, computadores: names().map((n) => ({ nome: n, ligado: isOnline(n) })) }));

app.get('/builds', requireToken, (_req, res) => res.json({ ok: true, resposta: brokenBuilds() }));

app.get('/status', requireToken, async (_req, res) => res.json({ ok: true, resposta: await serverStatus() }));

app.post('/wake', requireToken, express.json({ limit: '4kb' }), async (req, res) => {
  res.json({ ok: true, resposta: await wake(req.body?.computador, req.deviceName || req.body?.de) });
});

if (SKILL_ID) {
  const alexa = require('./alexa');
  app.post('/alexa', alexa.handler({ skillId: SKILL_ID, defaultPeer: DEFAULT_PEER, command, wake, serverStatus }));
}

loadDevices();
setInterval(() => { dropOldRequests(); saveDevices(); }, 60 * 1000);
app.use('/estatico', express.static(path.join(__dirname, 'public'), { index: false, maxAge: 0 }));
const server = http.createServer(app);
server.requestTimeout = 60 * 60 * 1000; // big files on slow connections (Node's own limit is 5 minutes)
const releases = require('./releases').mount(app, { dataDir: DATA_DIR, requireToken, changed: wakeAll });
const remote = require('./remote').mount(app, server, {
  express, requireToken, findDevice, command, isOnline, cleanName, isKnown: (name) => names().includes(name),
  upgrades: { '/ws/aizen': openChannel },
});
const files = require('./files').mount(app, {
  dataDir: DATA_DIR, requireToken, cleanName, isKnown: (name) => names().includes(name), isOnline, notice, remote,
});
const panel = require('./panel').mount(app, {
  letIn, files, announce, requireToken, fingerprint,
  devices, isOnline, kick, saveDevices, dataDir: DATA_DIR, command, wake, serverStatus, remote, releases,
  backup: () => backup && backup.state(),
  builds: () => builds, coolifyReady: Boolean(COOLIFY_URL && COOLIFY_TOKEN),
});
// After every route. Without this, Express answers a broken request with the inside of the program
app.use((error, _req, res, _next) => {
  const status = error.status >= 400 && error.status < 500 ? error.status : 500;
  if (status === 500) console.error(error);
  if (res.headersSent) return res.destroy();
  res.status(status).json({ ok: false, resposta: status === 500 ? 'Deu um erro no servidor.' : 'Pedido inválido.' });
});
// Last, when every password and file already exists
saveDevices();
if (BACKUP_DIR) backup = backups.start(DATA_DIR, BACKUP_DIR);
server.listen(PORT, () => {
  console.log(`Aizen hub on ${PORT}; known computers: ${names().join(', ') || 'none yet'}; Alexa ${SKILL_ID ? 'on' : 'off'}`);
  if (COOLIFY_URL && COOLIFY_TOKEN) {
    setInterval(watchDeployments, POLL_SECONDS * 1000);
    watchDeployments();
  } else {
    console.log('COOLIFY_URL or COOLIFY_TOKEN not set: not watching builds');
  }
});
