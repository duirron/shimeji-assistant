// The web panel of the hub (/painel): the computers (see the screen, talk, lock, turn on,
// deactivate, remove), the builds and the published version. Protected by its own password
// (PAINEL_SENHA), different from the Aizens' password, so whoever only has the Aizens'
// password cannot manage them.

const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const express = require('express');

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
    if (index > 0) list[part.slice(0, index).trim()] = decodeURIComponent(part.slice(index + 1).trim());
  }
  return list;
}

function escapeHtml(text) {
  return String(text).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

exports.mount = (app, {
  devices, isOnline, kick, saveDevices, tooManyFailures, loginFailures, dataDir, command, wake, serverStatus, remote, releases, backup, builds, coolifyReady,
}) => {
  const password = loadPanelPassword(dataDir);
  const sessions = new Map(); // id -> { csrf, expires }

  function session(req) {
    const id = cookies(req).aizen_painel;
    const found = id && sessions.get(id);
    if (!found || found.expires < Date.now()) return null;
    return found;
  }

  // ---- the page: the sign in form, or the panel
  app.get('/painel', (req, res) => {
    res.set({
      'Cache-Control': 'no-store', 'X-Frame-Options': 'DENY', 'Referrer-Policy': 'same-origin',
      'Content-Security-Policy': "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; form-action 'self'; frame-ancestors 'none'",
    });
    const current = session(req);
    const file = fs.readFileSync(path.join(__dirname, 'public', current ? 'painel.html' : 'entrar.html'), 'utf8');
    const error = req.query.erro ? `<p class="erro" role="alert">${escapeHtml(req.query.erro)}</p>` : '';
    res.send(file.replace('%CSRF%', current ? current.csrf : '').replace('%ERRO%', () => error));
  });

  app.post('/painel/entrar', express.urlencoded({ extended: false, limit: '2kb' }), async (req, res) => {
    const address = req.ip || 'unknown';
    if (tooManyFailures(address)) return res.redirect(303, '/painel?erro=' + encodeURIComponent('Muitas senhas erradas. Espere 15 minutos.'));
    const given = Buffer.from(String(req.body?.senha || ''));
    const expected = Buffer.from(password);
    await new Promise((resolve) => setTimeout(resolve, 400));
    if (given.length !== expected.length || !crypto.timingSafeEqual(given, expected)) {
      loginFailures.get(address).push(Date.now());
      console.log(`Wrong panel password from ${address}`);
      return res.redirect(303, '/painel?erro=' + encodeURIComponent('Senha errada.'));
    }
    const id = crypto.randomBytes(32).toString('hex');
    sessions.set(id, { csrf: crypto.randomBytes(24).toString('hex'), expires: Date.now() + SESSION_MS });
    res.set('Set-Cookie', `aizen_painel=${id}; Path=/painel; HttpOnly; Secure; SameSite=Strict; Max-Age=${SESSION_MS / 1000}`);
    console.log(`Panel opened from ${address}`);
    res.redirect(303, '/painel');
  });

  function requirePanel(req, res, next) {
    const current = session(req);
    if (!current || req.get('x-csrf') !== current.csrf) return res.status(401).json({ ok: false });
    next();
  }

  app.post('/painel/sair', requirePanel, (req, res) => {
    sessions.delete(cookies(req).aizen_painel);
    res.json({ ok: true });
  });

  app.get('/painel/api/tudo', requirePanel, (_req, res) => {
    res.set('Cache-Control', 'no-store');
    const version = releases.current();
    res.json({
      computadores: [...devices].filter(([, known]) => known.keyHash || known.disabled).map(([nome, known]) => ({
        nome, ligado: isOnline(nome), desativado: Boolean(known.disabled), mac: known.mac || '', versao: known.version || '',
        ultimoContato: known.lastSeen || 0,
      })).sort((a, b) => a.nome.localeCompare(b.nome)),
      builds: builds().slice(0, 15),
      coolify: coolifyReady,
      versao: version && { numero: version.numero, notas: version.notas, publicada: version.publicada },
      backup: backup(),
      acessos: remote.watched(),
    });
  });

  app.get('/painel/api/servidor', requirePanel, async (_req, res) => res.json({ resposta: await serverStatus() }));

  app.post('/painel/api/tela', requirePanel, express.json({ limit: '2kb' }), (req, res) => {
    const result = remote.open(String(req.body?.nome || ''), 'painel');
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
        devices.delete(nome);
        break;
      default:
        return res.status(400).json({ ok: false });
    }
    saveDevices();
    console.log(`Panel: ${req.body.acao} ${nome}`);
    res.json({ ok: true });
  });
};
