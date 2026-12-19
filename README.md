# Aizen: um mascote assistente para o Windows

**Português** | [English](README.en.md)

Um Shimeji que mora na sua área de trabalho e trabalha para você: avisa dos seus e-mails, obedece a comandos de voz em português, mostra a tela dos seus outros computadores e acompanha os deploys do seu servidor [Coolify](https://coolify.io).

![O Aizen com uma carta, no celular, no notebook, vendo a hora, treinando com a espada e tomando chá](docs/imagens/aizen.gif)

O programa do Windows funciona sozinho. O servidor é opcional e seu: você instala no seu Coolify, e nada passa por um servidor do autor.

## O que ele faz

**Só com o programa do Windows**

- **Vive na tela.** Anda, escala janelas e paredes, senta, cochila, e pode ser arrastado e arremessado. [Interações](docs/interacoes.md)
- **Avisa num balão.** E-mails (IMAP ou Outlook clássico), reuniões, WhatsApp, Nextcloud, clima e mensagens de qualquer programa seu. [Notificações](docs/notificacoes.md)
- **Obedece.** Falando ("Aizen, que horas são?") ou digitando: lembretes, modo foco, agenda, abrir programas e sites. A voz é reconhecida no próprio computador. [Assistente](docs/assistente.md)
- **Ajuda com o Claude Code.** Avisa quando uma tarefa termina e pergunta no balão quando ele precisa de uma permissão. [Como ligar](docs/assistente.md#claude-pedindo-coisas-pelo-aizen)
- **Guarda o computador.** Depois de um tempo parado, pede a senha. Se errarem, ele pode tirar uma foto e avisar o seu celular. [Trava de senha](docs/interacoes.md#trava-de-senha)

**Com o seu servidor (opcional)**

- **Liga os seus computadores.** Mensagens, arquivos e pedidos de um para o outro: "manda mensagem pro pedro", "como está o computador em casa". [Vários computadores](docs/outro-computador.md)
- **Acesso remoto.** Veja e controle a tela de outro computador, pelo Aizen ou por um navegador, também no celular. [Acesso remoto](docs/acesso-remoto.md)
- **Painel na web**, com verificação em 2 etapas. [Painel](docs/servidor.md#painel-dos-aizens)
- **Acompanha o Coolify.** "Subiu o build do loja-web!", ou fica emburrado quando falha.
- **Liga o PC pela rede** (Wake-on-LAN) e **atende a Alexa**. [Servidor](docs/servidor.md)

## Instalar no Windows

Precisa do Windows 10 ou 11 de 64 bits e do **JDK 21 ou mais novo**. Se não tiver, baixe o [Eclipse Temurin](https://adoptium.net/) (escolha o JDK, não o JRE).

1. Baixe o projeto: botão verde **Code > Download ZIP** e extraia, ou:
   ```
   git clone https://github.com/duirron/shimeji-assistant.git
   ```
2. Dê dois cliques em **`Shimeji-ee.bat`**. Ele compila, instala em `%LOCALAPPDATA%\Shimeji-ee` e cria os atalhos. A primeira vez demora mais, porque baixa as ferramentas.
3. No fim, abre a pasta com o `Shimeji-ee.exe` selecionado. Dê dois cliques nele.

Daí em diante ele abre junto com o Windows. Para atualizar, baixe a versão nova do projeto e rode o `Shimeji-ee.bat` de novo: suas configurações ficam.

O programa não tem assinatura digital, então o Windows pode mostrar "O Windows protegeu o computador". Se você mesmo compilou, clique em **Mais informações > Executar assim mesmo**.

## Primeiros passos

1. **Clique com o botão direito no Aizen.** Quase tudo está nesse menu.
2. **Pedir algo...** abre um campo para digitar. Comece com `ajuda`.
3. **Escutar comandos de voz** liga o microfone. Na primeira vez, ele baixa o modelo de voz. Depois diga "Aizen, que horas são?".
4. **Assistente > Configurar e-mail...** para ele avisar dos e-mails.
5. Jogou ele para fora da tela? Ele volta depois de um tempo, ou chame pelo ícone perto do relógio.

## Instalar o servidor no Coolify

É o que liga os computadores entre si. Em resumo:

1. No Coolify: **+ New > Public Repository**, com o endereço deste repositório.
2. Build **Docker Compose**, base directory `/integrations/hub`.
3. Um domínio com HTTPS para o serviço **hub**, porta `3000`, e **Deploy**.
4. Copie do log a senha dos Aizens. No Aizen: botão direito > **Conectar ao servidor...**. Ele pede a senha e o código do autenticador, ou a sua aprovação no painel.

**[Guia completo, passo a passo](docs/instalar-no-coolify.md)**, com todas as variáveis, deploy automático, backup, problemas comuns e como usar sem o Coolify.

### Segurança do servidor: obrigatória

O hub pode mostrar e controlar a tela dos seus computadores. **Não use o projeto sem fazer tudo isto:**

1. Senhas longas e diferentes em `SENHA` e `PAINEL_SENHA`, e a verificação em 2 etapas do painel ligada logo depois do deploy.
2. O hub atrás de um **túnel da Cloudflare** (`CLOUDFLARE_TUNEL`), com o **Turnstile** no login do painel.
3. Firewall com só as portas 80 e 443 abertas, **inclusive as que o Docker publica** (o `ufw` sozinho não as fecha).
4. SSH só com chave, sem senha.
5. O painel do **Coolify** só pelo túnel, protegido pelo **Cloudflare Access**, e recusado para quem chega pelo IP do servidor.
6. A API do Coolify fechada por IP ou por token de serviço.
7. Atualizações automáticas do sistema, `fail2ban` e backup guardado no servidor.
8. Conferir a chave de cada computador novo e ligar o acesso remoto só onde precisa.

**[Como fazer cada passo, com exemplos e testes](docs/seguranca-do-servidor.md)**. A página é pública de propósito: a proteção vem das suas senhas e regras, não de esconder como o projeto funciona. Mas **nunca publique os seus valores** (IP, domínios, e-mails, tokens, senhas).

## Instalar em outro computador

Rode `build.cmd instalador` e mande o arquivo `target\Aizen.exe`. Ele leva o Java e o endereço do seu servidor, mas nunca a senha. [Passo a passo](docs/outro-computador.md)

## Configurações

| Onde | O quê |
| --- | --- |
| Botão direito no Aizen | Pedidos, voz, e-mail, WhatsApp, clima, servidor, animações |
| Ícone perto do relógio | Idioma, personagem, chamar de volta, sair |
| `%USERPROFILE%\.shimeji-notify\notify.properties` | Todas as opções do assistente, com comentários. Guarda senhas: não compartilhe |
| `conf\settings.properties`, na pasta instalada | Opções do Shimeji e da trava de senha |

Para usar **outro personagem**, veja [trocar de personagem](docs/interacoes.md#instalar-abrir-com-o-windows-e-trocar-de-personagem). Para desenhar animações novas, veja [PROMPTS-ANIMACOES.md](PROMPTS-ANIMACOES.md).

## Privacidade

Não há telemetria, conta nem servidor do autor. O que sai do seu computador:

| Para onde | O quê | Quando |
| --- | --- | --- |
| O seu servidor (hub) | Mensagens, arquivos, estado do computador e a tela, se você permitir | Só se você conectar |
| Open-Meteo | A cidade | Só para o clima |
| O seu provedor de e-mail, Nextcloud ou ntfy | O login que você configurou, o que você enviar e os avisos | Só se você configurar |
| alphacephei.com | Nada seu: baixa o modelo de voz | Na primeira vez que ligar a voz |

O som do microfone não sai do computador. O acesso remoto vem **desligado**, e o Aizen sempre diz quem está vendo a tela. Quem controla o hub conseguiria ver o que passa por ele: use o seu. Mais em [SECURITY.md](SECURITY.md).

## Se algo não funcionar

| Problema | O que fazer |
| --- | --- |
| "No JDK 21 or newer found" | Instale o [JDK](https://adoptium.net/). Se já tem, aponte `SHIMEJI_JAVA_HOME` para a pasta dele |
| O antivírus acusa o programa | Programas novos sem assinatura digital às vezes causam alarme falso. O código está aqui para você conferir e compilar |
| Não ouve a voz | Veja se "Escutar comandos de voz" está marcado e se o Windows deixa programas usarem o microfone |
| Não avisa dos e-mails | O "novo Outlook" não é lido. Use **Configurar e-mail...** (IMAP) |
| Não conecta ao servidor | Abra `https://SEU-ENDERECO/health` no navegador. Se não aparecer `"ok":true`, veja os [problemas comuns do servidor](docs/instalar-no-coolify.md#problemas-comuns) |
| Outra coisa | O arquivo `ShimejieeLog0.log`, na pasta instalada, mostra o erro. Ele guarda títulos de avisos: revise antes de publicar |

## Toda a documentação

| Documento | Sobre |
| --- | --- |
| [Instalar no Coolify](docs/instalar-no-coolify.md) | Subir o servidor do zero |
| [Segurança do servidor](docs/seguranca-do-servidor.md) | **Obrigatório:** túnel, firewall, Access, senhas e testes |
| [Servidor](docs/servidor.md) | Painel, arquivos, Wake-on-LAN, celular e Alexa |
| [Vários computadores](docs/outro-computador.md) | Instalar em outros PCs e conversar entre eles |
| [Acesso remoto](docs/acesso-remoto.md) | Ver a tela, copiar e colar, atualização automática, e-mail e WhatsApp |
| [Assistente](docs/assistente.md) | Todos os pedidos, voz, clima, Claude Code |
| [Interações](docs/interacoes.md) | Mouse, menus, trava de senha, personagens |
| [Notificações](docs/notificacoes.md) | De onde vêm os avisos |
| [Integrações](integrations/README.md) | API local para os seus programas (em inglês) |
| [Contribuir](CONTRIBUTING.md) | Compilar, testar e mandar mudanças |

## Créditos e licença

- Shimeji original: Yuki Yamada, Group Finity ([licença zlib/libpng](originallicense.txt)).
- Shimeji-ee: Shimeji-ee Group ([licença New BSD](LICENSE)). Este projeto parte do [fork de dinosu](https://github.com/dinosu/shimeji-ee) e usa a mesma licença.
- Voz: [Vosk](https://alphacephei.com/vosk). Clima: [Open-Meteo](https://open-meteo.com), grátis para uso não comercial.
- Demais bibliotecas: [THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt).

**Sobre o personagem:** este é um projeto de fã, sem fins lucrativos e sem ligação com os donos de *Bleach*. Sosuke Aizen é criação de Tite Kubo. Os desenhos são fan art de Kyuna, com poses novas feitas por IA a partir deles. A licença New BSD vale para o código, **não para as imagens de `img/Aizen` e `arte`**. Para uso comercial, troque o personagem.
