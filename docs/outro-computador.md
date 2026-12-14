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

Ele cria `target\Shimeji-ee-instalador.zip`, com uns 80 MB.

- O zip já traz o Java dentro, então lá não precisa instalar Java.
- Também traz **o endereço do seu servidor**, copiado do seu computador. Ele **não** leva a senha nem a chave de acesso: sem a senha, o zip não entra no servidor.

## 3. Instalar no outro computador

1. Copie o zip para lá (pendrive, Drive, WhatsApp...).
2. Botão direito no zip > **Extrair tudo**.
3. Dois cliques em **Instalar.cmd**.
4. O Aizen abre e, depois de uns segundos, pergunta no balão: "Qual nome eu uso para este computador?". Ela responde, por exemplo, `ana`.
5. Em seguida ele pede a senha do servidor. Você passa a senha para ela pessoalmente.

Pronto: ele está conectado, e pede a senha toda vez que abrir. Fica no Menu Iniciar, abre sozinho com o Windows e não precisa de administrador. Para atualizar, gere um zip novo e rode o `Instalar.cmd` de novo: as configurações são mantidas.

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

- Só entra no servidor quem sabe a senha. A chave de acesso fica cifrada com ela em cada computador.
- Cada computador só executa o que está no seu `servidor.permitir` (padrão: `anydesk,travar,status,mensagem,chamar,aviso`).
- Mensagem só mostra texto: não abre link nem roda nada.
- A API local de cada computador continua aceitando só conexões dele mesmo.
