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

let toastTimer;
function toast(text) {
  $('resposta').textContent = text;
  $('resposta').hidden = false;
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
  if (!reply.ok) { tab?.close(); return toast(reply.resposta); }
  const address = new URL(reply.endereco, location.href).href;
  if (!tab) { location.href = address; return; }
  tab.opener = null;
  tab.location.href = address;
}

async function ask(nome, acao, texto) {
  toast('Pedindo...');
  toast(`${nome}: ${(await api('api/pedir', { nome, acao, texto })).resposta}`);
}

async function manage(nome, acao, question) {
  if (question && !confirm(question)) return;
  await api('api/acao', { nome, acao });
  load();
}

function versionText(c, newest) {
  if (!c.versao) return 'Versão antiga, sem atualização automática';
  return newest && c.versao < newest ? `Versão de ${version(c.versao)}, falta atualizar` : 'Na última versão';
}

function computer(c, newest, watching) {
  const off = !c.ligado;
  const state = c.desativado ? element('span', { class: 'estado erro' }, 'desativado')
    : element('span', { class: `estado ${c.ligado ? 'ligado' : ''}` }, c.ligado ? 'ligado' : 'desligado');
  const item = (text, attributes, action) => element('button', { ...attributes, onclick: action }, text);
  const menu = element('details', {}, element('summary', {}, 'Mais'), element('div', {},
    item('Como está?', { disabled: off }, () => ask(c.nome, 'status')),
    item('Mandar mensagem', { disabled: off }, () => {
      const texto = prompt(`Mensagem para ${c.nome}:`);
      if (texto) ask(c.nome, 'mensagem', texto);
    }),
    item('Chamar atenção', { disabled: off }, () => ask(c.nome, 'vibrar')),
    item('Travar', { disabled: off }, () => confirm(`Travar ${c.nome}? Daqui não dá para destravar.`) && ask(c.nome, 'travar')),
    c.desativado ? item('Reativar', {}, () => manage(c.nome, 'reativar'))
      : item('Desativar', { class: 'perigo' }, () => manage(c.nome, 'desativar', `Desativar ${c.nome}? Ele perde o acesso na hora.`)),
    item('Remover', { class: 'perigo' }, () => manage(c.nome, 'remover', `Remover ${c.nome}? Para voltar, ele terá que entrar de novo com a senha.`))));
  return element('li', {},
    element('div', { class: 'quem' }, element('strong', {}, c.nome), state,
      element('small', {}, `${versionText(c, newest)}. Último contato: ${when(c.ultimoContato)}.`),
      ...watching.map((w) => element('small', {}, `Tela aberta por ${w.por}`))),
    off && !c.desativado && c.mac && item('Ligar', {}, () => ask(c.nome, 'ligar')),
    item('Ver a tela', { class: 'principal', disabled: off }, () => see(c.nome)), menu);
}

// ---- files
const size = (bytes) => (bytes < 1e6 ? `${Math.max(1, Math.round(bytes / 1e3))} KB` : bytes < 1e9 ? `${(bytes / 1e6).toFixed(1).replace('.', ',')} MB` : `${(bytes / 1e9).toFixed(2).replace('.', ',')} GB`);

/** One at a time, with how much has gone. */
let sending = Promise.resolve();
function send(list, para) {
  if (!para) return toast('Nenhum computador para receber.');
  for (const file of list) {
    const text = element('small', {}, 'na fila');
    let request = null;
    let cancelled = false;
    const line = element('li', {}, element('div', { class: 'quem' }, element('strong', {}, file.name), text),
      element('button', { onclick: () => { cancelled = true; request?.abort(); line.remove(); } }, 'Cancelar'));
    $('envios').append(line);
    $('envios').hidden = false;
    sending = sending.then(() => cancelled || new Promise((done) => {
      request = new XMLHttpRequest();
      request.open('POST', `/painel/api/arquivo?para=${encodeURIComponent(para)}&nome=${encodeURIComponent(file.name)}`);
      request.setRequestHeader('X-CSRF', csrf);
      request.setRequestHeader('Content-Type', 'application/octet-stream');
      request.upload.onprogress = (e) => { text.textContent = `para ${para}: ${Math.floor((e.loaded / Math.max(1, e.total)) * 100)}% de ${size(file.size)}`; };
      request.onloadend = () => {
        line.remove();
        if (!cancelled) {
          let reply = 'Não consegui enviar. O arquivo pode ser grande demais ou a internet caiu.';
          try { reply = JSON.parse(request.responseText).resposta || reply; } catch { /* no answer */ }
          toast(`${file.name}: ${reply}`);
        }
        $('envios').hidden = !$('envios').children.length;
        load().catch(() => {});
        done();
      };
      request.send(file);
    }));
  }
}

function fileRow(f) {
  const here = f.para === 'painel';
  return element('li', {}, element('div', { class: 'quem' }, element('strong', {}, f.nome),
    element('small', {}, `${size(f.tamanho)}, de ${f.de}, ${when(f.quando)}${here ? '' : `. Esperando ${f.para} receber.`}`)),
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
  if (folders) return toast('Pasta não dá. Compacte em um zip e mande o zip.');
  send([...e.dataTransfer.files], $('destino').value);
});

$('trocar').onclick = async () => {
  const codigo = prompt('Para trocar de celular, digite o código de agora (ou um de reserva):');
  if (!codigo) return;
  const reply = await api('api/2fa', { codigo });
  if (reply.ok) location.reload();
  else toast(reply.resposta);
};

const STATES = { rodando: 'atualizando', finished: 'no ar', failed: 'falhou' };

function build(b) {
  const took = b.fim ? `, ${Math.max(1, Math.round((b.fim - b.inicio) / 60000))} min` : '';
  return element('li', {}, element('div', { class: 'quem' }, element('strong', {}, b.nome),
    element('span', { class: `estado ${b.situacao}` }, STATES[b.situacao] || b.situacao),
    element('small', {}, `${when(b.inicio)}${took}`), b.motivo && element('small', { class: 'erro' }, b.motivo)));
}

let shown = '';
async function load() {
  const all = await api('api/tudo');
  const text = JSON.stringify(all);
  if (text === shown || document.querySelector('details[open]') || document.activeElement === $('destino')) return; // an open menu stays open
  shown = text;
  const only = (message) => [element('li', {}, message)];
  $('computadores').replaceChildren(...(all.computadores.length
    ? all.computadores.map((c) => computer(c, all.versao?.numero, all.acessos.filter((a) => a.computador === c.nome)))
    : only('Nenhum computador ainda. Abra o Aizen em um deles e use "Conectar ao servidor".')));
  if (!all.coolify) $('builds').replaceChildren(...only('Para ver os builds, preencha COOLIFY_URL e COOLIFY_TOKEN nas variáveis do hub, no Coolify.'));
  else $('builds').replaceChildren(...(all.builds.length ? all.builds.map(build) : only('Nenhum build desde que o servidor começou a olhar.')));
  $('versao').textContent = all.versao
    ? `Publicada em ${when(all.versao.publicada)}${all.versao.notas ? `: ${all.versao.notas}` : ''}. Os Aizens instalam sozinhos.`
    : 'Nenhuma versão publicada. No computador onde o Aizen é feito, rode publicar.cmd.';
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
    if (!menu.contains(event.target) || event.target.closest('details div button')) menu.open = false;
  }
});
$('sair').onclick = async () => { await api('sair', {}); location.reload(); };

const status = () => api('api/servidor').then((r) => { $('servidor').textContent = r.resposta; }).catch(() => {});
load();
status();
setInterval(() => load().catch(() => {}), 4000);
setInterval(status, 60000);
