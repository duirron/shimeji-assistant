// The web panel of the hub (/painel): the computers (see the screen, talk, lock, turn on,
// deactivate, remove), files, the builds and the published version. Protected by its own password
// (PAINEL_SENHA), different from the Aizens' password, so whoever only has the Aizens'
// password cannot manage them, and by the code of an authenticator app (totp.js). Whoever keeps
// getting them wrong is blocked (guard.js).

const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const express = require('express');
const qrcode = require('qrcode-generator');
const guards = require('./guard');
const totps = require('./totp');
const { turnstile } = require('./cloudflare');

const SESSION_MS = 12 * 60 * 60 * 1000;

function loadPanelPassword(dataDir) {
  const given = (process.env.PAINEL_SENHA || '').trim();
  if (given) return given;
  const file = path.join(dataDir, 'painel-senha');
  if (!fs.existsSync(file)) {
    const letters = 'abcdefghjkmnpqrstuvwxyz23456789';
    const random = [...crypto.randomBytes(16)].map((b) => letters[b % letters.length]).join('');
    fs.writeFileSync(file, `${random.slice(0, 4)}-${random.slice(4, 8)}-${random.slice(8, 12)}-${random.slice(12)}`, { mode: 0o600 });
  }
  const password = fs.readFileSync(file, 'utf8').trim();
  console.log(`Password of the panel (/painel): ${password}`);
  return password;
}

function cookies(req) {
  const list = {};
  for (const part of String(req.headers.cookie || '').split(';')) {
    const index = part.indexOf('=');
    if (index > 0) list[part.slice(0, index).trim()] = part.slice(index + 1).trim(); // ours is only letters and numbers
  }
  return list;
}

function escapeHtml(text) {
  return String(text).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

/** The code the phone's camera reads, as a drawing in the page. */
function qrSvg(text) {
  const qr = qrcode(0, 'M');
  qr.addData(text);
  qr.make();
  const size = qr.getModuleCount();
  let dark = '';
  for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) if (qr.isDark(y, x)) dark += `M${x + 4} ${y + 4}h1v1h-1z`;
  return `<svg class="qr" viewBox="0 0 ${size + 8} ${size + 8}" role="img" aria-label="QR code para o aplicativo autenticador" shape-rendering="crispEdges">`
    + `<rect width="100%" height="100%" fill="#fff"/><path fill="#000" d="${dark}"/></svg>`;
}

const page = (name, values) => fs.readFileSync(path.join(__dirname, 'public', name), 'utf8').replace(/%([A-Z]+)%/g, (all, key) => values[key] ?? '');

exports.mount = (app, {
  letIn, files, announce, requireToken, fingerprint,
  devices, isOnline, kick, saveDevices, dataDir, command, wake, serverStatus, remote, releases, backup, builds, coolifyReady,
}) => {
  const password = loadPanelPassword(dataDir);
  const sessions = new Map(); // id -> { csrf, expires, segredo } ("segredo": still has to set the phone up, sees nothing else)
  const totp = totps.create(dataDir);
  let lastWarning = 0;
  const guard = guards.create(dataDir, {
    warn(title, text) {
      console.log(`Panel: ${title} ${text}`);
      if (Date.now() - lastWarning < 60 * 1000) return; // an attack from many addresses: the log has them all
      lastWarning = Date.now();
      announce(title, text, 'triste');
    },
  });
  reset();

  /** PAINEL_ZERAR, for whoever is locked out: once for each different value. */
  function reset() {
    const asked = (process.env.PAINEL_ZERAR || '').trim().toLowerCase();
    const file = path.join(dataDir, 'painel-zerar');
    const done = fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : '';
    if (!asked || asked === done) return;
    if (asked.includes('ip')) guard.freeAll();
    if (asked.includes('2fa')) totp.turnOff();
    fs.writeFileSync(file, asked);
    console.log(`PAINEL_ZERAR: ${asked}`);
  }

  /** A panel session ends, and with it the screens it opened. */
  function endSession(id) {
    sessions.delete(id);
    remote.closeOpenedBy(id);
  }
  setInterval(() => {
    for (const [id, one] of [...sessions]) if (one.expires < Date.now()) endSession(id);
  }, 60 * 1000).unref();

  function session(req) {
    const id = cookies(req).aizen_painel;
    const found = id && sessions.get(id);
    if (!found || found.expires < Date.now()) return null;
    return found;
  }

  function secure(res) {
    return res.set({
      'Cache-Control': 'no-store', 'X-Frame-Options': 'DENY', 'Referrer-Policy': 'same-origin',
      'Content-Security-Policy': "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; font-src 'self'; connect-src 'self'; form-action 'self'; frame-ancestors 'none'",
    });
  }

  // ---- the page: the sign in form, or the panel
  app.get('/painel', (req, res) => {
    secure(res);
    let current = session(req);
    if (current?.segredo && totp.isOn()) { // set up meanwhile in another window
      endSession(cookies(req).aizen_painel);
      current = null;
    }
    if (current?.segredo) return setupPage(res, current);
    if (current) return res.send(page('painel.html', { CSRF: current.csrf }));
    signInPage(req, res, guard.refused(req.ip));
  });

  const errorText = (text) => (text ? `<p class="erro" role="alert">${escapeHtml(text)}</p>` : '');

  function signInPage(req, res, error) {
    if (turnstile.on) { // the "não sou robô" box comes from Cloudflare
      res.set('Content-Security-Policy', "default-src 'none'; script-src 'self' https://challenges.cloudflare.com; frame-src https://challenges.cloudflare.com; "
        + "style-src 'self'; img-src 'self'; font-src 'self'; connect-src 'self' https://challenges.cloudflare.com; form-action 'self'; frame-ancestors 'none'");
    }
    res.send(page('entrar.html', {
      ROBO: turnstile.on ? `<div class="cf-turnstile" data-sitekey="${escapeHtml(turnstile.site)}" data-language="pt-br" data-theme="dark"></div>` : '',
      ROBOJS: turnstile.on ? '<script src="https://challenges.cloudflare.com/turnstile/v0/api.js" async defer></script>' : '',
      ERRO: errorText(error),
      ENDERECO: escapeHtml(guards.normalize(req.ip)),
      CODIGO: totp.isOn() ? '<label for="codigo">Código do autenticador</label><input id="codigo" name="codigo" inputmode="text" autocomplete="one-time-code" autocapitalize="off" maxlength="20" required>' : '',
    }));
  }

  function setupPage(res, current, error) {
    const address = totp.address(current.segredo, 'painel');
    res.send(page('configurar.html', { CSRF: current.csrf, QR: qrSvg(address), CHAVE: current.segredo.match(/.{1,4}/g).join(' '), ERRO: errorText(error) }));
  }

  // Reloading the answer of a form
  app.get(['/painel/entrar', '/painel/2fa'], (_req, res) => res.redirect(303, '/painel'));

  app.post('/painel/entrar', express.urlencoded({ extended: false, limit: '2kb' }), async (req, res) => {
    secure(res);
    const address = req.ip;
    const given = Buffer.from(String(req.body?.senha || ''));
    const expected = Buffer.from(password);
    await new Promise((resolve) => setTimeout(resolve, 400));
    // From here to the answer nothing waits: many requests at once cannot get extra tries
    const refused = guard.refused(address);
    if (refused) return signInPage(req, res.status(429), refused);
    // Before the password: a robot never gets to try one (and is not counted as a wrong password)
    if (!await turnstile.passed(req.body?.['cf-turnstile-response'], address, req.hostname)) {
      return signInPage(req, res.status(400), 'Confirme que você não é um robô e tente de novo.');
    }
    const right = given.length === expected.length && crypto.timingSafeEqual(given, expected);
    if (!right || (totp.isOn() && !totp.check(req.body?.codigo))) { // never says which one was wrong
      console.log(`Wrong panel password or code from ${address}`);
      return signInPage(req, res.status(401), guard.failed(address));
    }
    guard.succeeded(address);
    for (const [old, one] of [...sessions]) if (one.expires < Date.now()) endSession(old);
    const id = crypto.randomBytes(32).toString('hex');
    sessions.set(id, { csrf: crypto.randomBytes(24).toString('hex'), expires: Date.now() + SESSION_MS, segredo: totp.isOn() ? '' : totp.newSecret() });
    res.set('Set-Cookie', `aizen_painel=${id}; Path=/painel; HttpOnly; Secure; SameSite=Strict; Max-Age=${SESSION_MS / 1000}`);
    console.log(`Panel opened from ${address}`);
    res.redirect(303, '/painel');
  });

  // The phone, the first time: nothing else in the panel works before this
  app.post('/painel/2fa', express.urlencoded({ extended: false, limit: '2kb' }), (req, res) => {
    secure(res);
    const current = session(req);
    if (!current?.segredo || totp.isOn() || req.body?.csrf !== current.csrf) return res.redirect(303, '/painel');
    const spare = totp.turnOn(current.segredo, req.body?.codigo || '');
    if (!spare) return setupPage(res, current, 'Esse código não confere. Veja se a hora do celular está automática e digite o código que aparece agora.');
    const id = cookies(req).aizen_painel;
    for (const other of [...sessions.keys()]) if (other !== id) endSession(other);
    current.segredo = '';
    announce('Verificação em 2 etapas ligada no painel.', 'Se não foi você, troque a senha do painel agora.', 'feliz');
    res.send(page('reservas.html', { CODIGOS: spare.map((one) => `<li>${one}</li>`).join('') }));
  });

  function requirePanel(req, res, next) {
    const current = session(req);
    if (!current || current.segredo || req.get('x-csrf') !== current.csrf) return res.status(401).json({ ok: false });
    next();
  }

  app.post('/painel/api/2fa', requirePanel, express.json({ limit: '2kb' }), (req, res) => {
    const refused = guard.refused(req.ip);
    if (refused) return res.json({ ok: false, resposta: refused });
    if (!totp.check(req.body?.codigo)) return res.json({ ok: false, resposta: guard.failed(req.ip) });
    guard.succeeded(req.ip);
    totp.turnOff();
    for (const id of [...sessions.keys()]) endSession(id); // the next sign in asks for the new phone
    res.json({ ok: true });
  });

  app.post('/painel/api/liberar', requirePanel, express.json({ limit: '2kb' }), (req, res) => {
    const found = guard.free(req.body?.endereco);
    if (found) console.log(`Panel: freed ${req.body.endereco}`);
    res.json({ ok: found });
  });

  // ---- files: sent from here, or sent here by an Aizen
  app.post('/painel/api/arquivo', requirePanel, (req, res) => files.receive(req, res, 'painel'));
  app.post('/painel/api/arquivo/:id/mais', requirePanel, (req, res) => files.more(req, res, 'painel'));

  app.get('/painel/arquivo/:id', (req, res) => {
    const current = session(req);
    const file = current && !current.segredo && files.forPanel(req.params.id);
    if (!file) return res.redirect(303, '/painel');
    files.download(file, res);
  });

  // The installer, to put the Aizen on a new computer: only for whoever is signed in here
  app.get('/painel/aizen', (req, res) => {
    const current = session(req);
    const file = current && !current.segredo && releases.installer.file();
    if (!file) return res.redirect(303, '/painel');
    secure(res).set('X-Content-Type-Options', 'nosniff');
    res.download(file, 'Aizen.exe', { cacheControl: false }, (error) => {
      if (error && !res.headersSent) res.redirect(303, '/painel');
    });
  });

  app.post('/painel/api/arquivo/apagar', requirePanel, express.json({ limit: '2kb' }), (req, res) => res.json({ ok: files.remove(req.body?.id) }));

  app.post('/painel/sair', requirePanel, (req, res) => {
    const id = cookies(req).aizen_painel;
    endSession(id); // also the screens left open in other tabs
    res.json({ ok: true });
  });

  app.get('/painel/api/tudo', requirePanel, (_req, res) => {
    res.set('Cache-Control', 'no-store');
    const version = releases.current();
    const installer = releases.installer.current();
    res.json({
      computadores: [...devices].filter(([, known]) => known.keyHash || known.disabled).map(([nome, known]) => ({
        nome, ligado: isOnline(nome), desativado: Boolean(known.disabled), mac: known.mac || '', versao: known.version || '',
        ultimoContato: known.lastSeen || 0,
        chave: known.publicKey ? fingerprint(known.publicKey) : '',
      })).sort((a, b) => a.nome.localeCompare(b.nome)),
      esperando: [...devices].filter(([, known]) => known.pending).map(([nome, known]) => ({
        nome, pedido: known.pending.keyHash.slice(0, 16), quando: known.pending.at, endereco: known.pending.from, troca: Boolean(known.keyHash),
      })),
      builds: builds().slice(0, 15),
      coolify: coolifyReady,
      versao: version && { numero: version.numero, notas: version.notas, publicada: version.publicada },
      instalador: installer && { numero: installer.numero, tamanho: installer.tamanho },
      backup: backup(),
      arquivos: files.list(),
      seguranca: { bloqueados: guard.list(), reservas: totp.spareLeft() },
      acessos: remote.watched(),
    });
  });

  // "Alguém tentou entrar no painel?", asked to an Aizen
  app.get('/seguranca', requireToken, (_req, res) => res.json({ ok: true, resposta: guard.summary() }));

  app.get('/painel/api/servidor', requirePanel, async (_req, res) => res.json({ resposta: await serverStatus() }));

  app.post('/painel/api/tela', requirePanel, express.json({ limit: '2kb' }), (req, res) => {
    const result = remote.open(String(req.body?.nome || ''), 'painel', cookies(req).aizen_painel);
    res.json(result.error ? { ok: false, resposta: result.error } : { ok: true, endereco: `/tela#${result.ticket}` });
  });

  // Requests to a computer: the same ones another Aizen can make (the computer decides)
  app.post('/painel/api/pedir', requirePanel, express.json({ limit: '16kb' }), async (req, res) => {
    const nome = String(req.body?.nome || '');
    const acao = String(req.body?.acao || '');
    if (!devices.has(nome)) return res.status(404).json({ resposta: 'Não conheço esse computador.' });
    if (acao === 'ligar') return res.json({ resposta: await wake(nome) });
    if (!['status', 'mensagem', 'vibrar', 'travar'].includes(acao)) return res.status(400).json({ resposta: 'Pedido inválido.' });
    const reply = await command(nome, { acao, de: 'painel', texto: String(req.body?.texto || '').slice(0, 2000) });
    res.json({ resposta: reply === null ? 'O computador não respondeu.' : reply === 'ok' ? 'Feito.' : reply });
  });

  app.post('/painel/api/acao', requirePanel, express.json({ limit: '2kb' }), (req, res) => {
    const nome = String(req.body?.nome || '');
    const known = devices.get(nome);
    if (!known) return res.status(404).json({ ok: false });
    if (['aprovar', 'recusar'].includes(req.body?.acao)) {
      // Exactly the request that was on the screen: another one may have come meanwhile with the same name
      if (!known.pending || known.pending.keyHash.slice(0, 16) !== req.body?.pedido) {
        return res.json({ ok: false, resposta: 'Esse pedido mudou. Confira de novo.' });
      }
      console.log(`Panel: ${req.body.acao} ${nome}`);
      if (req.body.acao === 'aprovar') letIn(nome, known.pending.keyHash);
      else {
        known.pending = null;
        if (!known.keyHash && !known.disabled) devices.delete(nome);
        saveDevices();
      }
      return res.json({ ok: true });
    }
    switch (req.body?.acao) {
      case 'desativar':
        known.disabled = true;
        known.queue.splice(0);
        remote.closeFor(nome);
        kick(nome, 403, { ok: false, desativado: true, resposta: 'Este Aizen foi desativado no painel do servidor.' });
        break;
      case 'reativar':
        known.disabled = false;
        break;
      case 'remover':
        kick(nome, 401, { ok: false, removido: true, resposta: 'Este Aizen foi removido do servidor.' });
        remote.closeFor(nome);
        files.forget(nome);
        devices.delete(nome);
        break;
      default:
        return res.status(400).json({ ok: false });
    }
    saveDevices();
    console.log(`Panel: ${req.body.acao} ${nome}`);
    res.json({ ok: true });
  });

  return {
    /** The same authenticator app also lets new computers in (/login in server.js). */
    twoSteps: () => totp.isOn(),
    checkCode: (code) => totp.check(code),
  };
};
