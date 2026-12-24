// The update centre: keeps the newest Shimeji-ee package and tells every Aizen about it.
//
// A package is accepted only with a valid Ed25519 signature made with the private key that
// stays on the computer where the versions are made (publicar.cmd). The Aizens check the same
// signature again before installing, so not even somebody who controls this server can make
// them install something else. The public key is release-key.pub, next to this file.
//
// The installer for a new computer (Aizen.exe) is kept the same way, for the panel's download.

const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const { Transform } = require('node:stream');
const { pipeline } = require('node:stream/promises');

const MAX_BYTES = 300 * 1024 * 1024;

exports.mount = (app, { dataDir, requireToken, changed }) => {
  const dir = path.join(dataDir, 'versao');
  fs.mkdirSync(dir, { recursive: true });

  let publicKey = null;
  try {
    const text = (process.env.RELEASE_KEY || fs.readFileSync(path.join(__dirname, 'release-key.pub'), 'utf8')).trim();
    publicKey = crypto.createPublicKey({ key: Buffer.from(text, 'base64'), format: 'der', type: 'spki' });
  } catch (error) {
    console.log(`No release key: updates are off (${error.message})`);
  }

  /**
   * One signed package, the newest one only: the update (a zip) or the installer (Aizen.exe).
   * The signature says which of the two it is, so one is never accepted as the other.
   */
  function shelf({ route, infoName, prefix, fileName, onNew }) {
    const infoFile = path.join(dir, infoName);
    let current = null;
    let uploading = false;

    /** @returns whether a newer one than the one known was found on the disk */
    function read() {
      try {
        const found = JSON.parse(fs.readFileSync(infoFile, 'utf8'));
        if (!fs.existsSync(path.join(dir, found.arquivo)) || (current && found.numero <= current.numero)) return false;
        current = found;
        return true;
      } catch { return false; /* nothing published yet */ }
    }
    read();
    // During a deploy two hubs run for a while: a version published then may have gone to the old one
    setInterval(() => { if (read()) onNew(); }, 10 * 1000).unref();

    app.post(route, async (req, res) => {
      const build = String(req.get('x-versao') || '');
      const sha256 = String(req.get('x-sha256') || '').toLowerCase();
      const signature = String(req.get('x-assinatura') || '');
      const refuse = (status, resposta) => res.status(status).set('Connection', 'close').json({ ok: false, resposta });
      if (!publicKey) return refuse(503, 'Este servidor não tem a chave pública das versões.');
      if (!/^\d{14}$/.test(build) || !/^[0-9a-f]{64}$/.test(sha256)) return refuse(400, 'Versão inválida.');
      let valid = false;
      try {
        valid = crypto.verify(null, Buffer.from(`${prefix}\n${build}\n${sha256}`), publicKey, Buffer.from(signature, 'base64'));
      } catch { /* stays false */ }
      if (!valid) return refuse(403, 'Assinatura inválida.');
      if (current && build <= current.numero) return refuse(409, `O servidor já tem a versão ${current.numero}.`);
      if (uploading) return refuse(409, 'Já tem uma versão sendo enviada.');

      uploading = true;
      const name = fileName(build);
      const partial = path.join(dir, `${name}.parte`);
      try {
        const hash = crypto.createHash('sha256');
        let bytes = 0;
        await pipeline(req, new Transform({
          transform(chunk, _encoding, done) {
            bytes += chunk.length;
            if (bytes > MAX_BYTES) return done(new Error('too big'));
            hash.update(chunk);
            done(null, chunk);
          },
        }), fs.createWriteStream(partial));
        if (hash.digest('hex') !== sha256) throw new Error('the file does not match its SHA-256');
        fs.renameSync(partial, path.join(dir, name));
        const old = current;
        let notes = '';
        try { notes = decodeURIComponent(String(req.get('x-notas') || '')).slice(0, 500); } catch { /* no notes */ }
        current = { numero: build, sha256, assinatura: signature, tamanho: bytes, notas: notes, publicada: Date.now(), arquivo: name };
        fs.writeFileSync(infoFile, JSON.stringify(current, null, 2));
        if (old && old.arquivo !== name) fs.rmSync(path.join(dir, old.arquivo), { force: true });
        console.log(`${name} published (${bytes} bytes)`);
        res.json({ ok: true, resposta: `Versão ${build} publicada.` });
        onNew();
      } catch (error) {
        fs.rmSync(partial, { force: true });
        console.error(`Publishing failed: ${error.message}`);
        if (!res.headersSent) refuse(400, 'O arquivo não chegou inteiro. Tente de novo.');
      } finally {
        uploading = false;
      }
    });

    return { current: () => current, file: () => current && path.join(dir, current.arquivo) };
  }

  const update = shelf({
    route: '/versao', infoName: 'atual.json', prefix: 'aizen-update', fileName: (build) => `aizen-${build}.zip`, onNew: changed,
  });
  // Only the panel hands it out (/painel/aizen, after signing in)
  const installer = shelf({
    route: '/instalador', infoName: 'instalador.json', prefix: 'aizen-installer', fileName: (build) => `Aizen-${build}.exe`, onNew() {},
  });

  app.get('/versao/arquivo', requireToken, (_req, res) => {
    if (!update.current()) return res.status(404).json({ ok: false });
    res.sendFile(update.file());
  });

  return {
    current: update.current,
    installer,
    /** What goes to the Aizens with each /poll. */
    offer: () => {
      const current = update.current();
      return current && { numero: current.numero, sha256: current.sha256, assinatura: current.assinatura, tamanho: current.tamanho, notas: current.notas };
    },
  };
};
