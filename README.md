# Shimeji-ee: um companheiro na área de trabalho

Este fork do [Shimeji-ee](http://code.google.com/p/shimeji-ee/) é atualizado para o Java 21. Ele transforma o mascote num companheiro e assistente: existe **um Shimeji só** (o Aizen, por padrão). Ele anda pela tela, avisa das suas coisas, cuida do seu computador quando você sai e obedece a comandos curtos, por voz ou digitados.

## O que ele faz

- **Vive na tela.** Anda, escala janelas e paredes, senta e pode ser arrastado e arremessado. Se você jogar ele para fora da tela, ele volta depois de 20 minutos. A animação roda a 75 quadros por segundo, e ele não fica mais escondido atrás da barra de tarefas. → [docs/interacoes.md](docs/interacoes.md)
- **Companheiro.** Dá bom dia com o humor do dia, lembra você de fazer pausas, cochila quando você sai e acorda assustado quando você volta. Comemora quando um build sobe e fica emburrado quando falha. → [docs/assistente.md](docs/assistente.md#companheiro)
- **Avisa.** Ele para onde está e fala num balão sobre emails e reuniões do Outlook, notificações do Nextcloud (intranet) e mensagens de outros programas, por exemplo quando o Claude Code termina uma tarefa. → [docs/notificacoes.md](docs/notificacoes.md)
- **Assistente.** Comandos curtos falados ("Aizen, que horas são?") ou digitados: agenda do Outlook, próxima reunião, lembretes, modo foco, abrir o AnyDesk, travar o computador, abrir programas e sites. O reconhecimento de voz é offline, em português. → [docs/assistente.md](docs/assistente.md)
- **Claude pede pelo Aizen.** Quando o Claude Code precisa de permissão e você não está no VS Code, o Aizen pergunta no balão, com os botões Permitir e Negar. → [docs/assistente.md](docs/assistente.md#claude-pedindo-coisas-pelo-aizen)
- **Trava de senha.** Depois de um tempo sem uso, quando você volta, ele pede a senha no balão, e o computador fica bloqueado: só dá para digitar a senha. Se errar, ele agarra a seta do mouse, tira uma foto pela webcam e avisa o seu celular. → [docs/interacoes.md](docs/interacoes.md#trava-de-senha)
- **Vários computadores.** Um Aizen em cada PC (o seu, o de casa, o da sua esposa), conversando pelo seu servidor, sem instalar mais nada: "manda mensagem pro luiz", "abre o acesso remoto em casa", "como está o computador em casa". Para outro PC, um instalador com o Java dentro. → [docs/outro-computador.md](docs/outro-computador.md)
- **Servidor (Coolify).** Um hub no seu servidor acompanha os builds ("Subiu o build do loja-web!"), liga o PC de casa por Wake-on-LAN, diz como está o servidor e atende a Alexa. → [docs/servidor.md](docs/servidor.md)
- **Em português do Brasil.** Menus, configurações e o que ele fala.

## Instalar e atualizar (Windows)

Precisa do **Java 21 ou mais novo**. Serve o JBR do Android Studio, que é encontrado sozinho.

Dê dois cliques em **`Shimeji-ee.bat`**. Ele:

1. Fecha o Shimeji, se estiver aberto.
2. Compila.
3. Instala em `%LOCALAPPDATA%\Shimeji-ee`, mantendo suas configurações.
4. Cria atalhos no Menu Iniciar e na Inicialização do Windows.
5. Abre o Shimeji de novo.

Para atualizar depois de mudar o código, rode o `.bat` de novo.

Instalador para **outro computador** (com o Java dentro, sem instalar nada lá): `build.cmd instalador`. Ele gera `target\Shimeji-ee-instalador.zip`. Veja [docs/outro-computador.md](docs/outro-computador.md).

Só compilar, sem instalar: `build.cmd`. O resultado sai em `target\Shimeji-ee.exe` e `target\Shimeji-ee.jar`.

## Configurações

| Onde | O quê |
| --- | --- |
| Botão direito no Shimeji | Comportamentos, trava de senha, "Pedir algo...", "Escutar comandos de voz" |
| Ícone na bandeja | Configurações gerais, idioma, chamar o Shimeji de volta, sair |
| `conf\settings.properties` (na instalação) | Opções do Shimeji, trava de senha (a senha é guardada só como hash) |
| `%USERPROFILE%\.shimeji-notify\notify.properties` | Notificações, voz, ações e controle entre computadores. Fica fora da pasta do Shimeji porque guarda tokens |

## Para quem mexe no código

- Java 21 e Maven (`mvnw.cmd`, não precisa instalar o Maven).
- Pacotes principais em `src/main/java/com/group_finity/mascot`:
  - `notify` (notificações e API local)
  - `lock` (trava de senha)
  - `assistant` (voz, pedidos e controle remoto)
  - `win` (Windows via JNA)
- Notas de desenvolvimento em [devnotes.txt](devnotes.txt). Histórico de mudanças em [changelog.txt](changelog.txt).
- Para integrar outro programa, use a API local: `POST http://127.0.0.1:47321/notify` e `/command`. → [integrations/README.md](integrations/README.md)

## Créditos e licença

- O Shimeji original é de Yuki Yamada (Group Finity), sob a licença zlib/libpng ([originallicense.txt](originallicense.txt)).
- O Shimeji-ee é do Shimeji-ee Group, sob a licença New BSD ([LICENSE](LICENSE)).
- Bibliotecas e artes de terceiros estão em [THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt).
- A imagem do Aizen é de Kyuna.
- O reconhecimento de voz usa o [Vosk](https://alphacephei.com/vosk) (Apache 2.0).
