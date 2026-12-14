# Shimeji-ee: o mascote que avisa

## O que é

O Shimeji-ee é um mascote de desktop que anda pela tela. Nesta versão ele também avisa quando chega um email, quando um evento da agenda está perto, quando há notificação nova na intranet ou quando o Claude termina uma tarefa. Nessas horas, o próprio mascote para onde está e fala num balão, como um assistente.

Ele roda no Windows com Java 21. Depois de configurados, os avisos funcionam sozinhos; o único outro programa que precisa ficar aberto é o Outlook.

## Como ele aparece na tela

Quem dá o recado é o próprio mascote que está andando na tela, onde ele estiver. Ele para e aparece um balão de fala ao lado dele, com o título em negrito, a mensagem e uma linha pequena: "Clique para abrir" ou "Clique para fechar". Quando os avisos acabam, ele volta a fazer o que estava fazendo.

```
                         +---------------------------+
                         | Email novo de Maria Silva |   (o)
                         | Reunião amanhã às 10h     |>  /|\
                         | Clique para abrir         |   / \
                         +---------------------------+  mascote
```

- **Do lado com espaço:** o balão fica à esquerda do mascote. Se ele estiver encostado na borda esquerda da tela, o balão vai para a direita.
- **Por cima de tudo:** o balão fica acima de qualquer programa aberto, mas não rouba o foco. Você continua digitando normalmente.
- **Clique esquerdo no balão:** abre o item (o email ou evento no Outlook, a página da intranet, ou traz o VS Code para frente).
- **Clique direito:** só fecha.
- **Sem clique:** o balão some sozinho depois de 15 segundos. Eventos da agenda ficam 30 segundos.
- **Mouse em cima:** enquanto o mouse está sobre o balão, o tempo para de contar, para dar tempo de ler.
- **Vários avisos:** aparecem um de cada vez, em fila. O balão mostra quantos ainda estão esperando, por exemplo "mais 2 avisos". A fila guarda no máximo 20.
- **Nenhum mascote na tela** (todos fora da tela ou dispensados): aí um mascote entra pela borda direita, na metade da altura, só para dar o recado. A imagem dele é o `shime1.png` do primeiro personagem ativo, ou a definida em `peek.image` (veja [Configuração](#configuração)).
## O que ele avisa

São cinco fontes de aviso. As três primeiras o próprio Shimeji consulta sozinho; as duas últimas chegam pela API local.

| Fonte | Quando avisa | O que o balão diz | Clique no balão |
| --- | --- | --- | --- |
| Email (Outlook) | Chegou email novo não lido na Caixa de Entrada depois que o Shimeji abriu. Confere a cada 30 s | "Email novo de Fulano" + assunto | Abre o email no Outlook |
| Agenda (Outlook) | Faltam 10 minutos ou menos para um evento. Eventos de dia inteiro são ignorados | "Evento em 8 minutos (14:30)" + nome e local | Abre o evento no Outlook |
| Intranet (Nextcloud) | Apareceu notificação nova. Confere a cada 60 s. Ao abrir, diz quantas não lidas existem | "Notificação nova na intranet" + texto da notificação | Abre a página da notificação |
| Claude Code | O Claude terminou uma tarefa ou precisa de você (permissão, pergunta), e o VS Code não está em foco | "Claude terminou (projeto)" + começo da resposta, ou "Claude precisa de você" | Traz o VS Code para frente |
| Outros programas e IAs | Qualquer script ou IA que chame a API local | O título e a mensagem enviados | Abre o link ou o programa indicado, se houver |

Se chegarem mais de três notificações da intranet de uma vez, elas viram um aviso só com o total.

## Como buildar e abrir

Um duplo clique no `build.cmd` gera tudo: o programa, o `Shimeji-ee.exe` e um zip pronto para usar.

1. Tenha um Java 21 ou mais novo. Não precisa ser o padrão do sistema: o `build.cmd`, o `.bat` e o `.exe` procuram sozinhos, nesta ordem:
   - `SHIMEJI_JAVA_HOME`;
   - `JAVA_HOME`, se for 21 ou mais;
   - os JDKs do jabba (`%USERPROFILE%\.jabba\jdk`);
   - o Java que vem com o Android Studio.

   O `JAVA_HOME` do sistema nunca é alterado, então projetos que usam o JDK 17 continuam iguais.
2. Na pasta do projeto, dê dois cliques no `build.cmd`. Não precisa instalar o Maven. O primeiro build demora mais, porque baixa as ferramentas uma única vez.
3. Abra o Shimeji de uma destas formas:
   - `target\Shimeji-ee-1.0.23\Shimeji-ee\Shimeji-ee.exe`;
   - o `Shimeji-ee.bat` da raiz do projeto, que usa a pasta gerada pelo build.
4. Para levar a outro computador, use o `target\Shimeji-ee-1.0.23.zip`.
5. Deixe o Outlook clássico (desktop) aberto, para os avisos de email e agenda.

O `.exe` é refeito em todo build, então nunca é editado à mão. Ele procura o Java 21 no `SHIMEJI_JAVA_HOME`, no `JAVA_HOME`, no `PATH`, no Android Studio e no registro do Windows, e ignora versões abaixo da 21. Se não achar nenhum, oferece a página de download do Java.

Para mudar a versão do programa, altere no `pom.xml` as duas linhas `<version>` e `<exe.version>`. O Windows exige quatro números no `.exe`, por exemplo `1.0.24.0`.

## Configuração

Tudo fica no arquivo `%USERPROFILE%\.shimeji-notify\notify.properties`, criado na primeira vez que o Shimeji abre. Depois de editar, feche e abra o Shimeji de novo.

| Opção | Padrão | Para que serve |
| --- | --- | --- |
| `peek.image` | vazio (usa o `shime1.png` do mascote ativo) | Imagem do mascote que espia |
| `peek.seconds` | 15 | Segundos na tela sem clique |
| `outlook.enabled` | true | Liga os avisos do Outlook |
| `outlook.mail` | true | Avisa emails novos |
| `outlook.reminderMinutes` | 10 | Minutos de antecedência dos eventos (0 desliga) |
| `outlook.pollSeconds` | 30 | De quanto em quanto tempo olha o Outlook |
| `nextcloud.enabled` | false | Liga os avisos da intranet |
| `nextcloud.url` | vazio | Endereço da intranet |
| `nextcloud.user` | vazio | Seu usuário da intranet |
| `nextcloud.appPassword` | vazio | Senha de app (nunca a senha normal) |
| `nextcloud.pollSeconds` | 60 | De quanto em quanto tempo olha a intranet |
| `nextcloud.summaryOnStart` | true | Diz o total de não lidas ao abrir |
| `api.enabled` / `api.port` | true / 47321 | Liga a API local e escolhe a porta |

**Para ligar a intranet:** no Nextcloud, clique no seu avatar e vá em Configurações > Segurança > "Criar nova senha de app". Depois, no `notify.properties`:

1. cole a senha gerada em `nextcloud.appPassword`;
2. preencha `nextcloud.url` e `nextcloud.user`;
3. mude `nextcloud.enabled` para `true`.

## API local para IAs e scripts

Qualquer programa no mesmo computador pode fazer o mascote falar com um `POST` em `http://127.0.0.1:47321/notify`. O pedido precisa do token que está em `%USERPROFILE%\.shimeji-notify\token`.

| Campo | Obrigatório | O que faz |
| --- | --- | --- |
| `title` | sim | Primeira linha do balão, em negrito |
| `message` | não | Texto abaixo do título |
| `seconds` | não | Tempo na tela |
| `link` | não | Página aberta no navegador ao clicar |
| `focus` | não | Programa trazido para frente ao clicar, por exemplo `Code.exe` |
| `unlessForeground` | não | Não mostra o aviso se você já estiver num destes programas |
| `source` | não | Nome de quem mandou, só para o log |

A resposta é `shown` (mostrou) ou `skipped` (pulou porque você já estava no programa). `GET /health` diz se o Shimeji está rodando e não precisa de token.

No PowerShell, o jeito mais fácil é o script pronto:

```powershell
& "$env:USERPROFILE\.shimeji-notify\shimeji-notify.ps1" -Title "Build terminou" -Message "Todos os testes passaram"
```

O script sai sem erro mesmo com o Shimeji fechado, então nunca atrapalha quem chamou. O Claude Code usa esse mesmo caminho: dois hooks no `~/.claude/settings.json` chamam o `claude-hook.ps1` quando ele termina ou precisa de você. Detalhes em [integrations/README.md](../integrations/README.md).

## Privacidade e segurança

Nada sai do computador, exceto as consultas à própria intranet.

- **Outlook:** o Shimeji só lê o Outlook que já está aberto, sem senha. Ele lê remetente, assunto, horário e local, mas não o corpo dos emails.
- **Intranet:** usa uma senha de app, que você pode revogar a qualquer momento no Nextcloud sem mexer na sua senha normal. Ela fica em texto puro no `notify.properties`, por isso o arquivo mora no seu perfil, fora da pasta do Shimeji e do repositório.
- **API local:** só aceita conexões do próprio computador (127.0.0.1) e exige o token. Uma página aberta no navegador não consegue mandar avisos.
- **Logs:** o `ShimejieeLog0.log`, na pasta do Shimeji, registra o título de cada aviso mostrado.

## Limitações e problemas conhecidos

- **Outlook fechado = sem avisos de email e agenda.** Só funciona com o Outlook clássico; o "novo Outlook" e o Outlook na web não são lidos.
- **Possível alerta de segurança do Outlook** ("um programa está tentando acessar…"), se o antivírus não for reconhecido pelo Outlook.
- **Ainda não testado com dados reais:** a chegada de um email, um evento da agenda e a ligação com a intranet. Já foram testados o visual, a API, a regra do foco e o aviso do Claude.
- **Emails que chegam com o Shimeji fechado** nunca são avisados, nem quando ele abre de novo; só os que chegam com ele aberto.
- **Tela cheia:** um jogo ou vídeo em tela cheia exclusiva pode ficar por cima do mascote.
- **Hooks do Claude:** se o aviso não aparecer, abra `/hooks` uma vez no Claude Code ou reinicie-o para recarregar as configurações.
