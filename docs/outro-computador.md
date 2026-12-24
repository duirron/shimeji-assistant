# Aizen em outro computador (e os Aizens conversando)

Você pode ter um Aizen em cada computador: o do trabalho, o de casa e o da sua esposa. Eles conversam pelo **seu servidor**:

- "manda mensagem pro pedro: tô saindo"
- "chama o pedro"
- "abre o acesso remoto em casa"
- "como está o computador em casa"
- "liga o computador em casa"

Cada Aizen se conecta sozinho ao servidor, só de saída (HTTPS), como um navegador. **Não precisa instalar mais nada**, nem abrir porta, nem configurar roteador.

Antes, suba o hub no seu Coolify uma vez (veja [instalar-no-coolify.md](instalar-no-coolify.md)).

## 1. Ligar o seu computador ao servidor

Clique com o botão direito no Aizen > **Conectar ao servidor...**. Ele pergunta no balão:

1. O endereço do servidor, por exemplo `https://aizen.seudominio.com.br`.
2. O nome deste computador, por exemplo `trabalho`.
3. A senha do servidor, que aparece no log do hub no Coolify.
4. O código de 6 números do autenticador do celular, o mesmo que abre o painel.

**Sem o celular por perto?** Aperte Enter com o campo do código vazio. O computador fica esperando até alguém clicar em **Aprovar** no painel (o pedido vale 24 horas). Enquanto espera, ele não faz nada no servidor.

Pronto. Isso é pedido **uma vez só**: daí em diante o Aizen se conecta sozinho, inclusive quando o PC liga.

O Aizen não guarda a chave de acesso ao servidor em texto: ela fica **protegida pelo próprio Windows** (DPAPI). Só a sua conta do Windows, neste computador, consegue lê-la; quem copiar a pasta do Aizen ou o seu `notify.properties` para outro lugar não consegue entrar no servidor. No servidor, depois de 5 erros, da senha ou do código, aquele endereço espera 15 minutos. Se precisar cortar um computador, use o painel (Desativar ou Remover).

## 2. Gerar o instalador para outro computador

Na pasta do projeto, rode:

```
build.cmd instalador
```

Ele cria **`target\Aizen.exe`**, um arquivo só, com uns 84 MB, e também `target\Shimeji-ee-instalador.zip`, com o mesmo conteúdo. Leva uns minutos: o empacotamento do .exe (feito pelo IExpress, que vem no Windows) é lento.

- O zip já traz o Java dentro, então lá não precisa instalar Java.
- Também traz **o endereço do seu servidor**, copiado do seu computador. Ele **não** leva a senha nem a chave de acesso: sem a senha e a sua aprovação, ninguém entra no servidor com ele.

### Baixar pelo painel

Cada versão publicada leva junto o instalador. No computador que tem a chave de publicação:

```
publicar.cmd "novidades"
```

Ele publica a versão e manda também o `Aizen.exe` para o servidor. Daí em diante, entre no painel de qualquer lugar e clique em **Baixar o Aizen**. Só baixa quem entrou no painel (senha e código do autenticador). O servidor só aceita o instalador assinado pela sua chave.

O instalador do painel é sempre o da última versão. Depois de conectar ao servidor, o Aizen instalado se atualiza sozinho.

## 3. Instalar no outro computador

1. Baixe o **`Aizen.exe`** pelo painel, ou mande o arquivo (Google Drive, pendrive... O WhatsApp e o Gmail costumam bloquear .exe; nesse caso, mande o zip).
2. Dois cliques no `Aizen.exe`. Ele se abre sozinho, instala e abre o Aizen.
   - Como o .exe não tem assinatura digital, o Windows mostra "O Windows protegeu o computador". Clique em **Mais informações > Executar assim mesmo**.
   - Com o zip: botão direito > **Extrair tudo** e dois cliques em **Instalar.cmd**.
3. O Aizen pergunta se quer que ele ouça o microfone (comandos de voz).
4. O Aizen abre e, depois de uns segundos, pergunta no balão: "Qual nome eu uso para este computador?". Ela responde, por exemplo, `ana`.
5. Em seguida ele pede a senha do servidor. Você passa a senha para ela pessoalmente.
6. Por fim ele pede o código do autenticador. Ela aperta Enter com o campo vazio, e você clica em **Aprovar** no painel. O Aizen dela avisa: "Fui aprovado no servidor!".

Pronto: ele está conectado, e não pede nada disso de novo. Ao abrir, ele só pergunta se deve ouvir o microfone.

Se ninguém digitar a senha na primeira vez, o Aizen não fica travado: depois de 1 minuto o balão fecha e ele volta a andar. A cada 5 minutos ele pede a senha de novo (`servidor.lembrar.minutos` no `notify.properties`), até conectar. Se a trava de senha do Aizen ("você não parece o Pedro") disparar nesse meio tempo, o balão do servidor fecha na hora, para a trava ficar sozinha com o teclado, e volta depois.

## Usar

Os Aizens descobrem os outros computadores sozinhos, pelo servidor. Cada um é chamado pelo nome que recebeu: "pro pedro", "o pedro", "em casa", "no trabalho"...

| Ela diz ou digita | No seu computador |
| --- | --- |
| "Aizen, manda mensagem pro pedro" e depois fala a mensagem | O seu Aizen para e mostra "Mensagem de ana: ..." |
| "manda mensagem pro pedro: compra pão" (digitando) | Igual |
| "Aizen, chama o pedro" | "ana está te chamando!" e o Aizen corre até a seta do mouse |

Mensagens passam mesmo no modo foco.

Por voz, a lista de nomes é atualizada sozinha quando um computador novo se conecta.

## Conversa e vibrar (como o antigo MSN)

Botão direito no Aizen > **Outros computadores** > nome do computador:

- **Conversar...** abre uma janelinha de chat com o outro computador. Quando chega mensagem, a janela abre sozinha do outro lado. Enquanto alguma conversa está aberta, o Aizen fica **sentado emburrado**.
- **Vibrar (chamar atenção)**, também na janela da conversa, faz o Aizen do outro lado **tremer** com um bipe e dizer "pedro chamou sua atenção!". Se a conversa estiver aberta, a janela treme junto.
- **Mandar mensagem...**, **Chamar**, **Como está?**, **Abrir o AnyDesk lá**, **Travar lá** e **Ligar** continuam lá também.

## Ver e responder o Claude de outro computador

É um "AnyDesk pequeno", só para o Claude Code do VS Code.

1. **No computador do Claude** (ex.: o de casa), uma vez só: botão direito no Aizen > Assistente > marque **Deixar ver o Claude daqui**. Sem isso, ninguém vê nada.
2. **No outro computador** (ex.: o do trabalho): botão direito no Aizen > Outros computadores > casa > **Ver e responder o Claude de lá...**

Abre uma janela grande com a janela do VS Code de casa, que se atualiza a cada segundo.

- **Clicar** na imagem clica no mesmo lugar do VS Code de lá. O botão direito e a rodinha do mouse também funcionam.
- **Digitar no VS Code**, embaixo: o texto é digitado lá, e **Enviar** aperta Enter.
- Os botões **Enter, Esc, Tab, ↑, ↓, ⌫ e Ctrl+C** apertam essas teclas lá. As setas e o Enter servem para responder as perguntas do Claude, como as de permissão.

Ele só enxerga e mexe na janela do VS Code: nunca no resto da tela. Antes de clicar ou digitar, ele traz o VS Code para a frente; se não conseguir, não faz nada. O Aizen de lá avisa no balão que alguém está vendo o Claude. Com a tela de lá travada (Win+L), não dá para ver.

## Segurança

- O `Aizen.exe` não leva senha nem chave de acesso, só o endereço do servidor. Se alguém pegar o arquivo, instala o Aizen, mas não entra no servidor sem a senha e sem a sua aprovação.
- Para conferir que o arquivo não foi trocado no caminho, o build gera `target\Aizen.exe.sha256.txt`. No outro PC, `Get-FileHash Aizen.exe` no PowerShell tem que dar o mesmo número.
- Sem a assinatura digital, o aviso do Windows na primeira vez é normal. Para sumir com ele, seria preciso um certificado de assinatura de código, que é pago.

- Só entra no servidor quem tem a senha **e** o código do autenticador, ou a aprovação no painel. A chave de acesso fica cifrada com ela em cada computador.
- Cada computador só executa o que está no seu `servidor.permitir` (padrão: `anydesk,travar,status,mensagem,chamar,aviso`).
- Mensagem só mostra texto: não abre link nem roda nada.
- O Claude de um computador só pode ser visto e respondido se "Deixar ver o Claude daqui" estiver marcado **naquele** computador.
- A API local de cada computador continua aceitando só conexões dele mesmo.
