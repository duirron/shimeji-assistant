// The remote desktop page. Frames come as binary messages with the pieces of the screen that
// changed; mouse, keys and clipboard go as small JSON messages. See remote.js (the hub) and
// RemoteHost.java (the computer being seen).
'use strict';

const $ = (id) => document.getElementById(id);
const canvas = $('tela');
const context = canvas.getContext('2d', { alpha: false });
const stage = $('palco');

let ticket = location.hash.slice(1) || sessionStorage.getItem('bilhete') || '';
history.replaceState(null, '', location.pathname); // the ticket does not stay in the address bar
let socket = null;
let fileKey = ''; // lets this page pass the files that are copied and pasted
let pasting = false;
let controlling = true;
let fitting = true;
let ended = false;
let retries = 0;
let painting = Promise.resolve();

function send(message) {
  if (socket && socket.readyState === WebSocket.OPEN) socket.send(JSON.stringify(message));
}

function notice(text, again) {
  $('aviso').hidden = !text;
  if (text) $('aviso').firstElementChild.textContent = text;
  $('denovo').hidden = !again;
}

function connect() {
  if (!ticket) return notice('Este acesso expirou. Abra a tela de novo pelo painel ou pelo Aizen.', false);
  ended = false;
  notice('Conectando...', false);
  const mine = new WebSocket(`${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws/ver`);
  socket = mine;
  mine.binaryType = 'arraybuffer';
  mine.onopen = () => { mine.send(JSON.stringify({ bilhete: ticket })); };
  mine.onmessage = (event) => {
    if (mine !== socket) return;
    if (typeof event.data === 'string') control(JSON.parse(event.data));
    else painting = painting.then(() => paint(event.data)).catch(() => send({ t: 'tudo' }));
  };
  mine.onclose = () => {
    if (mine !== socket) return;
    held.clear();
    $('ms').textContent = '';
    if (ended) return;
    if (retries++ < 5) {
      notice('A conexão caiu. Conectando de novo...', false);
      setTimeout(connect, 800 * retries);
    } else notice('Sem conexão com o servidor.', true);
  };
}

$('denovo').onclick = () => {
  retries = 0;
  const old = socket;
  socket = null;
  old?.close();
  connect();
};

function control(message) {
  switch (message.t) {
    case 'sessao':
      ticket = message.retomar;
      fileKey = message.arquivos;
      sessionStorage.setItem('bilhete', ticket); // only this tab: F5 comes back to the same session
      $('nome').textContent = message.computador;
      document.title = `${message.computador} - acesso remoto`;
      notice(`Chamando ${message.computador}...`, false);
      break;
    case 'monitores': showMonitors(message); break;
    case 'cursor': canvas.style.cursor = controlling ? message.s : 'default'; break;
    case 'pong': $('ms').textContent = `${Math.round(performance.now() - message.q)} ms`; break;
    case 'clip': copied(message); break;
    case 'colou':
      pasting = false;
      flash(message.erro || (message.colado ? 'Arquivos colados' : 'Os arquivos chegaram lá: aperte Ctrl+V'), 5000);
      break;
    case 'recado': flash(message.s, 8000); break;
    case 'aviso': notice(message.s, false); break;
    case 'caiu': notice(message.s, true); break;
    case 'erro': ended = Boolean(message.fim); notice(message.s, true); break;
  }
}

let flashTimer;
function flash(text, time = 1500) {
  const name = $('nome');
  clearTimeout(flashTimer);
  name.dataset.nome ||= name.textContent;
  name.textContent = text;
  flashTimer = setTimeout(() => { name.textContent = name.dataset.nome; delete name.dataset.nome; }, time);
}

function showMonitors({ lista, atual }) {
  const box = $('monitores');
  box.replaceChildren(...lista.map((m, i) => {
    const button = document.createElement('button');
    button.textContent = `Monitor ${i + 1}`;
    button.title = `${m.w} x ${m.h}${m.p ? ' (principal)' : ''}`;
    button.setAttribute('aria-pressed', String(i === atual));
    button.onclick = () => { send({ t: 'monitor', i }); stage.focus(); };
    return button;
  }));
  box.hidden = lista.length < 2;
}

/** u32 number, u16 width, u16 height, u16 pieces; each: u16 x, y, w, h, u32 bytes, the JPEG. Big endian. */
async function paint(buffer) {
  const view = new DataView(buffer);
  const number = view.getUint32(0);
  const width = view.getUint16(4);
  const height = view.getUint16(6);
  const pieces = [];
  let at = 10;
  for (let i = view.getUint16(8); i > 0; i--) {
    const size = view.getUint32(at + 8);
    pieces.push({ x: view.getUint16(at), y: view.getUint16(at + 2), data: new Uint8Array(buffer, at + 12, size) });
    at += 12 + size;
  }
  try {
    const images = await Promise.all(pieces.map((p) => createImageBitmap(new Blob([p.data], { type: 'image/jpeg' }))));
    if (canvas.width !== width || canvas.height !== height) { canvas.width = width; canvas.height = height; show(); }
    images.forEach((image, i) => { context.drawImage(image, pieces[i].x, pieces[i].y); image.close(); });
    if (!$('aviso').hidden) { notice('', false); retries = 0; stage.focus(); }
  } finally {
    send({ t: 'ok', n: number }); // the computer sends the next ones at the pace they are shown
  }
}

setInterval(() => send({ t: 'ping', q: performance.now() }), 1000);

// ---------------------------------------------------------------- mouse

function place(event) {
  const box = canvas.getBoundingClientRect();
  const inside = (v) => Math.max(0, Math.min(1, v));
  return { x: +inside((event.clientX - box.left) / box.width).toFixed(5), y: +inside((event.clientY - box.top) / box.height).toFixed(5) };
}

let nextMove = null;
function move(event) {
  if (!controlling) return;
  if (!nextMove) requestAnimationFrame(() => { if (nextMove) send({ t: 'm', ...nextMove }); nextMove = null; });
  nextMove = place(event);
}
canvas.addEventListener('pointermove', (event) => { if (event.pointerType !== 'touch') move(event); });

function button(event, down) {
  if (!controlling || event.button > 2) return;
  event.preventDefault();
  nextMove = null;
  if (down) {
    canvas.setPointerCapture(event.pointerId);
    stage.focus();
  }
  send({ t: 'b', b: event.button, d: down, ...place(event) });
}
for (const [name, down] of [['pointerdown', true], ['pointerup', false], ['pointercancel', false]]) {
  canvas.addEventListener(name, (event) => { if (event.pointerType !== 'touch') button(event, down); });
}
stage.addEventListener('contextmenu', (event) => event.preventDefault());

let wheelX = 0;
let wheelY = 0;
stage.addEventListener('wheel', (event) => {
  if (!controlling) return; // only looking: the wheel scrolls the page at real size
  event.preventDefault();
  const unit = event.deltaMode === 1 ? 40 : event.deltaMode === 2 ? 400 : 1.2;
  wheelX += event.deltaX * unit;
  wheelY -= event.deltaY * unit;
  const x = Math.trunc(wheelX);
  const y = Math.trunc(wheelY);
  wheelX -= x;
  wheelY -= y;
  if (x || y) send({ t: 'w', x, y });
}, { passive: false });

// ---------------------------------------------------------------- fingers
// Two fingers: zoom and move around. One finger: a tap clicks; a drag moves around when zoomed in and
// drags the mouse when not; holding and then dragging always drags; holding and letting go is the right button.

let zoom = 1;
let left = 0; // of the picture inside the stage, when zoomed in
let top_ = 0;

/** Puts the picture where it belongs: no empty border on a side while there is picture left to show. */
function show() {
  if (zoom === 1) canvas.style.transform = '';
  else {
    const fit = (at, size, room) => (size <= room ? (room - size) / 2 : Math.min(0, Math.max(room - size, at)));
    left = fit(left, canvas.offsetWidth * zoom, stage.clientWidth);
    top_ = fit(top_, canvas.offsetHeight * zoom, stage.clientHeight);
    canvas.style.transform = `translate(${left - canvas.offsetLeft}px, ${top_ - canvas.offsetTop}px) scale(${zoom})`;
  }
  $('zoom').textContent = zoom === 1 ? 'Zoom' : 'Tirar zoom';
  $('zoom').setAttribute('aria-pressed', String(zoom !== 1));
}

/** Zooms keeping under (toX, toY) the point of the picture that was under (fromX, fromY). */
function zoomTo(value, fromX, fromY, toX = fromX, toY = fromY) {
  if (!fitting) $('ajuste').click();
  const room = stage.getBoundingClientRect();
  const box = canvas.getBoundingClientRect();
  const next = value < 1.05 ? 1 : Math.min(10, value);
  left = toX - room.left - (fromX - box.left) * next / zoom;
  top_ = toY - room.top - (fromY - box.top) * next / zoom;
  zoom = next;
  show();
}

const fingers = new Map();
let gesture = ''; // '', 'toque' (not known yet), 'segurando', 'mouse', 'mover', 'zoom', 'fim'
let first = null;
let holding;
let pinch = null;

function middle() {
  const [a, b] = [...fingers.values()];
  return { x: (a.clientX + b.clientX) / 2, y: (a.clientY + b.clientY) / 2, far: Math.max(1, Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY)) };
}

function press(event, number, down) {
  if (!controlling) return;
  nextMove = null;
  send({ t: 'b', b: number, d: down, ...place(event) });
}

stage.addEventListener('pointerdown', (event) => {
  if (event.pointerType !== 'touch' || $('aviso').contains(event.target)) return;
  stage.setPointerCapture(event.pointerId);
  fingers.set(event.pointerId, event);
  clearTimeout(holding);
  if (fingers.size === 1) {
    first = event;
    gesture = 'toque';
    holding = setTimeout(() => { gesture = 'segurando'; navigator.vibrate?.(20); }, 450);
  } else if (fingers.size === 2) {
    if (gesture === 'mouse') press(first, 0, false);
    gesture = 'zoom';
    pinch = { ...middle(), zoom };
  }
});

stage.addEventListener('pointermove', (event) => {
  const before = fingers.get(event.pointerId);
  if (!before) return;
  fingers.set(event.pointerId, event);
  if (gesture === 'zoom' && fingers.size === 2) {
    const now = middle();
    // The spread is measured from the start, so that small steps do not add up to an error
    zoomTo(pinch.zoom * now.far / pinch.far, pinch.x, pinch.y, now.x, now.y);
    pinch.x = now.x;
    pinch.y = now.y;
    return;
  }
  if ((gesture === 'toque' || gesture === 'segurando') && Math.hypot(event.clientX - first.clientX, event.clientY - first.clientY) > 10) {
    clearTimeout(holding);
    if (gesture === 'toque' && (zoom > 1 || !controlling)) gesture = 'mover';
    else { gesture = 'mouse'; press(first, 0, true); }
  }
  if (gesture === 'mover' && zoom > 1) {
    left += event.clientX - before.clientX;
    top_ += event.clientY - before.clientY;
    show();
  } else if (gesture === 'mouse') { first = event; move(event); }
});

function lift(event) {
  if (!fingers.delete(event.pointerId)) return;
  clearTimeout(holding);
  const tapped = event.type === 'pointerup' && (gesture === 'toque' || gesture === 'segurando');
  if (gesture === 'mouse') press(event.type === 'pointerup' ? event : first, 0, false);
  else if (tapped && canvas.contains(document.elementFromPoint(first.clientX, first.clientY))) {
    const number = gesture === 'toque' ? 0 : 2;
    press(first, number, true);
    press(first, number, false);
  }
  gesture = fingers.size ? 'fim' : ''; // the finger that is left after a zoom does nothing
}
stage.addEventListener('pointerup', lift);
stage.addEventListener('pointercancel', lift);
new ResizeObserver(show).observe(stage);

$('zoom').onclick = () => {
  const room = stage.getBoundingClientRect();
  if (zoom !== 1) zoomTo(1, 0, 0);
  else zoomTo(2.5, room.left + room.width / 2, room.top + room.height / 2);
};

// ---------------------------------------------------------------- keyboard

const held = new Set();

function key(code, down) {
  if (down) held.add(code); else held.delete(code);
  send({ t: 'k', c: code, d: down });
}

function releaseAll() {
  held.clear();
  send({ t: 'solta' });
}

const hidden = $('digitar');
let pasteKey = false;

window.addEventListener('keydown', (event) => {
  if (!controlling || $('barra').contains(event.target)) return;
  // The phone's keyboard: letters arrive through the hidden field's input event
  if (event.target === hidden && (event.isComposing || !event.code || event.key.length === 1)) return;
  // Ctrl+V: what was copied here goes along (see the paste event)
  if (event.code === 'KeyV' && event.ctrlKey && !event.altKey && !event.shiftKey && !event.metaKey) { pasteKey = true; return; }
  event.preventDefault();
  if (event.code) key(event.code, true);
  if ((event.code === 'KeyC' || event.code === 'KeyX') && event.ctrlKey && !event.altKey) send({ t: 'copiou' });
});
window.addEventListener('keyup', (event) => {
  if (held.has(event.code)) { event.preventDefault(); key(event.code, false); }
});
window.addEventListener('blur', releaseAll);
document.addEventListener('visibilitychange', () => { if (document.hidden) releaseAll(); });

document.addEventListener('paste', (event) => {
  if (!controlling || !pasteKey) return;
  pasteKey = false;
  event.preventDefault();
  const files = [...event.clipboardData.files];
  const text = event.clipboardData.getData('text/plain');
  if (text || !files.length) send({ t: 'cola', s: text });
  // A copied picture comes with this name; a file copied from a folder has its own
  else if (files.length === 1 && files[0].name === 'image.png' && files[0].size < 7e6) sendPicture(files[0]);
  else sendFiles(files);
});

async function sendPicture(blob) {
  const bytes = new Uint8Array(await blob.arrayBuffer());
  let text = '';
  for (let i = 0; i < bytes.length; i += 32768) text += String.fromCharCode(...bytes.subarray(i, i + 32768));
  send({ t: 'colaimg', s: btoa(text) });
}

/** To the computer being seen, by the server; there they are pasted where the cursor is. */
async function sendFiles(files) {
  if (pasting) return flash('Espere os outros arquivos terminarem', 3000);
  pasting = true;
  const start = performance.now();
  const ids = [];
  try {
    for (const file of files) {
      flash(`Mandando ${file.name}...`, 600000);
      const answer = await fetch(`/tela/arquivo?uso=colar&nome=${encodeURIComponent(file.name)}`, {
        method: 'POST', headers: { 'X-Sessao': fileKey, 'Content-Type': 'application/octet-stream' }, body: file,
      });
      const result = await answer.json();
      if (!result.ok) throw new Error(result.resposta);
      ids.push(result.id);
    }
    flash('Colando lá...', 600000);
    send({ t: 'colaarq', ids, tecla: performance.now() - start < 15000 });
  } catch (error) {
    pasting = false;
    flash(error instanceof TypeError ? 'Não consegui mandar. Se for uma pasta, mande em um zip.' : error.message, 6000);
  }
}

stage.addEventListener('dragover', (event) => event.preventDefault());
stage.addEventListener('drop', (event) => {
  event.preventDefault();
  if (controlling && event.dataTransfer.files.length) sendFiles([...event.dataTransfer.files]);
});

/** Something was copied there: text and pictures go to this clipboard, files are downloaded. */
async function copied(message) {
  try {
    if (message.arquivos) {
      for (const file of message.arquivos) {
        flash(`Baixando ${file.nome}...`, 600000);
        const answer = await fetch(`/tela/arquivo/${file.id}`, { headers: { 'X-Sessao': fileKey } });
        if (!answer.ok) throw new Error('missing');
        const link = document.createElement('a');
        link.href = URL.createObjectURL(await answer.blob());
        link.download = file.nome;
        link.click();
        setTimeout(() => URL.revokeObjectURL(link.href), 60000);
      }
      flash(message.arquivos.length === 1 ? 'O arquivo está em Downloads' : 'Os arquivos estão em Downloads', 5000);
    } else if (message.img) {
      const image = await createImageBitmap(new Blob([Uint8Array.from(atob(message.img), (c) => c.charCodeAt(0))]));
      const paper = new OffscreenCanvas(image.width, image.height); // it may be a JPEG, and browsers only take PNG
      paper.getContext('2d').drawImage(image, 0, 0);
      await navigator.clipboard.write([new ClipboardItem({ 'image/png': await paper.convertToBlob() })]);
      flash('Imagem copiada para cá');
    } else {
      await navigator.clipboard.writeText(message.s);
      flash('Copiado para cá');
    }
  } catch {
    flash(message.arquivos ? 'Os arquivos não vieram' : 'O navegador não deixou copiar', 4000);
  }
}

function typed() {
  const text = hidden.value;
  hidden.value = '';
  if (!text) return;
  // Ctrl, Alt or Win held by the bar of keys, and a letter typed: that is a shortcut (Ctrl+C, Win+E...)
  const code = /^[a-z]$/i.test(text) ? `Key${text.toUpperCase()}` : /^\d$/.test(text) ? `Digit${text}` : text === ' ' ? 'Space' : '';
  if (latched.size && code) return pressKey(code);
  if (latched.size) letGo();
  send({ t: 'x', s: text });
}
hidden.addEventListener('input', (event) => { if (!event.isComposing) typed(); });
hidden.addEventListener('compositionend', typed);

// ---------------------------------------------------------------- the bar of special keys
// Ctrl, Alt, Shift and Win stay pressed until the next key, as in AnyDesk: Ctrl, then C, is Ctrl+C.

const latched = new Set();
const bar = $('teclas');

function letGo() {
  latched.clear();
  for (const one of bar.querySelectorAll('[data-mod]')) one.setAttribute('aria-pressed', 'false');
}

function pressKey(code) {
  if (!controlling) return flash('Ligue "Controlando" para mandar teclas');
  const keys = [...latched, code];
  letGo();
  send({ t: 'c', k: keys });
  if ((code === 'KeyC' || code === 'KeyX') && keys.includes('ControlLeft')) send({ t: 'copiou' });
}

// The finger on the bar does not take the keyboard away from the phone
bar.addEventListener('pointerdown', (event) => event.preventDefault());
bar.addEventListener('click', (event) => {
  const target = event.target.closest('button');
  if (!target) return;
  if (target.dataset.mod) {
    const code = target.dataset.mod;
    if (latched.has(code)) {
      latched.delete(code);
      target.setAttribute('aria-pressed', 'false');
      if (code === 'MetaLeft' && !latched.size) pressKey(code); // Win twice: the Start menu
    } else {
      latched.add(code);
      target.setAttribute('aria-pressed', 'true');
    }
  } else if (target.dataset.k) pressKey(target.dataset.k);
  else if (target.dataset.rolar && controlling) send({ t: 'w', x: 0, y: Number(target.dataset.rolar) });
});
$('abrirteclado').onclick = () => (document.activeElement === hidden ? hidden.blur() : hidden.focus());
hidden.addEventListener('focus', () => $('abrirteclado').setAttribute('aria-pressed', 'true'));
hidden.addEventListener('blur', () => $('abrirteclado').setAttribute('aria-pressed', 'false'));
$('mostrarteclas').onclick = () => {
  const shown = getComputedStyle(bar).display !== 'none';
  bar.classList.toggle('desligada', shown);
  bar.classList.toggle('ligada', !shown);
};

// ---------------------------------------------------------------- toolbar

function toggle(id, change) {
  $(id).onclick = () => {
    const on = $(id).getAttribute('aria-pressed') !== 'true';
    $(id).setAttribute('aria-pressed', String(on));
    change(on);
    stage.focus();
  };
}
toggle('ajuste', (on) => { zoom = 1; show(); fitting = on; stage.classList.toggle('ajustado', fitting); });
toggle('controle', (on) => {
  if (!on) releaseAll();
  controlling = on;
  $('controle').textContent = on ? 'Controlando' : 'Só olhando';
  canvas.style.cursor = 'default';
});
$('qualidade').onchange = (event) => { send({ t: 'qualidade', s: event.target.value }); stage.focus(); };
$('cheia').onclick = async () => {
  if (document.fullscreenElement) return document.exitFullscreen();
  await document.documentElement.requestFullscreen();
  navigator.keyboard?.lock?.().catch(() => {});
  stage.focus();
};
document.addEventListener('fullscreenchange', () => {
  const full = Boolean(document.fullscreenElement);
  $('cheia').textContent = full ? 'Sair da tela cheia (segure Esc)' : 'Tela cheia';
  if (!full) navigator.keyboard?.unlock?.();
});
$('acoes').addEventListener('click', (event) => {
  const target = event.target.closest('.menu button');
  if (!target) return;
  $('acoes').open = false;
  if (target.id !== 'teclado' && target.id !== 'mostrarteclas') stage.focus();
  if (target.dataset.teclas) send({ t: 'c', k: target.dataset.teclas.split(' ') });
  if (target.dataset.acao === 'travar' && confirm('Travar o computador? Para destravar, alguém precisa digitar a senha do Windows lá: daqui não dá.')) {
    send({ t: 'travar' });
  }
});
$('colar').onclick = () => navigator.clipboard.readText().then((s) => send({ t: 'cola', s, tecla: true }), () => flash('O navegador não deixou ler'));
$('copiar').onclick = () => send({ t: 'copia' });
$('teclado').onclick = () => hidden.focus();
stage.addEventListener('pointerdown', () => { $('acoes').open = false; });

connect();
