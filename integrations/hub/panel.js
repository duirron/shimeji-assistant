// The web panel of the hub (/painel): lists the Aizens installed on your computers and lets
// you deactivate, reactivate or remove each one. Protected by its own password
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

exports.mount = (app, { devices, isOnline, kick, saveDevices, tooManyFailures, loginFailures, dataDir }) => {
  const password = loadPanelPassword(dataDir);
  const sessions = new Map(); // id -> { csrf, expires }

  function session(req) {
    const id = cookies(req).aizen_painel;
    const found = id && sessions.get(id);
    if (!found || found.expires < Date.now()) return null;
    return found;
  }

  const page = (body) => `<!DOCTYPE html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex"><title>Painel dos Aizens</title>
<style>
  body { font: 15px/1.5 system-ui, -apple-system, "Segoe UI", sans-serif; margin: 0; background: #f6f6f7; color: #1d1d1f; }
  main { max-width: 860px; margin: 40px auto; padding: 0 20px; }
  h1 { font-size: 22px; margin: 0 0 4px; } p.sub { color: #6b6b70; margin: 0 0 24px; }
  table { width: 100%; border-collapse: collapse; background: #fff; border-radius: 10px; overflow: hidden; box-shadow: 0 0 0 1px #e3e3e6; }
  th, td { text-align: left; padding: 12px 14px; border-bottom: 1px solid #ececef; vertical-align: middle; }
  th { font-size: 12px; text-transform: uppercase; letter-spacing: .04em; color: #6b6b70; background: #fafafb; }
  tr:last-child td { border-bottom: 0; }
  .dot { display: inline-block; width: 9px; height: 9px; border-radius: 50%; margin-right: 6px; background: #b8b8bd; }
  .on { background: #1f9d55; } .off-text { color: #6b6b70; }
  .tag { font-size: 12px; padding: 2px 8px; border-radius: 99px; background: #fdecec; color: #b42318; }
  button { font: inherit; font-size: 13px; padding: 6px 12px; border-radius: 7px; border: 1px solid #d4d4d8; background: #fff; cursor: pointer; margin-left: 4px; }
  button.danger { color: #b42318; border-color: #f1c4c0; }
  form.login { background: #fff; padding: 24px; border-radius: 10px; box-shadow: 0 0 0 1px #e3e3e6; max-width: 340px; }
  input { font: inherit; padding: 8px 10px; width: 100%; box-sizing: border-box; border: 1px solid #d4d4d8; border-radius: 7px; margin: 8px 0 12px; }
  .err { color: #b42318; } .actions { text-align: right; white-space: nowrap; } small { color: #6b6b70; }
</style></head><body><main>${body}</main></body></html>`;

  // ---- sign in
  app.get('/painel', (req, res) => {
    res.set('Cache-Control', 'no-store');
    const current = session(req);
    if (!current) {
      const error = req.query.erro ? `<p class="err">${escapeHtml(req.query.erro)}</p>` : '';
      return res.send(page(`<h1>Painel dos Aizens</h1><p class="sub">Entre com a senha do painel.</p>
        <form class="login" method="post" action="/painel/entrar">${error}
        <label>Senha do painel<input type="password" name="senha" autofocus autocomplete="current-password"></label>
        <button type="submit">Entrar</button></form>`));
    }
    res.send(page(`<h1>Painel dos Aizens</h1>
      <p class="sub">Os Aizens instalados nos seus computadores. Desativar bloqueia na hora; reativar devolve o acesso;
      remover apaga o Aizen do servidor (para voltar, ele precisa entrar de novo com a senha).</p>
      <table><thead><tr><th>Aizen</th><th>Situação</th><th>Último contato</th><th>Desde</th><th></th></tr></thead>
      <tbody id="lista"><tr><td colspan="5">Carregando...</td></tr></tbody></table>
      <p><small><a href="#" id="sair">Sair do painel</a></small></p>
      <script>
        const csrf = ${JSON.stringify(current.csrf)};
        const fmt = (t) => t ? new Date(t).toLocaleString('pt-BR') : '—';
        const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
        async function load() {
          const r = await fetch('/painel/api/aizens', { headers: { 'X-CSRF': csrf } });
          if (r.status === 401) return location.reload();
          const list = await r.json();
          const rows = list.map((a) => {
            const state = a.desativado ? '<span class="tag">desativado</span>'
              : a.ligado ? '<span class="dot on"></span>ligado' : '<span class="dot"></span><span class="off-text">desligado</span>';
            const toggle = a.desativado ? '<button data-acao="reativar">Reativar</button>' : '<button data-acao="desativar">Desativar</button>';
            return '<tr data-nome="' + esc(a.nome) + '"><td><b>' + esc(a.nome) + '</b>' + (a.mac ? '<br><small>' + esc(a.mac) + '</small>' : '') + '</td>'
              + '<td>' + state + '</td><td>' + fmt(a.ultimoContato) + '</td><td>' + fmt(a.criado) + '</td>'
              + '<td class="actions">' + toggle + '<button class="danger" data-acao="remover">Remover</button></td></tr>';
          });
          document.getElementById('lista').innerHTML = rows.join('') || '<tr><td colspan="5">Nenhum Aizen ainda.</td></tr>';
        }
        document.getElementById('lista').addEventListener('click', async (e) => {
          const acao = e.target.dataset.acao; if (!acao) return;
          const nome = e.target.closest('tr').dataset.nome;
          if (acao === 'remover' && !confirm('Remover o Aizen "' + nome + '"? Para voltar, ele terá que entrar de novo com a senha.')) return;
          if (acao === 'desativar' && !confirm('Desativar o Aizen "' + nome + '"? Ele perde o acesso na hora.')) return;
          await fetch('/painel/api/acao', { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-CSRF': csrf }, body: JSON.stringify({ nome, acao }) });
          load();
        });
        document.getElementById('sair').addEventListener('click', async (e) => {
          e.preventDefault(); await fetch('/painel/sair', { method: 'POST', headers: { 'X-CSRF': csrf } }); location.reload();
        });
        load(); setInterval(load, 10000);
      </script>`));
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

  app.get('/painel/api/aizens', requirePanel, (_req, res) => {
    res.set('Cache-Control', 'no-store');
    res.json([...devices].filter(([, known]) => known.keyHash || known.disabled).map(([nome, known]) => ({
      nome, ligado: isOnline(nome), desativado: Boolean(known.disabled), mac: known.mac || '',
      ultimoContato: known.lastSeen || 0, criado: known.createdAt || 0,
    })).sort((a, b) => a.nome.localeCompare(b.nome)));
  });

  app.post('/painel/api/acao', requirePanel, express.json({ limit: '2kb' }), (req, res) => {
    const nome = String(req.body?.nome || '');
    const known = devices.get(nome);
    if (!known) return res.status(404).json({ ok: false });
    switch (req.body?.acao) {
      case 'desativar':
        known.disabled = true;
        known.queue.splice(0);
        kick(nome, 403, { ok: false, desativado: true, resposta: 'Este Aizen foi desativado no painel do servidor.' });
        break;
      case 'reativar':
        known.disabled = false;
        break;
      case 'remover':
        kick(nome, 401, { ok: false, removido: true, resposta: 'Este Aizen foi removido do servidor.' });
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
