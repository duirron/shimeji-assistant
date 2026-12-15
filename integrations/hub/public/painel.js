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
  if (text === shown || document.querySelector('details[open]')) return; // an open menu stays open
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
