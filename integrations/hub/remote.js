// Remote desktop through the hub: the hub only passes the frames and the input along between
// the computer being seen ("host", a Shimeji-ee) and whoever sees it ("viewer", the page /tela,
// opened from the panel or from another Aizen).
//
//  1. Somebody allowed asks for a session: the panel (its session) or an Aizen (its key).
//     They get a ticket that works once, for one minute.
//  2. The page opens /ws/ver and sends the ticket. The hub then tells the computer, through its
//     usual /poll, to open /ws/host for that session. The computer refuses unless
//     "Deixar acessar este computador" is on there.
//  3. The two ends agree on a key of their own ("chave", the only words they say in the open): from
//     then on pictures, mouse, keyboard and clipboard go sealed (AES-256-GCM), and the hub only
//     passes along what it cannot read.
//
// Nothing that passes here is stored or logged.

const crypto = require('node:crypto');
const path = require('node:path');
const { WebSocketServer, WebSocket } = require('ws');

const TICKET_MS = 60 * 1000;
const RESUME_MS = 2 * 60 * 1000;

const random = () => crypto.randomBytes(24).toString('hex');

exports.mount = (app, server, { express, requireToken, findDevice, command, isOnline, isKnown, cleanName, upgrades = {} }) => {
  const sessions = new Map(); // id -> { id, target, by, hostKey, host, viewer, timer }
  const tickets = new Map(); // ticket -> { session, expires }
  const wss = new WebSocketServer({ noServer: true, perMessageDeflate: false, maxPayload: 16 * 1024 * 1024 });

  const send = (socket, object) => {
    if (socket && socket.readyState === WebSocket.OPEN) socket.send(JSON.stringify(object));
  };

  function newTicket(session, ms) {
    const ticket = random();
    tickets.set(ticket, { session, expires: Date.now() + ms });
    return ticket;
  }

  /** @param owner the panel's session, when it is the panel. @returns {{ticket?: string, error?: string}} */
  function open(target, by, owner = '') {
    target = cleanName(target);
    if (!isKnown(target)) return { error: `Não conheço o computador ${target}.` };
    if (!isOnline(target)) return { error: `O computador ${target} não está conectado.` };
    const session = { id: random(), target, by, owner, hostKey: random(), fileKey: random(), host: null, viewer: null, timer: null };
    sessions.set(session.id, session);
    session.timer = setTimeout(() => close(session), TICKET_MS);
    return { ticket: newTicket(session, TICKET_MS) };
  }

  function close(session, reason) {
    clearTimeout(session.timer);
    sessions.delete(session.id);
    if (reason) send(session.viewer, { t: 'erro', s: reason, fim: true });
    session.viewer?.close();
    session.host?.close();
  }

  /** The computer was deactivated or removed in the panel: its sessions end now. */
  function closeFor(name) {
    for (const session of [...sessions.values()]) {
      if (session.target === name || session.by === name) close(session, 'Este computador perdeu o acesso ao servidor.');
    }
  }

  /** Somebody signed out of the panel. */
  function closeOpenedBy(owner) {
    for (const session of [...sessions.values()]) if (owner && session.owner === owner) close(session, 'Você saiu do painel.');
  }

  async function callHost(session) {
    const reply = await command(session.target, { acao: 'remoto_abrir', de: session.by, texto: session.hostKey }, 15000);
    if (reply === 'ok' || session.host) return;
    const reason = reply === null ? `O computador ${session.target} não respondeu.`
      : reply === 'Não conheço essa ação.' ? `O Aizen de ${session.target} é antigo: instale a versão nova nele uma vez.`
        : reply;
    close(session, reason); // tells the viewer, and nothing is left open
  }

  function viewerJoined(socket, session) {
    if (session.viewer) session.viewer.close();
    clearTimeout(session.timer);
    session.viewer = socket;
    session.viewerKey = null; // this page brings its own
    send(socket, { t: 'sessao', computador: session.target, retomar: newTicket(session, 24 * 3600 * 1000), arquivos: session.fileKey });
    if (session.host) send(session.host, { t: 'inicio' });
    else callHost(session);

    // Sealed between the two ends (binary): passed along as it is, the hub cannot read it
    socket.on('message', (data, binary) => {
      if (data.length > 10 * 1024 * 1024 || session.viewer !== socket) return;
      // The key of the page usually comes before the computer is connected: kept for when it is
      if (!binary && data.length < 1024 && data.toString().includes('"chave"')) session.viewerKey = data.toString();
      if (session.host?.readyState === WebSocket.OPEN) session.host.send(binary ? data : data.toString(), { binary });
    });
    socket.on('close', () => {
      if (session.viewer !== socket) return;
      session.viewer = null;
      send(session.host, { t: 'pausa' }); // also lets go of the keys held down
      session.timer = setTimeout(() => close(session), RESUME_MS);
    });
  }

  function hostJoined(socket, session) {
    session.host?.close();
    session.host = socket;
    console.log(`Remote: ${session.by} sees ${session.target}`);
    socket.on('message', (data, binary) => {
      if (session.viewer?.readyState === WebSocket.OPEN) session.viewer.send(binary ? data : data.toString(), { binary });
    });
    socket.on('close', () => {
      if (session.host !== socket) return;
      session.host = null;
      console.log(`Remote: session with ${session.target} ended`);
      send(session.viewer, { t: 'caiu', s: `A conexão com ${session.target} terminou.` });
    });
    if (session.viewer) {
      send(socket, { t: 'inicio' });
      if (session.viewerKey) socket.send(session.viewerKey);
    }
  }

  server.on('upgrade', (req, socket, head) => {
    const refuse = (status) => { socket.write(`HTTP/1.1 ${status}\r\nConnection: close\r\n\r\n`); socket.destroy(); };
    const route = String(req.url || '').split('?')[0];
    socket.on('error', () => {});
    socket.setNoDelay(true);
    if (Object.hasOwn(upgrades, route)) return upgrades[route](req, socket, head, refuse);
    if (route === '/ws/host') {
      const name = findDevice(req.headers.authorization);
      const session = [...sessions.values()].find((s) => s.hostKey === req.headers['x-sessao']);
      if (!name || !session || session.target !== name) return refuse('403 Forbidden');
      return wss.handleUpgrade(req, socket, head, (ws) => { alive(ws); hostJoined(ws, session); });
    }
    if (route === '/ws/ver') {
      let origin = '';
      try { origin = new URL(req.headers.origin).host; } catch { /* refused below */ }
      if (!origin || origin !== req.headers.host) return refuse('403 Forbidden');
      return wss.handleUpgrade(req, socket, head, (ws) => {
        alive(ws);
        const late = setTimeout(() => ws.close(), 10000);
        ws.once('message', (data) => {
          clearTimeout(late);
          let given = '';
          try { given = String(JSON.parse(data.toString()).bilhete || ''); } catch { /* bad ticket */ }
          const ticket = tickets.get(given);
          tickets.delete(given);
          if (!ticket || ticket.expires < Date.now() || !sessions.has(ticket.session.id)) {
            send(ws, { t: 'erro', s: 'Este acesso expirou. Abra a tela de novo.', fim: true });
            return ws.close();
          }
          viewerJoined(ws, ticket.session);
        });
      });
    }
    return refuse('404 Not Found');
  });

  function alive(ws) {
    ws.isAlive = true;
    ws.on('pong', () => { ws.isAlive = true; });
    ws.on('error', () => {});
  }
  setInterval(() => {
    for (const ws of wss.clients) {
      if (!ws.isAlive) { ws.terminate(); continue; }
      ws.isAlive = false;
      ws.ping();
    }
    for (const [key, ticket] of tickets) {
      if (ticket.expires < Date.now() || !sessions.has(ticket.session.id)) tickets.delete(key);
    }
  }, 20000).unref();

  // An Aizen asks to see another computer: the address to open in its browser. The ticket is
  // after the "#", which browsers never send, so it stays out of every log.
  app.post('/tela', requireToken, express.json({ limit: '2kb' }), (req, res) => {
    const result = open(req.body?.para, req.deviceName || 'servidor');
    if (result.error) return res.json({ ok: false, resposta: result.error });
    res.json({ ok: true, resposta: `/tela#${result.ticket}` });
  });

  app.get('/tela', (_req, res) => {
    res.set({
      'Cache-Control': 'no-store', 'Referrer-Policy': 'no-referrer', 'X-Frame-Options': 'DENY',
      'Content-Security-Policy': "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob: data:; connect-src 'self'; frame-ancestors 'none'",
    });
    res.sendFile(path.join(__dirname, 'public', 'tela.html'));
  });

  return {
    open, closeFor, closeOpenedBy,
    /** The session whose page has this key: it may pass the files that are copied and pasted. */
    byFileKey: (key) => [...sessions.values()].find((s) => s.viewer && s.fileKey === key) || null,
    watched: () => [...sessions.values()].filter((s) => s.host && s.viewer).map((s) => ({ computador: s.target, por: s.by })),
  };
};
