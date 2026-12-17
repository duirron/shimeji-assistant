# Assistente e companheiro

O Shimeji faz pedidos curtos e responde em texto, no balão dele. Ele também tem vida própria: dá bom dia, lembra você de fazer pausas, cochila quando você sai e reage ao que acontece.

Você pode pedir de quatro formas:

1. **Falando** no microfone: "Aizen, que horas são?"
2. **Digitando**: botão direito no Shimeji > **Pedir algo...**
3. **De outro computador**: o Aizen do trabalho pede para o Aizen de casa, ou o da sua esposa manda mensagem para o seu. Veja [outro-computador.md](outro-computador.md).
4. **Pela Alexa**: veja [servidor.md](servidor.md).

Ele só executa as ações de uma lista fixa. Ninguém consegue mandar ele rodar um comando qualquer, nem por voz nem pela rede.

## O que ele sabe fazer

Diga o nome antes ("Aizen, ...") ou digite em **Pedir algo...**:

| Pedido | O que acontece |
| --- | --- |
| que horas são / que dia é hoje | Diz a hora ou a data |
| como está o clima / vai chover hoje | O clima agora e a previsão (veja abaixo) |
| o que eu tenho hoje | Lista seus compromissos de hoje no Outlook |
| qual é a minha próxima reunião | Diz a próxima reunião e em quanto tempo ela começa |
| me lembra em 20 minutos de ligar pro cliente | Cria um lembrete. Por voz, diga só "me lembra em vinte minutos" e ele pergunta "De quê?" |
| me lembra às 15:30 de pegar o carro | Lembrete num horário |
| quais são os meus lembretes / apaga os lembretes | Lista ou apaga os lembretes |
| modo foco / modo foco 25 minutos | Guarda os avisos (emails, builds...) e fica quietinho. No fim, conta o que chegou |
| fim do foco | Encerra o modo foco antes da hora |
| abre o acesso remoto | Abre o AnyDesk |
| trava o computador | Trava o Windows (como Win+L) |
| como está o computador | Há quanto tempo está ligado, se está em uso e se está travado |
| como está o servidor | Situação dos apps do Coolify (precisa do [servidor](servidor.md)) |
| vem aqui | Ele corre até a seta do mouse |
| ajuda | Lista os comandos |
| para de escutar | Desliga o microfone |
| abre o *nome* | Programas e sites que você cadastrar (veja abaixo) |

**Clima:** ele fala sozinho quando abre, às 11h e às 17h (às 17h, conta também o de amanhã). Se você não estiver no computador, espera você voltar por até 3 horas. Na primeira vez, pergunta a cidade. Os dados são do [Open-Meteo](https://open-meteo.com), grátis e sem cadastro; só a cidade é enviada. Os horários ficam em `clima.horarios`, no `notify.properties`.

**Para o outro computador fazer**, diga o nome dele no fim:

- "abre o acesso remoto em casa"
- "como está o computador em casa"
- "liga o computador em casa" (pelo servidor, se ele estiver desligado)

**Ver a outra tela:**

- "mostra a tela do trabalho", "acessa o trabalho", "abre a área de trabalho da casa"
- "mostra a tela" (com mais de um computador, ele pergunta qual)

Abre numa janela do próprio Aizen, com mouse e teclado. Veja [acesso-remoto.md](acesso-remoto.md).

**Arquivos:**

- "manda um arquivo pro trabalho" (ele abre a escolha do arquivo)
- "manda o último arquivo pro trabalho" (o mais novo da pasta Downloads; ele diz qual é e pergunta antes)
- "manda um print pro celular" (a tela onde está o mouse; chega no painel)
- "abre os arquivos recebidos"
- **Solte um arquivo em cima dele**: ele pergunta para quem mandar.

Sem dizer para quem, ele pergunta com botões.

**Email** (configure em botão direito > Assistente > Configurar e-mail):

- "tem email novo": quantos não lidos e os mais novos
- "mostra o último email"
- "responde o email" (ele pergunta o quê) ou, digitando, "responde o email: pode ser às 15h"
- "escreve um email" ou "escreve um email para ana@exemplo.com: oi"

Ele deixa o email escrito numa janela. Quem clica em **Enviar** é você.

**Outros:** "alguém tentou entrar no painel", "qual build quebrou", "qual é a sua versão", "para de mostrar a tela" (fecha para quem estiver vendo a sua), "liga o aviso de mensagem" e "desliga o aviso de mensagem" (WhatsApp).

**Mensagens:**

- "manda mensagem pro pedro" (ele pergunta o quê)
- digitando: "manda mensagem pro pedro: tô saindo"
- "chama o pedro"

Digitando, dá para escrever do seu jeito: "abre o anydesk por favor", "anydesk em casa" e "hora" também funcionam.

## Comandos de voz

Para ligar, clique com o botão direito no Shimeji e marque **Escutar comandos de voz**. Ele pergunta isso uma vez só e guarda a resposta, também depois de atualizar; para mudar, use esse mesmo item do menu. Na primeira vez, ele baixa o "ouvido" dele: o modelo de voz em português do [Vosk](https://alphacephei.com/vosk), uns 32 MB, salvo em `%USERPROFILE%\.shimeji-notify\voz`. Depois disso ele funciona **sem internet**: o som do microfone nunca sai do computador.

- **Fale o nome primeiro.** O modelo escreve "Aizen" como "ai zen", então é isso que ele espera ouvir. Sem o nome, ele não reage, para conversa do escritório não disparar nada.
- **Comandos curtos, da lista.** Para errar pouco, ele só conhece as frases dos comandos.
- **Mensagens e lembretes são livres.** Depois de "manda mensagem pro pedro" ou "me lembra em dez minutos", ele escuta a próxima frase inteira (até 15 segundos), sem precisar do nome.
- **"AnyDesk" não existe no vocabulário em português.** Diga "acesso remoto".
- **Enquanto ele pede a senha** (trava de senha), ele não obedece a nenhum comando.
- **Se ele não abrir o microfone:** em Configurações do Windows > Privacidade e segurança > Microfone, ligue "Permitir que aplicativos da área de trabalho acessem o microfone".

Ajustes em `%USERPROFILE%\.shimeji-notify\notify.properties` (reinicie o Shimeji depois de mudar):

| Chave | Padrão | Para quê |
| --- | --- | --- |
| `voz.nome` | `ai zen` | Palavra para chamar ele. Use palavras em português que o modelo conheça |
| `voz.confianca` | `0.75` | De 0 a 1. Aumente se ele reagir a coisas que você não disse |
| `voz.modelo` | vazio | Pasta de outro modelo Vosk (por exemplo, o grande, mais preciso) |

## Companheiro

| O quê | Quando | Ajuste em notify.properties |
| --- | --- | --- |
| **Humor do dia** | Na primeira vez que você usa o PC no dia: "Bom dia, Pedro! Sextou!" | `humor.saudacoes=false` desliga |
| **Pausas** | Depois de 50 minutos de uso sem parar 5 minutos: "Levanta um pouco, bebe uma água!" | `pausa.minutos` (0 = nunca) |
| **Cochilo** | Depois de 10 minutos sem mouse e teclado, ele deita para dormir. Quando você volta, acorda assustado | `soneca.minutos` (0 = nunca) |
| **Reações** | Comemora (corre até você) quando um build sobe, fica emburrado quando falha | Avisos com `"humor": "feliz"` ou `"triste"` |
| **Lembretes** | Na hora marcada ele avisa no balão e vem até você | Ficam em `lembretes.json`; sobrevivem se o PC reiniciar |
| **Modo foco** | Guarda os avisos (menos lembretes, mensagens e as respostas dele) até o fim | — |

## Programas e sites que ele abre

Em `notify.properties`:

```properties
abrir.youtube=https://www.youtube.com
abrir.youtube.fala=abre o youtube|abre os vídeos
abrir.planilha=C:\Users\pedro\Documents\gastos.xlsx
abrir.planilha.fala=abre a planilha
```

`abrir.<nome>` recebe um programa, arquivo ou link https. `abrir.<nome>.fala` são as frases, separadas por `|`. O `<nome>` é o id da ação: coloque ele em `servidor.permitir` para outro computador poder pedir.

Se o AnyDesk não estiver em Arquivos de Programas, coloque o caminho em `anydesk.caminho`.

## Trava de senha: foto e aviso no celular

Quando alguém erra a senha da trava:

- **Foto:** com `trava.foto=true`, ele tira uma foto pela webcam. A foto fica só neste computador, em `%USERPROFILE%\.shimeji-notify\fotos`, e é apagada depois de `trava.foto.dias` dias (padrão 7).
- **Celular:** com `celular.ntfy` preenchido, ele manda um aviso para o seu celular, com a foto, pelo [ntfy](https://ntfy.sh). Como configurar o ntfy no seu Coolify está em [servidor.md](servidor.md#aviso-no-celular-ntfy).
- **Quando você volta** e acerta a senha, ele conta: "Enquanto você estava fora, erraram a senha 2 vezes. A primeira às 14:32."

Se o computador também é usado por outras pessoas, avise que ele tira foto.

## Claude pedindo coisas pelo Aizen

Quando o Claude Code precisa de permissão (rodar um comando, editar um arquivo) e você **não está no VS Code**, o Aizen pergunta no balão: "Claude (projeto) quer rodar: npm test", com os botões **Permitir** e **Negar**.

- O balão não tira o teclado do que você está fazendo.
- Se você voltar para o VS Code, o balão some e o Claude pergunta lá, como sempre.
- Se ninguém responder em 2 minutos, o Claude também pergunta lá.

Instalação (já está feita nesta máquina): copie [integrations/claude-code/claude-ask.ps1](../integrations/claude-code/claude-ask.ps1) para `%USERPROFILE%\.shimeji-notify\` e adicione em `%USERPROFILE%\.claude\settings.json`:

```json
"PermissionRequest": [
  { "hooks": [ { "type": "command", "timeout": 150,
    "command": "powershell.exe -NoProfile -ExecutionPolicy Bypass -File \"C:/Users/<você>/.shimeji-notify/claude-ask.ps1\"" } ] }
]
```

## Por que ele às vezes some atrás do menu do Windows 11

O Shimeji fica "sempre no topo", mas a barra de tarefas também. Quando você clica nela, ela passa para cima dele. Agora o Shimeji se coloca por cima de novo a cada segundo.

O **Menu Iniciar**, a central de notificações e o painel de widgets do Windows 11 ficam numa camada especial do sistema, acima de qualquer programa. Nenhum programa consegue ficar na frente deles: enquanto estão abertos, o Shimeji fica por trás.

## API

```
POST http://127.0.0.1:47321/command
Authorization: Bearer <token local, do arquivo %USERPROFILE%\.shimeji-notify\token>
{ "acao": "hora" }                          → { "ok": true, "resposta": "São 14:16." }
{ "acao": "mensagem", "de": "Ana", "texto": "Tô saindo!" }
{ "acao": "aviso", "titulo": "Subiu o build!", "texto": "...", "humor": "feliz" }

POST http://127.0.0.1:47321/ask             (só deste computador)
{ "question": "Posso rodar npm test?", "options": ["Sim","Não"], "seconds": 60,
  "cancelIfForeground": ["Code.exe"] }      → { "answer": 0 }   (-1 = sem resposta)

POST http://127.0.0.1:47321/notify          ... "humor": "feliz" | "triste" faz ele reagir
```

A API local só aceita conexões deste computador. Pedidos de outros computadores chegam pelo servidor, e só rodam as ações de `servidor.permitir`.
