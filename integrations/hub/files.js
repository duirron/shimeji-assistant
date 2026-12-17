// Files from one computer to another, through the hub. Who sends uploads here; the other Aizen is
// told (through its usual /poll), downloads it and says it arrived, and then the file is deleted.
// A computer that is off gets it when it comes back, for up to a day. The panel sends too, and is
// itself a destination ("painel"): what goes there waits to be downloaded in the browser.
//
// The server's disk is shared with other things: there are limits, and free space is kept.

const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const { Transform } = require('node:stream');
const { pipeline } = require('node:stream/promises');

const MB = 1024 * 1024;
const MAX_FILE = Number(process.env.ARQUIVO_MAX_MB || 2048) * MB;
const MAX_TOTAL = Number(process.env.ARQUIVOS_TOTAL_MB || 4096) * MB;
const KEEP_FREE = 5 * 1024 * MB;
const KEEP_MS = 24 * 60 * 60 * 1000;
const KEEP_COPIED_MS = 60 * 60 * 1000;
const PANEL = 'painel';

/** Only the name, and only what Windows accepts in one. */
function cleanFileName(name) {
  let clean = String(name || '').split(/[\\/]/).pop().replace(/[\u0000-\u001f\u007f<>:"|?*‪-‮⁦-⁩]/g, '_').replace(/[. ]+$/, '').trim();
  if (clean.length > 150) {
    const extension = path.extname(clean).slice(0, 20);
    clean = clean.slice(0, 150 - extension.length) + extension;
  }
  return clean || 'arquivo';
}

exports.cleanFileName = cleanFileName;

exports.mount = (app, { dataDir, requireToken, cleanName, isKnown, isOnline, notice, remote }) => {
  const dir = path.join(dataDir, 'arquivos');
  const indexFile = path.join(dir, 'lista.json');
  fs.mkdirSync(dir, { recursive: true });

  /** id -> { id, nome, tamanho, sha256, de, para, quando } */
  const files = new Map();
  const uploads = new Map(); // id -> bytes promised
  try {
    for (const file of JSON.parse(fs.readFileSync(indexFile, 'utf8'))) if (fs.existsSync(path.join(dir, file.id))) files.set(file.id, file);
  } catch { /* none yet */ }
  for (const name of fs.readdirSync(dir)) {
    if (name !== 'lista.json' && !files.has(name)) fs.rmSync(path.join(dir, name), { force: true }); // uploads cut by a restart
  }

  function save() {
    try {
      fs.writeFileSync(`${indexFile}.parte`, JSON.stringify([...files.values()]), { mode: 0o600 });
      fs.renameSync(`${indexFile}.parte`, indexFile);
    } catch (error) {
      console.error(`Could not save the list of files: ${error.message}`); // a full disk does not stop the hub
    }
  }

  function remove(file) {
    if (!files.delete(file.id)) return;
    save();
    // Somebody may still be downloading it: on Linux the open file goes on until the end
    fs.rm(path.join(dir, file.id), { force: true, maxRetries: 5 }, (error) => { if (error) console.error(`File not deleted: ${error.message}`); });
  }

  function tell(name, titulo, texto, humor) {
    if (name !== PANEL) notice(name, { acao: 'aviso', de: 'servidor', titulo, texto, humor });
  }

  function offer(file) {
    if (file.para === PANEL || !isOnline(file.para)) return;
    notice(file.para, {
      acao: 'arquivo', de: file.de, texto: JSON.stringify({ id: file.id, nome: file.nome, tamanho: file.tamanho, sha256: file.sha256, uso: file.uso }),
    });
  }

  /** The body of the request is the file. @param from who sends it, already checked */
  async function receive(req, res, from, to = req.query.para) {
    const refuse = (status, resposta) => res.status(status).set('Connection', 'close').json({ ok: false, resposta });
    const para = String(to || '') === PANEL ? PANEL : cleanName(to);
    const nome = cleanFileName(req.query.nome);
    const size = Number(req.get('content-length'));
    if (para !== PANEL && !isKnown(para)) return refuse(404, `Não conheço o computador ${para}.`);
    if (para === from) return refuse(400, 'Esse arquivo já está aqui.');
    if (!Number.isSafeInteger(size) || size < 0) return refuse(411, 'Não sei o tamanho do arquivo.');
    if (size > MAX_FILE) return refuse(413, `O arquivo passa do limite de ${Math.round(MAX_FILE / MB)} MB.`);
    const used = [...files.values()].reduce((sum, f) => sum + f.tamanho, 0);
    const coming = [...uploads.values()].reduce((sum, n) => sum + n, 0);
    const disk = fs.statfsSync(dir);
    if (used + coming + size > MAX_TOTAL || disk.bavail * disk.bsize - coming - size < KEEP_FREE) {
      return refuse(507, 'O servidor está sem espaço para arquivos. Espere os outros serem entregues ou apague no painel.');
    }

    const id = crypto.randomBytes(16).toString('hex');
    const target = path.join(dir, id);
    uploads.set(id, size);
    try {
      const hash = crypto.createHash('sha256');
      let bytes = 0;
      await pipeline(req, new Transform({
        transform(chunk, _encoding, done) {
          bytes += chunk.length;
          if (bytes > size) return done(new Error('bigger than it said'));
          hash.update(chunk);
          done(null, chunk);
        },
      }), fs.createWriteStream(target, { mode: 0o600 }));
      if (bytes !== size) throw new Error('cut in the middle');
      const file = { id, nome, tamanho: size, sha256: hash.digest('hex'), de: from, para, quando: Date.now() };
      if (req.query.uso === 'colar') file.uso = 'colar'; // copied on one computer to be pasted on the other, in the remote screen
      files.set(id, file);
      save();
      console.log(`File from ${from} to ${para} (${size} bytes)`);
      offer(file);
      res.json({
        ok: true,
        id,
        resposta: para === PANEL ? 'O arquivo está no painel, por 24 horas.'
          : isOnline(para) ? `Enviado para ${para}.` : `${para} está desligado: entrego quando ele ligar, se for em até 24 horas.`,
      });
    } catch (error) {
      files.delete(id);
      fs.rmSync(target, { force: true });
      console.log(`File from ${from} not received: ${error.message}`);
      if (!res.headersSent) refuse(400, 'O arquivo não chegou inteiro. Tente de novo.');
    } finally {
      uploads.delete(id);
    }
  }

  function download(file, res) {
    res.set({
      'Content-Type': 'application/octet-stream', 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff',
      'Content-Security-Policy': "default-src 'none'; sandbox",
      'Content-Disposition': `attachment; filename*=UTF-8''${encodeURIComponent(file.nome).replace(/['()*]/g, (c) => `%${c.charCodeAt(0).toString(16)}`)}`,
    });
    res.sendFile(path.join(dir, file.id), { dotfiles: 'allow' }, (error) => {
      if (error && !res.headersSent) res.status(404).end();
    });
  }

  app.post('/arquivo', requireToken, (req, res) => {
    if (!req.deviceName) return res.status(403).json({ ok: false, resposta: 'Só um Aizen pode mandar arquivos.' });
    return receive(req, res, req.deviceName);
  });

  /** Only the computer the file is for. */
  function mine(req, res, next) {
    req.file = files.get(req.params.id);
    if (!req.file || !req.deviceName || req.file.para !== req.deviceName) return res.status(404).json({ ok: false, resposta: 'Esse arquivo não está mais no servidor.' });
    next();
  }

  app.get('/arquivo/:id', requireToken, mine, (req, res) => download(req.file, res));

  app.post('/arquivo/:id/:fim(recebido|recusado)', requireToken, mine, (req, res) => {
    remove(req.file);
    if (req.file.uso) { /* whoever pastes it already sees it */ }
    else if (req.params.fim === 'recebido') tell(req.file.de, `${req.file.para} recebeu o seu arquivo.`, req.file.nome, 'feliz');
    else tell(req.file.de, `${req.file.para} não recebe arquivos.`, req.file.nome, 'triste');
    res.json({ ok: true });
  });

  // The page of the remote screen: it only has the key of its session, not the one of a computer
  app.post('/tela/arquivo', (req, res) => {
    const session = remote.byFileKey(req.get('x-sessao'));
    if (!session) return res.status(403).set('Connection', 'close').json({ ok: false, resposta: 'Este acesso expirou. Abra a tela de novo.' });
    return receive(req, res, session.by, session.target);
  });

  app.get('/tela/arquivo/:id', (req, res) => {
    const session = remote.byFileKey(req.get('x-sessao'));
    const file = session && files.get(req.params.id);
    if (!file || file.uso !== 'colar' || file.de !== session.target || file.para !== session.by) return res.status(404).end();
    return download(file, res);
  });

  setInterval(() => {
    for (const file of [...files.values()]) {
      if (Date.now() - file.quando > (file.uso ? KEEP_COPIED_MS : KEEP_MS)) {
        remove(file);
        if (file.para !== PANEL && !file.uso) tell(file.de, `Não consegui entregar um arquivo para ${file.para}.`, `${file.nome} ficou 24 horas esperando e saiu do servidor.`, 'triste');
      } else offer(file); // again: the Aizen ignores one that it is already getting
    }
  }, 60 * 1000).unref();

  return {
    receive,
    download,
    /** This computer has just connected. */
    cameOnline(name) {
      for (const file of files.values()) if (file.para === name) offer(file);
    },
    /** Removed in the panel. */
    forget(name) {
      for (const file of [...files.values()]) if (file.para === name) remove(file);
    },
    list: () => [...files.values()].filter((file) => !file.uso).map(({ sha256, ...file }) => file).sort((a, b) => b.quando - a.quando),
    forPanel: (id) => { const file = files.get(String(id)); return file && file.para === PANEL ? file : null; },
    remove: (id) => { const file = files.get(String(id)); if (file) remove(file); return Boolean(file); },
  };
};
