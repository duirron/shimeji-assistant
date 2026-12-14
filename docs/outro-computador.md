# Aizen em outro computador (e os Aizens conversando)

Você pode ter um Aizen em cada computador: o do trabalho, o de casa e o da sua esposa. Eles conversam pelo **seu servidor**:

- "manda mensagem pro luiz: tô saindo"
- "chama o luiz"
- "abre o acesso remoto em casa"
- "como está o computador em casa"
- "liga o computador em casa"

Cada Aizen se conecta sozinho ao servidor, só de saída (HTTPS), como um navegador. **Não precisa instalar mais nada**, nem abrir porta, nem configurar roteador.

Antes, suba o hub no seu Coolify uma vez (veja [servidor.md](servidor.md)).

## 1. Ligar o seu computador ao servidor

Clique com o botão direito no Aizen > **Conectar ao servidor...**. Ele pergunta no balão:

1. O endereço do servidor, por exemplo `https://aizen.seudominio.com.br`.
2. O nome deste computador, por exemplo `trabalho`.
3. A senha do servidor, que aparece no log do hub no Coolify.

Pronto. Daí em diante, toda vez que o Aizen abre, ele pede: "Oi Luiz, digita sua senha para acessar o servidor, por favor." Sem a senha, ele não se conecta.

O Aizen não guarda a chave de acesso ao servidor em texto: ela fica **cifrada com a sua senha** (PBKDF2 + AES-256). Quem copiar a pasta do Aizen ou o seu `notify.properties` não consegue entrar no servidor sem saber a senha. No servidor, depois de 5 senhas erradas, aquele endereço espera 15 minutos.

## 2. Gerar o instalador para outro computador

Na pasta do projeto, rode:

```
build.cmd instalador
```

Ele cria **`target\Aizen.exe`**, um arquivo só, com uns 84 MB, e também `target\Shimeji-ee-instalador.zip`, com o mesmo conteúdo. Leva uns minutos: o empacotamento do .exe (feito pelo IExpress, que vem no Windows) é lento.

- O zip já traz o Java dentro, então lá não precisa instalar Java.
- Também traz **o endereço do seu servidor**, copiado do seu computador. Ele **não** leva a senha nem a chave de acesso: sem a senha, o zip não entra no servidor.

## 3. Instalar no outro computador

1. Mande o **`Aizen.exe`** (Google Drive, pendrive... O WhatsApp e o Gmail costumam bloquear .exe; nesse caso, mande o zip).
2. Dois cliques no `Aizen.exe`. Ele se abre sozinho, instala e abre o Aizen.
   - Como o .exe não tem assinatura digital, o Windows mostra "O Windows protegeu o computador". Clique em **Mais informações > Executar assim mesmo**.
   - Com o zip: botão direito > **Extrair tudo** e dois cliques em **Instalar.cmd**.
3. O Aizen pergunta se quer que ele ouça o microfone (comandos de voz).
4. O Aizen abre e, depois de uns segundos, pergunta no balão: "Qual nome eu uso para este computador?". Ela responde, por exemplo, `ana`.
5. Em seguida ele pede a senha do servidor. Você passa a senha para ela pessoalmente.

Pronto: ele está conectado. Toda vez que abrir, ele pergunta primeiro se deve ouvir o microfone e depois pede a senha.

Se ninguém digitar a senha, o Aizen não fica travado: depois de 1 minuto o balão fecha e ele volta a andar. A cada 5 minutos ele pede a senha de novo (`servidor.lembrar.minutos` no `notify.properties`), até conectar. O mesmo acontece se a pessoa fechar o balão com Esc ou errar a senha 5 vezes. Na pergunta da voz, sem resposta, ele mantém a última escolha. Fica no Menu Iniciar, abre sozinho com o Windows e não precisa de administrador. Para atualizar, gere um zip novo e rode o `Instalar.cmd` de novo: as configurações são mantidas.

## Usar

Os Aizens descobrem os outros computadores sozinhos, pelo servidor. Cada um é chamado pelo nome que recebeu: "pro luiz", "o luiz", "em casa", "no trabalho"...

| Ela diz ou digita | No seu computador |
| --- | --- |
| "Aizen, manda mensagem pro luiz" e depois fala a mensagem | O seu Aizen para e mostra "Mensagem de ana: ..." |
| "manda mensagem pro luiz: compra pão" (digitando) | Igual |
| "Aizen, chama o luiz" | "ana está te chamando!" e o Aizen corre até a seta do mouse |

Mensagens passam mesmo no modo foco.

Por voz, a lista de nomes é atualizada sozinha quando um computador novo se conecta.

## Segurança

- O `Aizen.exe` não leva senha nem chave de acesso, só o endereço do servidor. Se alguém pegar o arquivo, instala o Aizen, mas não entra no servidor sem a senha.
- Para conferir que o arquivo não foi trocado no caminho, o build gera `target\Aizen.exe.sha256.txt`. No outro PC, `Get-FileHash Aizen.exe` no PowerShell tem que dar o mesmo número.
- Sem a assinatura digital, o aviso do Windows na primeira vez é normal. Para sumir com ele, seria preciso um certificado de assinatura de código, que é pago.

- Só entra no servidor quem sabe a senha. A chave de acesso fica cifrada com ela em cada computador.
- Cada computador só executa o que está no seu `servidor.permitir` (padrão: `anydesk,travar,status,mensagem,chamar,aviso`).
- Mensagem só mostra texto: não abre link nem roda nada.
- A API local de cada computador continua aceitando só conexões dele mesmo.
