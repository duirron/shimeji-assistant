// Daily copy of what the hub cannot make again: the passwords, the token, the known computers
// and the history of builds. It stays on the server, in a volume of its own (BACKUP_DIR), and
// never leaves it. The update package is not copied: publicar.cmd makes it again.
//
// If the data volume comes up empty (deleted or recreated), the newest copy is put back
// before the hub starts. This does not protect against losing the server's disk.

const fs = require('node:fs');
const path = require('node:path');

const FILES = ['senha', 'painel-senha', 'token', 'painel-2fa.json', 'painel-zerar', 'bloqueios.json', 'devices.json', 'builds.json'];
const KEEP = 14;
const CHECK_MS = 60 * 60 * 1000;

const copies = (backupDir) => fs.readdirSync(backupDir).filter((name) => /^\d{4}-\d{2}-\d{2}$/.test(name)).sort();

/** Before anything reads the data. Never touches a data folder that has any of the files. */
exports.restore = (dataDir, backupDir) => {
  if (!backupDir) return;
  try {
    if (FILES.some((name) => fs.existsSync(path.join(dataDir, name)))) return;
    const newest = copies(backupDir).pop();
    if (!newest) return;
    for (const name of fs.readdirSync(path.join(backupDir, newest))) {
      if (FILES.includes(name)) fs.copyFileSync(path.join(backupDir, newest, name), path.join(dataDir, name));
    }
    console.log(`The data was empty: restored the copy of ${newest}`);
  } catch (error) {
    console.error(`Could not restore the backup: ${error.message}`);
  }
};

/** Makes today's copy now and refreshes it every hour; the copies of other days do not change. */
exports.start = (dataDir, backupDir) => {
  let last = null;
  let failed = false;

  function run() {
    const today = new Date().toISOString().slice(0, 10);
    const target = path.join(backupDir, today);
    const partial = `${target}.parte`;
    try {
      const present = FILES.filter((name) => fs.existsSync(path.join(dataDir, name)));
      if (present.length) {
        fs.rmSync(partial, { recursive: true, force: true });
        fs.mkdirSync(partial, { mode: 0o700 });
        for (const name of present) {
          fs.copyFileSync(path.join(dataDir, name), path.join(partial, name));
          fs.chmodSync(path.join(partial, name), 0o600);
        }
        fs.rmSync(target, { recursive: true, force: true });
        fs.renameSync(partial, target); // only whole copies get the final name
        if (last !== today) console.log(`Backup of ${today} made (${present.length} files)`);
      }
      for (const old of copies(backupDir).slice(0, -KEEP)) fs.rmSync(path.join(backupDir, old), { recursive: true, force: true });
      last = copies(backupDir).pop() || null;
      failed = false;
    } catch (error) {
      failed = true;
      console.error(`Backup failed: ${error.message}`);
    }
  }

  if (backupDir) {
    run();
    setInterval(run, CHECK_MS).unref();
  }
  return { state: () => ({ ultimo: last, falhou: failed, ligado: Boolean(backupDir) }) };
};
