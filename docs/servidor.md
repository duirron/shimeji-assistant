# O Aizen no servidor (Coolify)

O **hub** é a parte do Aizen que mora no seu servidor, com o Coolify. **Todos os Aizens se conectam a ele sozinhos**, só de saída (HTTPS), como um navegador. Nos computadores não precisa instalar nada nem abrir porta. Pelo hub:

- **Os Aizens conversam entre si**: mensagens, "chama o luiz", "abre o acesso remoto em casa". Veja [outro-computador.md](outro-computador.md).
- **Os builds do Coolify são anunciados.** Quando um deploy começa, os Aizens avisam "Começou o build do loja-web". Quando termina, avisam "Subiu o build do loja-web!" e comemoram, ou "O build do loja-web falhou" e ficam emburrados.
- **Computadores desligados são ligados** (Wake-on-LAN): "Aizen, liga o computador em casa". Cada Aizen conta ao hub o endereço MAC do seu PC, então não precisa configurar.
- **Você sabe como está o servidor**: "Aizen, como está o servidor?" responde algo como "O servidor está no ar, mas 1 de 6 apps não está rodando: api (exited). Computadores conectados: casa, trabalho".
- **A Alexa é atendida**: "Alexa, pede pro assistente aizen ligar o computador de casa".

```
Aizen (trabalho) ──HTTPS──┐            ┌──── servidor (casa) ───────────────────┐
Aizen (casa)     ──HTTPS──┼──────────> │ hub ──API──> Coolify                   │
Aizen (ana)      ──HTTPS──┘            │  └──> wol ──broadcast──> PC de casa    │
Alexa            ──HTTPS─────────────> │                                        │
                                       └────────────────────────────────────────┘
```

Cada Aizen fica "perguntando" ao hub se tem algo para ele, numa conexão que espera até 25 segundos (long polling). Por isso os pedidos chegam na hora, sem nenhuma porta aberta nos computadores.

O código está em [integrations/hub](../integrations/hub).

## 1. Subir o hub

1. No Coolify, crie um recurso **Docker Compose** a partir deste repositório, com base directory `/integrations/hub` (o arquivo é o [docker-compose.yml](../integrations/hub/docker-compose.yml)).
2. Dê ao serviço **hub** um domínio com HTTPS, por exemplo `https://aizen.seudominio.com.br`, porta 3000.
3. Faça o deploy. No **log do hub** aparece: `Password of your Aizens (type it in the Aizen): k7m2-p9xq-4tzr`. Essa é a senha que você digita nos Aizens. Ela fica salva no volume, então não muda no próximo deploy. Para escolher a sua, use a variável `SENHA`.
4. Confira se `https://aizen.seudominio.com.br/health` responde com `"ok":true`.
5. No seu computador: botão direito no Aizen > **Conectar ao servidor...** e responda endereço, nome do computador e senha.

Para cada push subir o hub sozinho:

- **Watch paths** da aplicação: `integrations/hub/**`. Assim, mudanças só no Aizen do Windows não refazem o hub. Com `*` no lugar de `**` as subpastas não contam.
- Se a aplicação usa um **GitHub App** do Coolify que enxerga o repositório, não falta nada. Se usa a fonte **Public GitHub**, crie um webhook no repositório (Settings > Webhooks): endereço `https://SEU-COOLIFY/webhooks/source/github/events/manual`, tipo `application/json`, só o evento push, e o segredo que está na aba **Webhooks** da aplicação.

Tudo o mais é opcional. Variáveis de ambiente no Coolify:

| Variável | Exemplo | Para quê |
| --- | --- | --- |
| `COOLIFY_URL` | `https://coolify.seudominio.com.br` | Endereço do Coolify, para os builds (o endereço interno, com a porta 8000, pode responder 404) |
| `COOLIFY_TOKEN` | token de **Keys & Tokens > API tokens** (`read`; com `read:sensitive` ele também diz o motivo da falha) | Para ver builds e apps |
| `WATCH_PROJECTS` | `byorder` | Só os builds e apps desses projetos do Coolify (padrão: todos) |
| `NOTIFY_PEERS` | `trabalho,casa` | Quem ouve os avisos de build (padrão: todos os conectados) |
| `BUILD_START` | `false` | Para não avisar quando um build começa |
| `WOL_BROADCAST` | `192.168.0.255` | Broadcast da sua rede, se o padrão `255.255.255.255` não funcionar |
| `NTFY_URL` | `https://ntfy.seudominio.com.br/aizen-x7k2` | Avisos de build também no celular |
| `SKILL_ID` | `amzn1.ask.skill....` | Liga a Alexa (veja abaixo) |
| `DEFAULT_PEER` | `casa` | Computador da Alexa quando você não diz qual |
| `SENHA` | | Para escolher a senha dos Aizens, em vez da gerada |
| `PAINEL_SENHA` | | Senha do painel (/painel), em vez da gerada |
| `PAINEL_ZERAR` | `2fa` | Para quem ficou trancado fora do painel: `ips` libera os endereços bloqueados, `2fa` pede um celular novo, `ips 2fa` faz os dois. Age uma vez para cada valor diferente |
| `TOKEN` | | Chave interna que os Aizens recebem ao entrar com a senha (gerada sozinha) |

O serviço **wol** usa a rede do próprio servidor (`network_mode: host`), porque o "pacote mágico" do Wake-on-LAN é um broadcast na rede de casa, e de dentro de um container isso não chega lá. Ele escuta na porta 3009 e só obedece com o token.

## Backup

Uma vez por dia o hub copia as senhas geradas, a chave, os computadores e o histórico de builds para um volume separado, o **aizen-backup**. As cópias ficam **só no servidor**, por 14 dias, e nunca vão para os computadores. O pacote de atualização não entra: o `publicar.cmd` gera outro.

- Se o volume principal voltar vazio, o hub restaura sozinho a cópia mais nova ao iniciar.
- O painel mostra a data da última cópia.
- Os dois volumes ficam no mesmo disco: se o servidor inteiro se perder, as cópias se perdem junto.

## Painel dos Aizens

Pelo painel você também vê e controla a tela dos computadores, manda mensagens e acompanha os builds. Veja [acesso-remoto.md](acesso-remoto.md).

Em **`https://<endereço do hub>/painel`** você vê todos os Aizens instalados, com nome, se está ligado agora, último contato e desde quando ele existe. Em **Mais**, cada um tem:

| Botão | O que faz |
| --- | --- |
| **Desativar** | Bloqueia aquele Aizen na hora. Ele avisa no balão "Este Aizen foi desativado no painel do servidor" e fica sem servidor, sem mensagens, comandos ou avisos. Nem com a senha ele consegue entrar de novo |
| **Reativar** | Devolve o acesso. Ele volta sozinho em até 5 minutos, sem pedir nada |
| **Remover** | Apaga o Aizen do servidor e invalida a chave dele. Para voltar, ele precisa entrar de novo com a senha (botão direito > Conectar ao servidor) |

O painel tem **senha própria** (`PAINEL_SENHA`), diferente da senha dos Aizens. Assim, quem só tem a senha dos Aizens (por exemplo, quem usa o PC de casa) não consegue mexer no painel. Se você não definir uma, ela é gerada e aparece no log do hub.

Por que dá para bloquear um só: cada Aizen recebe **a própria chave** quando entra com a senha. O servidor guarda só um resumo (hash) de cada chave. Desativar ou remover um não afeta os outros.

### Verificação em 2 etapas e bloqueio

Na primeira entrada, o painel mostra um QR code para o aplicativo autenticador do celular e, depois, 8 códigos de reserva (cada um vale uma vez). Daí em diante, ele pede a senha e o código juntos.

- 3 erros, da senha ou do código: aquele endereço de internet espera 30 minutos.
- Mais 3 erros: o endereço é bloqueado de vez. Para liberar, entre por outra rede (o 4G do celular, por exemplo) e use **Segurança > Liberar**.
- Uma entrada certa zera a contagem. Os Aizens avisam quando alguém erra 3 vezes.
- Trancado por fora e sem celular: no Coolify, preencha `PAINEL_ZERAR` com `ips 2fa` e faça o deploy.
- O bloqueio vale para a entrada do painel. Os Aizens daquela rede continuam funcionando.

## Mandar arquivos

- **De um computador para outro:** botão direito no Aizen > Outros computadores > nome > **Mandar arquivo...**, ou arraste o arquivo para a conversa. Também dá para soltar o arquivo em cima do Aizen, ou pedir: "manda um arquivo pro trabalho".
- **Do painel (também no celular):** em **Arquivos**, escolha o computador e os arquivos.
- **Do computador para o celular:** Outros computadores > **Mandar arquivo para o painel (celular)...**, e depois **Baixar** no painel.

O arquivo chega em `Downloads\Aizen`. Ele só é salvo, nunca aberto, e o Windows avisa antes de rodar um programa que veio assim. Passa pelo servidor e é apagado de lá assim que chega, ou em 24 horas. O limite é 2 GB por arquivo e 4 GB esperando ao mesmo tempo (`ARQUIVO_MAX_MB` e `ARQUIVOS_TOTAL_MB`), e o hub sempre deixa 5 GB livres no disco. Para não receber em um computador: `arquivos.receber=false` no `notify.properties`.

## Ligar o PC de casa (Wake-on-LAN)

> **Importante:** o "pacote mágico" só funciona dentro da mesma rede. O hub precisa rodar num servidor **na sua casa**, ligado no mesmo roteador do PC. Se o seu Coolify está na nuvem (uma VPS), o "liga o computador de casa" não chega até lá. Todo o resto funciona normalmente.

No PC de casa, uma vez só:

1. **BIOS/UEFI:** ligue "Wake on LAN" (às vezes aparece como "Power On by PCI-E").
2. **Windows:** Gerenciador de Dispositivos > placa de rede > Propriedades:
   - Na aba **Gerenciamento de energia**, marque "Permitir que este dispositivo ative o computador".
   - Na aba **Avançado**, ligue "Wake on Magic Packet".
3. **Desligue a "Inicialização rápida":** Painel de Controle > Opções de Energia > Escolher a função dos botões de energia. Com ela ligada, o Wake-on-LAN costuma falhar.
4. Use **cabo de rede**. Pelo Wi-Fi, quase nunca funciona.
5. Abra o Aizen nesse PC uma vez, com ele ligado no cabo: ele conta o MAC ao servidor sozinho.

Depois diga "Aizen, liga o computador em casa".

- O servidor manda o sinal, e quando o Aizen de casa acordar (depois que alguém entrar no Windows), o seu Aizen avisa "O computador casa ligou!".
- O **AnyDesk** já funciona na tela de login, antes de alguém entrar.

## Aviso no celular (ntfy)

O [ntfy](https://ntfy.sh) manda notificações para o celular.

1. No Coolify, crie o serviço **ntfy** (está nos serviços prontos, "One-click services") com um domínio, por exemplo `https://ntfy.seudominio.com.br`.
2. No celular, instale o app **ntfy**, adicione o seu servidor e assine um tópico com nome difícil de adivinhar, por exemplo `aizen-3f9c1b7e`.
3. Nos computadores, para o alarme da trava de senha: `celular.ntfy=https://ntfy.seudominio.com.br/aizen-3f9c1b7e`. Se o ntfy exigir login, coloque também `celular.ntfy.token`.
4. No hub, para os builds: `NTFY_URL=https://ntfy.seudominio.com.br/aizen-3f9c1b7e`.

Quando alguém erra a senha, o celular recebe "Alguém errou a senha no computador trabalho às 14:32", com a foto se `trava.foto=true`.

## Alexa

1. Em [developer.amazon.com/alexa/console/ask](https://developer.amazon.com/alexa/console/ask), crie uma skill **Custom**, idioma **Português (BR)**, com hospedagem **Provision your own**.
2. Copie o Skill ID para a variável `SKILL_ID` do hub.
3. Em **Interaction Model > JSON Editor**, cole o [interaction-model.pt-BR.json](../integrations/hub/interaction-model.pt-BR.json) e clique em **Build**.
4. Em **Endpoint**, escolha HTTPS, coloque `https://aizen.seudominio.com.br/alexa` e marque "My development endpoint has a certificate from a trusted certificate authority".
5. Na aba **Test**, ative o modo "Development". A skill fica disponível nas Alexas da sua conta, sem publicar.

Exemplos:

- "Alexa, pede pro assistente aizen abrir o acesso remoto em casa"
- "Alexa, pede pro assistente aizen ligar o computador de casa"
- "Alexa, pede pro assistente aizen ver como está o servidor"
- "Alexa, abre o assistente aizen" e depois "trava o computador do trabalho"

O hub confere a assinatura da Amazon e o Skill ID, então só a sua skill consegue usá-lo.

## Segurança

- Para entrar, o Aizen manda a senha para `/login` e recebe a chave de acesso, que guarda cifrada com a senha. Depois de 5 senhas erradas, o endereço espera 15 minutos.
- Todas as outras rotas, menos `/health` e `/alexa`, exigem a chave. A rota `/alexa` é protegida pela assinatura da Amazon.
- Os computadores não aceitam conexões de fora: são eles que vão até o hub. Cada um só executa o que está no seu `servidor.permitir`.
- Quem souber a senha pode mandar mensagens e os comandos permitidos para os seus Aizens. Para trocar, mude `SENHA` e `TOKEN` no Coolify, e os Aizens vão pedir para entrar de novo (botão direito > Conectar ao servidor).
- O token de API do Coolify só precisa de leitura.
