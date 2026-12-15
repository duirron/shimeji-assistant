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
      sessionStorage.setItem('bilhete', ticket); // only this tab: F5 comes back to the same session
      $('nome').textContent = message.computador;
      document.title = `${message.computador} - acesso remoto`;
      notice(`Chamando ${message.computador}...`, false);
      break;
    case 'monitores': showMonitors(message); break;
    case 'cursor': canvas.style.cursor = controlling ? message.s : 'default'; break;
    case 'pong': $('ms').textContent = `${Math.round(performance.now() - message.q)} ms`; break;
    case 'clip':
      navigator.clipboard?.writeText(message.s).then(() => flash('Copiado para cá'), () => flash('O navegador não deixou copiar'));
      break;
    case 'aviso': notice(message.s, false); break;
    case 'caiu': notice(message.s, true); break;
    case 'erro': ended = Boolean(message.fim); notice(message.s, true); break;
  }
}

let flashTimer;
function flash(text) {
  const name = $('nome');
  clearTimeout(flashTimer);
  name.dataset.nome ||= name.textContent;
  name.textContent = text;
  flashTimer = setTimeout(() => { name.textContent = name.dataset.nome; delete name.dataset.nome; }, 1500);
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
    if (canvas.width !== width || canvas.height !== height) { canvas.width = width; canvas.height = height; }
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
canvas.addEventListener('pointermove', (event) => {
  if (!controlling) return;
  if (!nextMove) requestAnimationFrame(() => { if (nextMove) send({ t: 'm', ...nextMove }); nextMove = null; });
  nextMove = place(event);
});

function button(event, down) {
  if (!controlling || event.button > 2) return;
  event.preventDefault();
  nextMove = null;
  if (down) {
    canvas.setPointerCapture(event.pointerId);
    if (event.pointerType !== 'touch') stage.focus(); // a touch keeps the phone's keyboard open
  }
  send({ t: 'b', b: event.button, d: down, ...place(event) });
}
canvas.addEventListener('pointerdown', (event) => button(event, true));
canvas.addEventListener('pointerup', (event) => button(event, false));
canvas.addEventListener('pointercancel', (event) => button(event, false));
canvas.addEventListener('contextmenu', (event) => event.preventDefault());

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
  send({ t: 'cola', s: event.clipboardData.getData('text/plain') });
});

function typed() {
  if (hidden.value) send({ t: 'x', s: hidden.value });
  hidden.value = '';
}
hidden.addEventListener('input', (event) => { if (!event.isComposing) typed(); });
hidden.addEventListener('compositionend', typed);

// ---------------------------------------------------------------- toolbar

function toggle(id, change) {
  $(id).onclick = () => {
    const on = $(id).getAttribute('aria-pressed') !== 'true';
    $(id).setAttribute('aria-pressed', String(on));
    change(on);
    stage.focus();
  };
}
toggle('ajuste', (on) => { fitting = on; stage.classList.toggle('ajustado', fitting); });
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
  if (target.id !== 'teclado') stage.focus();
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
