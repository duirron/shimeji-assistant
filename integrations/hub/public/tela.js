// The remote desktop page. Frames come as binary messages with the pieces of the screen that
// changed; mouse, keys and clipboard go as small JSON messages. See remote.js (the hub) and
// RemoteHost.java (the computer being seen).
//
// Everything between this page and the computer is sealed with a key of this connection only
// (P-256 agreement, HKDF-SHA256, AES-256-GCM with a counter: E2E.Session in the Aizen). The hub
// passes it along without reading it; in the open come only its own words (sessao, erro, caiu).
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

// ---- the encryption of the connection
const encoder = new TextEncoder();
const decoder = new TextDecoder();
const bytesOf = (base64) => Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
const base64Of = (bytes) => btoa(String.fromCharCode(...new Uint8Array(bytes)));
function counter(number) {
  const iv = new Uint8Array(12);
  new DataView(iv.buffer).setBigUint64(4, number);
  return iv;
}

/** A fresh key pair for this connection; its public half is sent in the open. */
async function offer(mine) {
  mine.pair = await crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, false, ['deriveBits']);
  mine.publicKey = new Uint8Array(await crypto.subtle.exportKey('raw', mine.pair.publicKey));
  if (mine.readyState === WebSocket.OPEN) mine.send(JSON.stringify({ t: 'chave', e: base64Of(mine.publicKey) }));
}

/** The computer answered with its key: from now on all is sealed, both ways. */
async function agree(mine, theirs) {
  const hostKey = bytesOf(theirs);
  const them = await crypto.subtle.importKey('raw', hostKey, { name: 'ECDH', namedCurve: 'P-256' }, false, []);
  const secret = await crypto.subtle.deriveBits({ name: 'ECDH', public: them }, mine.pair.privateKey, 256);
  const label = encoder.encode('aizen tela v1');
  const salt = await crypto.subtle.digest('SHA-256', new Uint8Array([...label, ...hostKey, ...mine.publicKey]));
  const base = await crypto.subtle.importKey('raw', secret, 'HKDF', false, ['deriveKey']);
  const key = (info, use) => crypto.subtle.deriveKey({ name: 'HKDF', hash: 'SHA-256', salt, info: encoder.encode(info) }, base,
    { name: 'AES-GCM', length: 256 }, false, [use]);
  mine.receiveKey = await key('host para quem ve', 'decrypt');
  mine.sendKey = await key('quem ve para host', 'encrypt');
  clearTimeout(mine.oldHost);
}

/** In the order they were sent: each message takes the next number. */
function send(message) {
  const mine = socket;
  if (!mine || mine.readyState !== WebSocket.OPEN || !mine.sendKey) return; // before the key nobody would read it
  const iv = counter(mine.sent++);
  const plain = new Uint8Array([0, ...encoder.encode(JSON.stringify(message))]);
  mine.outbox = mine.outbox.then(async () => {
    const sealed = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, mine.sendKey, plain);
    if (mine.readyState === WebSocket.OPEN) mine.send(sealed);
  });
}

/** A sealed message of the computer, opened in the order it came. A changed one ends the connection. */
function arrived(mine, data) {
  if (!mine.keyed) return; // before the computer's key: from the page that was here before
  const iv = counter(mine.received++);
  mine.inbox = mine.inbox.then(async () => {
    let opened;
    try {
      opened = new Uint8Array(await crypto.subtle.decrypt({ name: 'AES-GCM', iv }, mine.receiveKey, data));
    } catch {
      ended = true;
      mine.close();
      notice('A conexão não confere (algo mudou no caminho). Por segurança, fechei.', true);
      return;
    }
    if (mine !== socket) return;
    if (opened[0] === 0) control(JSON.parse(decoder.decode(opened.subarray(1))));
    else painting = painting.then(() => paint(opened.buffer.slice(1))).catch(() => send({ t: 'tudo' }));
  });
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
  mine.outbox = Promise.resolve();
  mine.inbox = Promise.resolve();
  mine.onopen = () => {
    mine.send(JSON.stringify({ bilhete: ticket }));
    offer(mine).catch(() => notice('Este navegador não tem a criptografia necessária. Atualize o navegador.', false));
  };
  mine.onmessage = (event) => {
    if (mine !== socket) return;
    if (typeof event.data !== 'string') return arrived(mine, event.data);
    const message = JSON.parse(event.data);
    if (message.t === 'chave') {
      // The numbers start now; what comes next waits in line for the key to be ready
      mine.keyed = true;
      mine.sent = 0n;
      mine.received = 0n;
      mine.inbox = mine.inbox.then(() => agree(mine, message.e)).catch(() => mine.close());
      return;
    }
    // In the open, only the hub's own words: anything else could have been written on the way
    if (['sessao', 'erro', 'caiu'].includes(message.t)) control(message);
    if (message.t === 'sessao') {
      mine.oldHost = setTimeout(() => {
        if (!mine.receiveKey && mine === socket) notice('O Aizen de lá precisa da versão nova (com cifra). Ele atualiza sozinho em instantes: tente de novo.', true);
      }, 20000);
    }
  };
  mine.onclose = () => {
    if (mine !== socket) return;
    held.clear();
    $('ms').textContent = '';
    $('sinal').dataset.nivel = '';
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
      $('painel-nome').textContent = message.computador;
      document.title = `${message.computador} - acesso remoto`;
      notice(`Chamando ${message.computador}...`, false);
      break;
    case 'monitores': showMonitors(message); break;
    case 'cursor':
      canvas.style.cursor = controlling ? message.s : 'default';
      arrow.dataset.forma = message.s;
      break;
    case 'pos':
      if (performance.now() > ledUntil) { there = { x: message.x, y: message.y }; drawArrow(); }
      break;
    case 'pong': answer = Math.round(performance.now() - message.q); showStats(); break;
    case 'clip': copied(message); break;
    case 'colou':
      pasting = false;
      flash(message.erro || (message.colado ? 'Arquivos colados' : 'Os arquivos chegaram lá: aperte Ctrl+V'), 5000);
      break;
    case 'recado': flash(message.s, 8000); break;
    case 'aviso': notice(message.s, false); break;
    case 'caiu': notice(message.s, true); break;
    case 'erro': ended = Boolean(message.fim); notice(message.s, true); break;
    case 'permissoes': permitted(message); break;
    case 'protecao':
      for (const id of ['preta', 'bloqueio', 'travarsair']) $(id).setAttribute('aria-pressed', String(Boolean(message[id])));
      break;
    case 'pasta': showFolder(message); break;
    case 'baixou': brought(message); break;
    case 'recebeu': received(message); break;
  }
}

/** What the person there lets this page do. */
let mayControl = true;
function permitted({ controle, arquivos, area }) {
  const before = mayControl;
  mayControl = controle;
  const button = $('controle');
  button.disabled = !controle;
  button.title = controle ? 'Desligue para só olhar, sem mexer por engano' : 'Quem está lá só deixou ver';
  if (!controle && controlling) setControl(false);
  if (controle && !before) setControl(true);
  if (!controle && before) flash('Quem está lá só deixou ver', 5000);
  for (const id of ['preta', 'bloqueio', 'travarsair']) $(id).disabled = !controle;
  for (const id of ['colar', 'copiar']) $(id).disabled = !controle || !area;
  $('arquivos').disabled = !arquivos;
  $('arquivos').title = arquivos ? 'Pegar e mandar arquivos, nas pastas de lá' : 'Quem está lá não deixou mexer nos arquivos';
  if (!arquivos) $('painel').hidden = true;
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
  box.querySelector('.lista').replaceChildren(...lista.map((m, i) => {
    const button = document.createElement('button');
    button.textContent = `Monitor ${i + 1}${m.p ? ' (principal)' : ''}`;
    button.title = `${m.w} × ${m.h}`;
    button.setAttribute('aria-pressed', String(i === atual));
    button.onclick = () => send({ t: 'monitor', i });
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
  frames++;
  bytes += buffer.byteLength;
  try {
    const images = await Promise.all(pieces.map((p) => createImageBitmap(new Blob([p.data], { type: 'image/jpeg' }))));
    if (canvas.width !== width || canvas.height !== height) { canvas.width = width; canvas.height = height; show(); }
    images.forEach((image, i) => { context.drawImage(image, pieces[i].x, pieces[i].y); image.close(); });
    if (!$('aviso').hidden) { notice('', false); retries = 0; stage.focus(); }
  } finally {
    send({ t: 'ok', n: number }); // the computer sends the next ones at the pace they are shown
  }
}

setInterval(() => {
  send({ t: 'ping', q: performance.now() });
  perSecond = { frames, bytes };
  frames = 0;
  bytes = 0;
}, 1000);

// ---------------------------------------------------------------- how the connection is doing

let answer = 0;
let frames = 0;
let bytes = 0;
let perSecond = { frames: 0, bytes: 0 };
let details = localStorage.getItem('detalhes') === '1';

/** A dot and a word for how it is going (the numbers only in the details), as RustDesk does. */
function showStats() {
  const rate = perSecond.bytes < 1e6 ? `${Math.round(perSecond.bytes / 1000)} kB/s` : `${(perSecond.bytes / 1e6).toFixed(1).replace('.', ',')} MB/s`;
  const all = `${answer} ms, ${perSecond.frames} quadros/s, ${rate}, ${canvas.width} × ${canvas.height}`;
  const level = answer < 120 ? 'boa' : answer < 300 ? 'media' : 'fraca';
  const word = { boa: 'Conexão boa', media: 'Conexão média', fraca: 'Conexão fraca' }[level];
  $('sinal').dataset.nivel = level;
  $('ms').textContent = details ? all : '';
  $('sinal').title = `${word}: ${all}. Clique para ${details ? 'esconder' : 'ver'} os números.`;
}

// ---------------------------------------------------------------- mouse

function place(event) {
  const box = canvas.getBoundingClientRect();
  const inside = (v) => Math.max(0, Math.min(1, v));
  return { x: +inside((event.clientX - box.left) / box.width).toFixed(5), y: +inside((event.clientY - box.top) / box.height).toFixed(5) };
}

let nextMove = null;
function moveTo(point) {
  if (!controlling) return;
  if (!nextMove) requestAnimationFrame(() => { if (nextMove) send({ t: 'm', ...nextMove }); nextMove = null; });
  nextMove = point;
}
const move = (event) => moveTo(place(event));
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

// ---------------------------------------------------------------- the mouse there
// The picture does not have the mouse in it: where it is comes apart, and it is drawn here, as RustDesk does.
// On the phone it shows where a tap goes; on the computer it can be asked for from the menu.

const arrow = $('seta');
let there = { x: -1, y: -1 }; // where the mouse is, 0 to 1 of the picture; -1 hidden or on another monitor
let ledUntil = 0; // the touchpad leads it for a moment: what comes back from there is older
let showArrow = localStorage.getItem('seta') ? localStorage.getItem('seta') === '1' : matchMedia('(pointer: coarse)').matches;
let touchpad = localStorage.getItem('touchpad') === '1';
const padding = () => touchpad && controlling;

function drawArrow() {
  if (!(showArrow || padding()) || there.x < 0) { arrow.hidden = true; return; }
  const box = canvas.getBoundingClientRect();
  const room = stage.getBoundingClientRect();
  const x = box.left - room.left + stage.scrollLeft + there.x * box.width;
  const y = box.top - room.top + stage.scrollTop + there.y * box.height;
  arrow.style.transform = `translate(${Math.round(x)}px, ${Math.round(y)}px)`;
  arrow.hidden = false;
}
stage.addEventListener('scroll', drawArrow, { passive: true });

function setTouchpad(on) {
  touchpad = on;
  localStorage.setItem('touchpad', on ? '1' : '0');
  $('touchpad').setAttribute('aria-pressed', String(on));
  if (on && there.x < 0) there = { x: 0.5, y: 0.5 };
  drawArrow();
  if (on) flash('Touchpad ligado: o dedo leva o mouse', 3000);
}
$('touchpad').setAttribute('aria-pressed', String(touchpad));

/** The touchpad: the finger moves the mouse by how much it moved, more when the picture is small. */
function nudge(dx, dy) {
  const box = canvas.getBoundingClientRect();
  const inside = (v) => +Math.max(0, Math.min(1, v)).toFixed(5);
  if (there.x < 0) there = { x: 0.5, y: 0.5 };
  there = { x: inside(there.x + dx * 1.4 / box.width), y: inside(there.y + dy * 1.4 / box.height) };
  ledUntil = performance.now() + 600;
  follow();
  drawArrow();
  moveTo({ ...there });
}

/** Zoomed in, the picture goes along when the mouse gets near its edge. */
function follow() {
  if (zoom === 1) return;
  const box = canvas.getBoundingClientRect();
  const room = stage.getBoundingClientRect();
  const margin = Math.min(60, room.width / 6);
  const x = box.left - room.left + there.x * box.width;
  const y = box.top - room.top + there.y * box.height;
  if (x < margin) left += margin - x; else if (x > room.width - margin) left -= x - (room.width - margin);
  if (y < margin) top_ += margin - y; else if (y > room.height - margin) top_ -= y - (room.height - margin);
  show();
}

// ---------------------------------------------------------------- fingers
// Two fingers: zoom and move around; a quick tap of two fingers is the right button. Three fingers up or
// down: scroll. One finger: a tap clicks; a drag moves around when zoomed in and drags the mouse when not;
// holding and then dragging always drags; holding and letting go is the right button.
// With the touchpad on, one finger moves the mouse little by little and a tap clicks where it is.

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
  drawArrow();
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
let gesture = ''; // '', 'toque' (not known yet), 'segurando', 'mouse', 'mover', 'apontar', 'zoom', 'rolar', 'fim'
let first = null;
let holding;
let pinch = null;
let rolling = 0;

function middle() {
  const [a, b] = [...fingers.values()];
  return { x: (a.clientX + b.clientX) / 2, y: (a.clientY + b.clientY) / 2, far: Math.max(1, Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY)) };
}

const height = () => [...fingers.values()].reduce((sum, f) => sum + f.clientY, 0) / fingers.size;

/** A button where the finger is, or with the touchpad where the mouse is. */
function press(event, number, down) {
  if (!controlling) return;
  nextMove = null;
  let at = { ...there };
  if (!padding()) {
    at = place(event);
    there = at;
    ledUntil = performance.now() + 600;
    drawArrow();
  }
  send({ t: 'b', b: number, d: down, ...at });
}

function scrollBy(dy) {
  if (!controlling) return;
  wheelY += dy * 3; // the content follows the fingers, as on the phone
  const y = Math.trunc(wheelY);
  wheelY -= y;
  if (y) send({ t: 'w', x: 0, y });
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
    const now = middle();
    pinch = { ...now, zoom, startX: now.x, startY: now.y, startFar: now.far, at: performance.now(), moved: false };
  } else if (fingers.size === 3) {
    gesture = 'rolar';
    rolling = height();
  }
});

stage.addEventListener('pointermove', (event) => {
  const before = fingers.get(event.pointerId);
  if (!before) return;
  fingers.set(event.pointerId, event);
  if (gesture === 'zoom' && fingers.size === 2) {
    const now = middle();
    if (Math.abs(now.far - pinch.startFar) > 14 || Math.hypot(now.x - pinch.startX, now.y - pinch.startY) > 14) pinch.moved = true;
    // The spread is measured from the start, so that small steps do not add up to an error
    zoomTo(pinch.zoom * now.far / pinch.far, pinch.x, pinch.y, now.x, now.y);
    pinch.x = now.x;
    pinch.y = now.y;
    return;
  }
  if (gesture === 'rolar') {
    const now = height();
    scrollBy(now - rolling);
    rolling = now;
    return;
  }
  if ((gesture === 'toque' || gesture === 'segurando') && Math.hypot(event.clientX - first.clientX, event.clientY - first.clientY) > 10) {
    clearTimeout(holding);
    if (padding()) {
      if (gesture === 'segurando') { gesture = 'mouse'; press(first, 0, true); } else gesture = 'apontar';
    } else if (gesture === 'toque' && (zoom > 1 || !controlling)) gesture = 'mover';
    else { gesture = 'mouse'; press(first, 0, true); }
  }
  if (padding() && (gesture === 'apontar' || gesture === 'mouse')) nudge(event.clientX - before.clientX, event.clientY - before.clientY);
  else if (gesture === 'mover' && zoom > 1) {
    left += event.clientX - before.clientX;
    top_ += event.clientY - before.clientY;
    show();
  } else if (gesture === 'mouse') { first = event; move(event); }
});

function lift(event) {
  if (!fingers.delete(event.pointerId)) return;
  clearTimeout(holding);
  const up = event.type === 'pointerup';
  const tapped = up && (gesture === 'toque' || gesture === 'segurando');
  const onPicture = (x, y) => padding() || canvas.contains(document.elementFromPoint(x, y));
  if (gesture === 'mouse') press(up ? event : first, 0, false);
  else if (tapped && onPicture(first.clientX, first.clientY)) {
    const number = gesture === 'toque' ? 0 : 2;
    press(first, number, true);
    press(first, number, false);
  } else if (up && gesture === 'zoom' && !pinch.moved && performance.now() - pinch.at < 400 && onPicture(pinch.startX, pinch.startY)) {
    const at = { clientX: pinch.startX, clientY: pinch.startY };
    press(at, 2, true);
    press(at, 2, false);
  }
  gesture = fingers.size ? 'fim' : ''; // the fingers that are left after a zoom do nothing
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
  if (!controlling || $('barra').contains(event.target) || $('painel').contains(event.target)) return;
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

/** Up to the server, for the computer being seen. @returns the numbers of the files there */
async function upload(files, tell) {
  const ids = [];
  for (const file of files) {
    tell(`Mandando ${file.name}...`);
    // In pieces of 64 MB: behind Cloudflare a request may not pass 100 MB
    let route = `/tela/arquivo?uso=colar&nome=${encodeURIComponent(file.name)}&total=${file.size}`;
    for (let from = 0; ; ) {
      const to = Math.min(file.size, from + 64 * 1024 * 1024);
      const answer = await fetch(route, {
        method: 'POST', headers: { 'X-Sessao': fileKey, 'Content-Type': 'application/octet-stream' }, body: file.slice(from, to),
      });
      const result = await answer.json();
      if (!result.ok) throw new Error(result.resposta);
      if (!result.continua) {
        ids.push(result.id);
        break;
      }
      from = to;
      tell(`Mandando ${file.name}... ${Math.round(to * 100 / file.size)}%`);
      route = `/tela/arquivo/${encodeURIComponent(result.id)}/mais`;
    }
  }
  return ids;
}

/** Down from the server, to this browser's Downloads. */
async function download(files, tell) {
  for (const file of files) {
    tell(`Baixando ${file.nome}...`);
    const answer = await fetch(`/tela/arquivo/${file.id}`, { headers: { 'X-Sessao': fileKey } });
    if (!answer.ok) throw new Error('missing');
    const link = document.createElement('a');
    link.href = URL.createObjectURL(await answer.blob());
    link.download = file.nome;
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 60000);
  }
}

/** To the computer being seen, by the server; there they are pasted where the cursor is. */
async function sendFiles(files) {
  if (pasting) return flash('Espere os outros arquivos terminarem', 3000);
  pasting = true;
  const start = performance.now();
  try {
    const ids = await upload(files, (text) => flash(text, 600000));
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
      await download(message.arquivos, (text) => flash(text, 600000));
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
  else if (target.id === 'touchpad') setTouchpad(!touchpad);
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

const menus = [...document.querySelectorAll('.menu-botao')];

/** The menus open under their button, over the picture; one at a time. */
for (const menu of menus) {
  menu.addEventListener('toggle', () => {
    if (!menu.open) return;
    for (const other of menus) if (other !== menu) other.open = false;
    const box = menu.querySelector('summary').getBoundingClientRect();
    const list = menu.querySelector('.menu');
    list.style.top = `${Math.round(box.bottom + 8)}px`;
    list.style.left = `${Math.round(Math.max(8, Math.min(box.left, innerWidth - list.offsetWidth - 8)))}px`;
  });
  menu.addEventListener('click', (event) => {
    const target = event.target.closest('.menu button');
    if (!target || target.disabled) return;
    menu.open = false;
    if (target.id !== 'teclado' && target.id !== 'mostrarteclas') stage.focus();
    if (target.dataset.teclas) send({ t: 'c', k: target.dataset.teclas.split(' ') });
    if (target.dataset.acao === 'travar' && confirm('Travar o computador? Para destravar, alguém precisa digitar a senha do Windows lá: daqui não dá.')) {
      send({ t: 'travar' });
    }
  });
}
const closeMenus = () => { for (const menu of menus) menu.open = false; };
stage.addEventListener('pointerdown', closeMenus);
window.addEventListener('resize', closeMenus);
window.addEventListener('keydown', (event) => { if (event.key === 'Escape' && menus.some((m) => m.open)) closeMenus(); });

function toggle(id, change) {
  $(id).onclick = () => {
    const on = $(id).getAttribute('aria-pressed') !== 'true';
    $(id).setAttribute('aria-pressed', String(on));
    change(on);
    stage.focus();
  };
}
toggle('ajuste', (on) => { zoom = 1; show(); fitting = on; stage.classList.toggle('ajustado', fitting); });

function setControl(on) {
  if (!on) releaseAll();
  controlling = on;
  drawArrow();
  $('controle').setAttribute('aria-pressed', String(on));
  $('controle').querySelector('.rotulo').textContent = on ? 'Controlando' : 'Só vendo';
  canvas.style.cursor = 'default';
}
$('controle').onclick = () => { setControl(!controlling); stage.focus(); };

for (const choice of document.querySelectorAll('[data-qualidade]')) {
  choice.onclick = () => {
    for (const other of document.querySelectorAll('[data-qualidade]')) other.setAttribute('aria-pressed', String(other === choice));
    send({ t: 'qualidade', s: choice.dataset.qualidade });
  };
}

$('cheia').onclick = async () => {
  if (document.fullscreenElement) return document.exitFullscreen();
  await document.documentElement.requestFullscreen();
  navigator.keyboard?.lock?.().catch(() => {});
  stage.focus();
};
document.addEventListener('fullscreenchange', () => {
  const full = Boolean(document.fullscreenElement);
  $('cheia').querySelector('.rotulo').textContent = full ? 'Sair da tela cheia' : 'Tela cheia';
  $('cheia').title = full ? 'Ou segure Esc' : 'Em tela cheia, Alt+Tab e a tecla Windows também vão para lá (no Chrome e no Edge)';
  if (!full) navigator.keyboard?.unlock?.();
});

$('recolher').onclick = () => {
  const hide = !$('barra').classList.contains('recolhida');
  closeMenus();
  $('barra').classList.toggle('recolhida', hide);
  $('recolher').setAttribute('aria-expanded', String(!hide));
  $('recolher').title = hide ? 'Mostrar a barra' : 'Esconder a barra';
  $('recolher').querySelector('use').setAttribute('href', hide ? '#i-abrir' : '#i-recolher');
  stage.focus();
};

$('sinal').onclick = () => { $('detalhes').click(); };

// Privacy, as in RustDesk: asked here, done there; what came back is what is shown
for (const id of ['preta', 'bloqueio', 'travarsair']) {
  $(id).onclick = () => send({ t: id, on: $(id).getAttribute('aria-pressed') !== 'true' });
}

$('sair').onclick = async () => {
  const mine = socket;
  ended = true;
  send({ t: 'sair' }); // there: the black screen and the block end, and it locks if that was asked
  await mine?.outbox;
  sessionStorage.removeItem('bilhete');
  mine?.close();
  notice('Você saiu. Pode fechar esta aba.', true);
};

$('atualizar').onclick = () => { send({ t: 'tudo' }); flash('Imagem atualizada'); };
$('print').onclick = () => canvas.toBlob((blob) => {
  if (!blob) return;
  const link = document.createElement('a');
  const when = new Date().toLocaleString('sv').replace(/:/g, '-');
  link.href = URL.createObjectURL(blob);
  link.download = `${$('nome').dataset.nome || $('nome').textContent} ${when}.png`;
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 60000);
  flash('O print está em Downloads');
}, 'image/png');
function option(id, on, change) {
  $(id).setAttribute('aria-pressed', String(on));
  $(id).onclick = () => {
    const now = $(id).getAttribute('aria-pressed') !== 'true';
    $(id).setAttribute('aria-pressed', String(now));
    change(now);
  };
}
option('mostrarseta', showArrow, (on) => { showArrow = on; localStorage.setItem('seta', on ? '1' : '0'); drawArrow(); });
option('detalhes', details, (on) => { details = on; localStorage.setItem('detalhes', on ? '1' : '0'); showStats(); });
$('colar').onclick = () => navigator.clipboard.readText().then((s) => send({ t: 'cola', s, tecla: true }), () => flash('O navegador não deixou ler'));
$('copiar').onclick = () => send({ t: 'copia' });
$('teclado').onclick = () => hidden.focus();

// ---------------------------------------------------------------- the files there
// A folder of the other computer beside the picture: files taken from it come to Downloads; files
// chosen or dropped here go into it. They pass by the server sealed, as the copied ones.

const panel = $('painel');
let folder = '';
let above = '';
let asked = 0;
const chosen = new Set();
let note = ''; // said after the folder is shown again

function openFolder(path) {
  $('pasta-estado').textContent = 'Abrindo...';
  send({ t: 'pasta', p: path });
}

$('arquivos').onclick = () => {
  panel.hidden = !panel.hidden;
  $('arquivos').setAttribute('aria-pressed', String(!panel.hidden));
  if (!panel.hidden && !$('pasta-itens').children.length) openFolder(folder);
  show();
};
$('painel-fechar').onclick = () => { panel.hidden = true; $('arquivos').setAttribute('aria-pressed', 'false'); show(); stage.focus(); };
$('pasta-subir').onclick = () => openFolder(above);
$('pasta-inicio').onclick = () => openFolder('');

const sizeOf = (bytes) => (bytes < 1e3 ? `${bytes} B` : bytes < 1e6 ? `${Math.round(bytes / 1e3)} kB`
  : bytes < 1e9 ? `${(bytes / 1e6).toFixed(1).replace('.', ',')} MB` : `${(bytes / 1e9).toFixed(1).replace('.', ',')} GB`);

function icon(name) {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('class', 'ico');
  const use = document.createElementNS('http://www.w3.org/2000/svg', 'use');
  use.setAttribute('href', name);
  svg.append(use);
  return svg;
}

function showFolder(message) {
  if (message.erro) { $('pasta-estado').textContent = message.erro; return; }
  folder = message.p;
  above = message.pai || '';
  chosen.clear();
  $('pasta-onde').textContent = folder || 'Início';
  $('pasta-onde').title = folder;
  $('pasta-subir').disabled = !folder;
  $('pasta-mandar').disabled = !folder;
  $('pasta-itens').replaceChildren(...message.itens.map((item) => {
    const row = document.createElement('li');
    row.setAttribute('role', 'option');
    row.setAttribute('aria-selected', 'false');
    row.tabIndex = 0;
    row.className = item.d ? 'pasta' : 'arquivo';
    const name = document.createElement('span');
    name.textContent = item.n;
    name.title = item.n;
    const size = document.createElement('small');
    size.textContent = item.d ? '' : sizeOf(item.s);
    if (item.m) size.title = new Date(item.m).toLocaleString('pt-BR');
    row.append(icon(item.d ? '#i-pasta' : '#i-arquivo'), name, size);
    const act = () => {
      if (item.d) return openFolder(item.c);
      if (chosen.has(item.c)) chosen.delete(item.c); else chosen.add(item.c);
      row.setAttribute('aria-selected', String(chosen.has(item.c)));
      updateButtons();
    };
    row.onclick = act;
    row.ondblclick = () => { if (!item.d) { chosen.clear(); chosen.add(item.c); bring(); } };
    row.onkeydown = (event) => { if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); act(); } };
    return row;
  }));
  $('pasta-estado').textContent = note || (message.itens.length ? '' : 'Pasta vazia.');
  note = '';
  updateButtons();
}

function updateButtons() {
  $('pasta-trazer').disabled = !chosen.size;
  $('pasta-trazer').textContent = chosen.size > 1 ? `Trazer ${chosen.size} para cá` : 'Trazer para cá';
}

function bring() {
  if (!chosen.size) return;
  asked++;
  $('pasta-estado').textContent = chosen.size === 1 ? 'Pedindo o arquivo lá...' : `Pedindo ${chosen.size} arquivos lá...`;
  send({ t: 'baixa', p: [...chosen], n: asked });
}
$('pasta-trazer').onclick = bring;

async function brought(message) {
  if (message.erro) { $('pasta-estado').textContent = message.erro; return; }
  const tell = (text) => { $('pasta-estado').textContent = text; };
  try {
    await download(message.arquivos, tell);
    tell(message.arquivos.length === 1 ? 'O arquivo está em Downloads.' : `Os ${message.arquivos.length} arquivos estão em Downloads.`);
  } catch {
    tell('Os arquivos não vieram.');
  }
}

async function put(files) {
  if (!folder || !files.length) return;
  const tell = (text) => { $('pasta-estado').textContent = text; };
  try {
    const ids = await upload(files, tell);
    tell('Guardando lá...');
    asked++;
    send({ t: 'recebe', ids, p: folder, n: asked });
  } catch (error) {
    tell(error instanceof TypeError ? 'Não consegui mandar. Se for uma pasta, mande em um zip.' : error.message);
  }
}
$('pasta-mandar').onclick = () => $('pasta-escolher').click();
$('pasta-escolher').onchange = () => { put([...$('pasta-escolher').files]); $('pasta-escolher').value = ''; };
panel.addEventListener('dragover', (event) => { event.preventDefault(); panel.classList.add('solta'); });
panel.addEventListener('dragleave', () => panel.classList.remove('solta'));
panel.addEventListener('drop', (event) => {
  event.preventDefault();
  panel.classList.remove('solta');
  if (!folder) { $('pasta-estado').textContent = 'Abra uma pasta primeiro.'; return; }
  put([...event.dataTransfer.files]);
});

function received(message) {
  if (message.erro) { $('pasta-estado').textContent = message.erro; return; }
  const said = message.quantos === 1 ? 'Arquivo guardado lá.' : `${message.quantos} arquivos guardados lá.`;
  $('pasta-estado').textContent = said;
  if (message.p === folder) { note = said; send({ t: 'pasta', p: folder }); }
}

connect();
