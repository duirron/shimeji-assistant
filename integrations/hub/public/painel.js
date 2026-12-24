// The panel's page: everything it shows comes from /painel/api (panel.js in the hub).
'use strict';

const $ = (id) => document.getElementById(id);
const csrf = document.querySelector('meta[name=csrf]').content;

async function api(route, body) {
  const response = await fetch(`/painel/${route}`, {
    method: body ? 'POST' : 'GET',
    headers: { 'X-CSRF': csrf, ...(body && { 'Content-Type': 'application/json' }) },
    body: body && JSON.stringify(body),
  });
  if (response.status === 401) { location.reload(); throw new Error('signed out'); }
  return response.json();
}

/** element('li', { class: 'x' }, child, 'text'...): text is never read as HTML. */
function element(tag, attributes, ...children) {
  const node = document.createElement(tag);
  for (const [name, value] of Object.entries(attributes)) {
    if (name === 'onclick') node.onclick = value;
    else if (value === true) node.setAttribute(name, '');
    else if (value !== false) node.setAttribute(name, value);
  }
  node.append(...children.filter(Boolean));
  return node;
}

/** White drawings in a round badge, as in the Aizen's bubbles: what the answer is about. */
const ICONS = {
  computador: ['#b3205c', '<rect x="6" y="6.5" width="12" height="8.5" rx="1.5" fill="none"/><path d="M10 18.5h4M12 15v3.5"/>'],
  arquivo: ['#0f6cbd', '<path d="M8 5.5h5.5l3 3V18a.5.5 0 0 1-.5.5H8a.5.5 0 0 1-.5-.5V6a.5.5 0 0 1 .5-.5z" fill="none"/><path d="M13.5 5.5v3h3"/>'],
  trava: ['#5b3f8c', '<rect x="7" y="11" width="10" height="7.5" rx="2" fill="#fff" stroke="none"/><path d="M9 11.5V9.5a3 3 0 0 1 6 0v2" fill="none"/>'],
};

let toastTimer;
/** The bubble at the bottom. With a kind it has its icon, and the title is only the name of what it is about. */
function toast(text, { titulo = '', icone = '' } = {}) {
  const box = $('resposta');
  const words = element('span', { class: 'texto' }, titulo && element('strong', {}, titulo), element('span', {}, text));
  const [color, drawing] = ICONS[icone] || [];
  if (drawing) {
    const badge = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    badge.setAttribute('viewBox', '0 0 24 24');
    badge.setAttribute('aria-hidden', 'true');
    badge.innerHTML = `<circle cx="12" cy="12" r="12" fill="${color}"/><g stroke="#fff" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">${drawing}</g>`;
    box.replaceChildren(badge, words);
  } else box.replaceChildren(words);
  box.classList.toggle('com-titulo', Boolean(titulo));
  box.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { $('resposta').hidden = true; }, 7000);
}

const when = (time) => (time ? new Date(time).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' }) : 'nunca');

/** 20261215184500 (UTC) -> the local date and time. */
function version(number) {
  const [, y, mo, d, h, mi] = number.match(/^(\d{4})(\d\d)(\d\d)(\d\d)(\d\d)/);
  return when(Date.UTC(y, mo - 1, d, h, mi));
}

async function see(nome) {
  const tab = window.open('about:blank', '_blank'); // now, during the click, or the browser blocks it
  const reply = await api('api/tela', { nome });
  if (!reply.ok) { tab?.close(); return toast(reply.resposta, { titulo: nome, icone: 'computador' }); }
  const address = new URL(reply.endereco, location.href).href;
  if (!tab) { location.href = address; return; }
  tab.opener = null;
  tab.location.href = address;
}

async function request(nome, acao, texto) {
  toast('Pedindo...', { titulo: nome, icone: 'computador' });
  toast((await api('api/pedir', { nome, acao, texto })).resposta, { titulo: nome, icone: 'computador' });
}

async function manage(nome, acao, question) {
  if (question && !await ask(question)) return;
  await api('api/acao', { nome, acao });
  load();
}

/** A question in the page: what was written (with "campo") or true; null when given up. */
function ask({ titulo, texto, campo, botao, perigo }) {
  const box = $('dialogo');
  const [title, text, field, yes] = ['h2', 'p', 'input', 'button.principal'].map((s) => box.querySelector(s));
  title.textContent = titulo;
  text.textContent = texto || '';
  text.hidden = !texto;
  field.hidden = !campo;
  field.required = Boolean(campo);
  field.value = '';
  field.setAttribute('aria-label', titulo);
  yes.textContent = botao;
  yes.classList.toggle('perigo', Boolean(perigo));
  box.returnValue = '';
  box.showModal();
  (campo ? field : yes).focus();
  return new Promise((done) => {
    box.onclose = () => done(box.returnValue !== 'sim' ? null : campo ? field.value.trim() : true);
  });
}
// Enter in the field answers; without this it would press the first button, which gives up
$('dialogo').querySelector('input').addEventListener('keydown', (event) => {
  if (event.key !== 'Enter') return;
  event.preventDefault();
  $('dialogo').querySelector('button.principal').click();
});

function versionText(c, newest) {
  if (!c.versao) return 'Versão antiga, sem atualização automática';
  return newest && c.versao < newest ? `Versão de ${version(c.versao)}, falta atualizar` : 'Na última versão';
}

/** A computer that has the password and waits to be let in. */
function waiting(p) {
  const answer = async (acao) => {
    const reply = await api('api/acao', { nome: p.nome, acao, pedido: p.pedido });
    toast(reply.ok ? (acao === 'aprovar' ? 'Pode entrar.' : 'Foi recusado. Se não era você, troque a senha dos Aizens.') : reply.resposta,
      { titulo: p.nome, icone: 'trava' });
    load();
  };
  return element('li', {}, element('div', { class: 'quem' }, element('strong', {}, `${p.nome} quer entrar`),
    element('small', {}, `Pedido em ${when(p.quando)}, do endereço ${p.endereco}.${p.troca ? ` Já existe um ${p.nome}: se aprovar, este fica no lugar dele.` : ''}`)),
  element('button', { class: 'principal', onclick: () => answer('aprovar') }, 'Aprovar'),
  element('button', { class: 'perigo', onclick: () => answer('recusar') }, 'Recusar'));
}

/** A monitor on the desk, with the Aizen of that computer on top of it. */
function computer(c, newest, watching) {
  const off = !c.ligado;
  const state = c.desativado ? 'desativado' : off ? 'desligado' : watching.length ? 'visto' : 'ligado';
  const words = { desativado: 'Desativado', desligado: 'Desligado', ligado: 'Ligado', visto: `Com a tela aberta por ${watching.map((w) => w.por).join(', ')}` };
  const item = (text, attributes, action) => element('button', { ...attributes, onclick: action }, text);
  const aizen = element('button', { class: 'aizen', disabled: off, title: off ? false : `Chamar a atenção de ${c.nome}`, 'aria-label': off ? `Aizen de ${c.nome}, dormindo` : `Chamar a atenção de ${c.nome}`,
    onclick: () => {
      aizen.classList.add('tremendo');
      aizen.onanimationend = () => aizen.classList.remove('tremendo');
      request(c.nome, 'vibrar');
    } });
  const menu = element('details', {}, element('summary', {}, 'Mais'), element('div', {},
    item('Mandar mensagem', { disabled: off }, async () => {
      const texto = await ask({ titulo: `Mensagem para ${c.nome}`, campo: true, botao: 'Mandar' });
      if (texto) request(c.nome, 'mensagem', texto);
    }),
    item('Como está?', { disabled: off }, () => request(c.nome, 'status')),
    item('Travar', { disabled: off }, async () => {
      if (await ask({ titulo: `Travar ${c.nome}?`, texto: 'Para destravar, alguém precisa digitar a senha do Windows lá. Daqui não dá.', botao: 'Travar' })) request(c.nome, 'travar');
    }),
    element('hr', {}),
    c.desativado ? item('Reativar', {}, () => manage(c.nome, 'reativar'))
      : item('Desativar', { class: 'perigo' }, () => manage(c.nome, 'desativar', { titulo: `Desativar ${c.nome}?`, texto: 'Ele perde o acesso na hora. Dá para reativar depois.', botao: 'Desativar', perigo: true })),
    item('Remover', { class: 'perigo' }, () => manage(c.nome, 'remover', { titulo: `Remover ${c.nome}?`, texto: 'Para voltar, ele terá que entrar de novo com a senha e o código, ou a sua aprovação.', botao: 'Remover', perigo: true }))));
  return element('li', { class: `pc ${state}` }, aizen,
    element('div', { class: 'tela' },
      element('strong', {}, c.nome), element('span', { class: 'situacao' }, words[state]),
      element('small', {}, off ? (c.ultimoContato ? `Visto por último em ${when(c.ultimoContato)}` : 'Ainda não conectou') : versionText(c, newest)),
      c.chave && element('small', { class: 'chave', title: 'Impressão da chave de cifra deste Aizen. Confira com a que ele mostra.' }, `Chave ${c.chave}`),
      element('div', { class: 'acoes' },
        off && !c.desativado && c.mac ? item('Ligar', { class: 'principal' }, () => request(c.nome, 'ligar'))
          : !off && item('Ver a tela', { class: 'principal' }, () => see(c.nome)),
        menu)),
    element('div', { class: 'pe' }));
}

// ---- files
const size = (bytes) => (bytes < 1e6 ? `${Math.max(1, Math.round(bytes / 1e3))} KB` : bytes < 1e9 ? `${(bytes / 1e6).toFixed(1).replace('.', ',')} MB` : `${(bytes / 1e9).toFixed(2).replace('.', ',')} GB`);

/** One at a time, with how much has gone. */
let sending = Promise.resolve();
function send(list, para) {
  if (!para) return toast('Nenhum computador para receber.', { icone: 'arquivo' });
  for (const file of list) {
    const text = element('small', {}, 'Na fila');
    const bar = element('progress', { max: 100, value: 0 });
    let upload = null;
    let cancelled = false;
    const line = element('li', {}, element('div', { class: 'quem' }, element('strong', {}, file.name), text, bar),
      element('button', { onclick: () => { cancelled = true; upload?.abort(); line.remove(); } }, 'Cancelar'));
    $('envios').append(line);
    $('envios').hidden = false;
    sending = sending.then(async () => {
      if (cancelled) return;
      let reply = 'Não consegui enviar. O arquivo pode ser grande demais ou a internet caiu.';
      try {
        // In pieces: behind Cloudflare a request may not pass 100 MB
        let route = `api/arquivo?para=${encodeURIComponent(para)}&nome=${encodeURIComponent(file.name)}&total=${file.size}`;
        for (let from = 0; ; ) {
          const to = Math.min(file.size, from + PIECE);
          const result = await sendPiece(route, file.slice(from, to), (loaded) => {
            bar.value = Math.floor(((from + loaded) / Math.max(1, file.size)) * 100);
            text.textContent = `Para ${para}: ${bar.value}% de ${size(file.size)}`;
          }, (xhr) => { upload = xhr; });
          reply = result.resposta || reply;
          if (!result.ok || !result.continua) break;
          from = to;
          route = `api/arquivo/${encodeURIComponent(result.id)}/mais`;
        }
      } catch { /* the reply above */ }
      line.remove();
      if (!cancelled) toast(reply, { titulo: file.name, icone: 'arquivo' });
      $('envios').hidden = !$('envios').children.length;
      load().catch(() => {});
    });
  }
}

const PIECE = 64 * 1024 * 1024;

/** One request of an upload, with its progress; resolves with the server's answer. */
function sendPiece(route, blob, progress, started) {
  return new Promise((resolve, reject) => {
    const upload = new XMLHttpRequest();
    started(upload);
    upload.open('POST', `/painel/${route}`);
    upload.setRequestHeader('X-CSRF', csrf);
    upload.setRequestHeader('Content-Type', 'application/octet-stream');
    upload.upload.onprogress = (e) => progress(e.loaded);
    upload.onloadend = () => {
      try {
        resolve(JSON.parse(upload.responseText));
      } catch {
        reject(new Error('no answer'));
      }
    };
    upload.send(blob);
  });
}

const KINDS = {
  imagem: 'png jpg jpeg gif webp bmp svg heic mp4 mov avi mkv mp3 wav', texto: 'pdf doc docx xls xlsx csv txt ppt pptx odt md',
  programa: 'exe msi bat cmd apk jar', pacote: 'zip rar 7z gz tar iso',
};

/** A little sheet with the ending of the name, in the colour of its kind. */
function badge(name) {
  const ending = (name.match(/\.([a-z0-9]{1,5})$/i)?.[1] || '').toLowerCase();
  const kind = Object.keys(KINDS).find((k) => KINDS[k].split(' ').includes(ending)) || '';
  return element('span', { class: `tipo ${kind}`, 'aria-hidden': 'true' }, ending.toUpperCase());
}

function fileRow(f) {
  const here = f.para === 'painel';
  return element('li', {}, badge(f.nome), element('div', { class: 'quem' }, element('strong', {}, f.nome),
    element('small', {}, `${size(f.tamanho)}, ${here ? `de ${f.de}` : `esperando ${f.para} receber`}, ${when(f.quando)}`)),
  here && element('a', { class: 'botao principal', href: `/painel/arquivo/${encodeURIComponent(f.id)}` }, 'Baixar'),
  element('button', { class: 'perigo', onclick: async () => { await api('api/arquivo/apagar', { id: f.id }); load(); } }, 'Apagar'));
}

$('escolher').onclick = () => $('seletor').click();
$('seletor').onchange = () => { send([...$('seletor').files], $('destino').value); $('seletor').value = ''; };
for (const name of ['dragover', 'drop']) document.addEventListener(name, (e) => e.preventDefault()); // a miss does not leave the page
$('soltar').addEventListener('dragover', () => $('soltar').classList.add('sobre'));
$('soltar').addEventListener('dragleave', () => $('soltar').classList.remove('sobre'));
$('soltar').addEventListener('drop', (e) => {
  $('soltar').classList.remove('sobre');
  const folders = [...e.dataTransfer.items].some((i) => i.webkitGetAsEntry?.()?.isDirectory);
  if (folders) return toast('Pasta não dá. Compacte em um zip e mande o zip.', { icone: 'arquivo' });
  send([...e.dataTransfer.files], $('destino').value);
});

$('trocar').onclick = async () => {
  const codigo = await ask({ titulo: 'Trocar de celular', texto: 'Digite o código do celular de agora, ou um de reserva.', campo: true, botao: 'Trocar' });
  if (!codigo) return;
  const reply = await api('api/2fa', { codigo });
  if (reply.ok) location.reload();
  else toast(reply.resposta, { titulo: 'Trocar de celular', icone: 'trava' });
};

const STATES = { rodando: 'Atualizando', finished: 'No ar', failed: 'Falhou' };
const FEW_BUILDS = 5;
let allBuilds = false;

function build(b) {
  const took = b.fim ? `, levou ${Math.max(1, Math.round((b.fim - b.inicio) / 60000))} min` : '';
  return element('li', { class: `build ${b.situacao}` }, element('span', { class: 'sinal' }), element('div', { class: 'quem' }, element('strong', {}, b.nome),
    element('small', {}, element('span', { class: 'resultado' }, STATES[b.situacao] || b.situacao), `, ${when(b.inicio)}${took}`),
    b.motivo && element('small', { class: 'erro' }, b.motivo)));
}
$('mais').onclick = () => { allBuilds = !allBuilds; shown = ''; load(); };

let shown = '';
async function load() {
  const all = await api('api/tudo');
  const text = JSON.stringify(all);
  if (text === shown || document.querySelector('details[open], .tremendo') || document.activeElement === $('destino')) return; // an open menu stays open
  shown = text;
  const only = (message) => [element('li', {}, message)];
  $('esperando').hidden = !all.esperando.length;
  $('esperando').replaceChildren(...all.esperando.map(waiting));
  $('computadores').replaceChildren(...(all.computadores.length
    ? all.computadores.map((c) => computer(c, all.versao?.numero, all.acessos.filter((a) => a.computador === c.nome)))
    : [element('li', { class: 'vazio' }, 'Nenhum computador ainda. Em um deles, clique no Aizen com o botão direito e escolha "Conectar ao servidor".')]));
  if (!all.coolify) $('builds').replaceChildren(...only('Para ver os builds, preencha COOLIFY_URL e COOLIFY_TOKEN nas variáveis do hub, no Coolify.'));
  else $('builds').replaceChildren(...(all.builds.length ? all.builds.slice(0, allBuilds ? undefined : FEW_BUILDS).map(build) : only('Nenhum build desde que o servidor começou a olhar.')));
  $('mais').hidden = !all.coolify || all.builds.length <= FEW_BUILDS;
  $('mais').textContent = allBuilds ? 'Mostrar menos' : 'Mostrar todos';
  $('versao').textContent = all.versao
    ? `Publicada em ${when(all.versao.publicada)}${all.versao.notas ? `: ${all.versao.notas}` : ''}. Os Aizens instalam sozinhos.`
    : 'Nenhuma versão publicada. No computador onde o Aizen é feito, rode publicar.cmd.';
  $('baixar').hidden = !all.instalador;
  $('instalador').textContent = all.instalador
    ? `Instalador para Windows no botão "Baixar o Aizen" (${size(all.instalador.tamanho)}). Se o Windows bloquear, clique em Mais informações e em Executar assim mesmo.`
    : 'O instalador para baixar aqui ainda não foi enviado. No computador onde o Aizen é feito, rode publicar.cmd "novidades" instalador.';
  const chosen = $('destino').value;
  $('destino').replaceChildren(...all.computadores.filter((c) => !c.desativado).map((c) => element('option', { value: c.nome }, c.ligado ? c.nome : `${c.nome} (desligado)`)));
  if ([...$('destino').options].some((o) => o.value === chosen)) $('destino').value = chosen;
  $('arquivos').hidden = !all.arquivos.length;
  $('arquivos').replaceChildren(...all.arquivos.map(fileRow));
  const { bloqueados, reservas } = all.seguranca;
  $('seguranca').textContent = `Verificação em 2 etapas ligada. ${reservas === 1 ? 'Resta 1 código' : `Restam ${reservas} códigos`} de reserva.${bloqueados.length ? '' : ' Nenhum endereço bloqueado.'}`;
  $('bloqueados').hidden = !bloqueados.length;
  $('bloqueados').replaceChildren(...bloqueados.map((b) => element('li', {}, element('div', { class: 'quem' }, element('strong', {}, b.endereco),
    element('small', {}, `${b.ate ? `Espera até ${when(b.ate)}` : 'Bloqueado de vez'}. Último erro: ${when(b.ultimo)}.`)),
  element('button', { onclick: async () => { await api('api/liberar', { endereco: b.endereco }); load(); } }, 'Liberar'))));
  const day = all.backup?.ultimo?.split('-').reverse().join('/');
  $('backup').textContent = !all.backup ? 'Desligado.'
    : `${all.backup.falhou ? 'A última tentativa falhou: veja o log do hub. ' : ''}${day ? `Última cópia em ${day}.` : 'Nenhuma cópia ainda.'} Fica só no servidor, por 14 dias.`;
}

document.addEventListener('click', (event) => {
  for (const menu of document.querySelectorAll('details[open]')) {
    if (!menu.contains(event.target) || event.target.closest('details > div button')) menu.open = false;
  }
});
$('sair').onclick = async () => { await api('sair', {}); location.reload(); };

const status = () => api('api/servidor').then((r) => { $('servidor').textContent = r.resposta; }).catch(() => {});
load();
status();
setInterval(() => load().catch(() => {}), 4000);
setInterval(status, 60000);
