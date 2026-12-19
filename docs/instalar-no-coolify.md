# Instalar o servidor no Coolify

Este guia sobe o **hub**, a parte do Aizen que liga os seus computadores entre si. Você não precisa dele para usar o Aizen em um computador só.

Para saber o que o hub faz depois de instalado, veja [servidor.md](servidor.md).

## Antes de começar

- Um **Coolify** funcionando (versão 4). Se ainda não tem, siga a [instalação oficial](https://coolify.io/docs).
- Um **domínio** na Cloudflare (plano grátis serve), por exemplo `aizen.seudominio.com.br`. Para um teste rápido, serve o endereço `sslip.io` que o Coolify gera, mas não deixe o hub assim.
- As portas **80 e 443** abertas no servidor, para o HTTPS.
- O **Aizen instalado** em pelo menos um computador com Windows ([como instalar](../README.md#instalar-no-windows)).

Vai mudar o código ou publicar atualizações suas? Então faça antes um **fork** deste repositório e use o endereço do fork no passo 1.

## 1. Criar o recurso

1. No Coolify, abra um projeto e clique em **+ New**.
2. Escolha **Public Repository** e o servidor.
3. Cole `https://github.com/duirron/shimeji-assistant` e clique em **Check Repository**.
4. Preencha:

| Campo | Valor |
| --- | --- |
| Build (Build Pack ou Build strategy) | **Docker Compose** |
| Branch | `master` |
| Base Directory | `/integrations/hub` |
| Docker Compose Location | `/docker-compose.yml` |

5. Salve. Devem aparecer dois serviços: **hub** (o servidor) e **wol** (liga computadores pela rede).

## 2. Colocar o domínio

Em **Domains**, adicione um domínio ao serviço **hub**:

- Protocolo: `https`
- Domínio: `aizen.seudominio.com.br`
- Porta: `3000`

Se a sua versão tem um campo só, escreva `https://aizen.seudominio.com.br:3000`. Esse `:3000` é a porta de dentro do container: o endereço de acesso continua sem ele.

O serviço **wol** não leva domínio.

## 3. Fazer o deploy e pegar as senhas

1. Clique em **Deploy** e espere terminar.
2. Abra o **log do serviço hub** (não o log do deploy). Na primeira vez aparecem duas senhas:

```
Password of your Aizens (type it in the Aizen): k7m2-p9xq-4tzr
Password of the panel (/painel): ...
```

- A **primeira** é digitada nos Aizens, uma vez em cada computador.
- A **segunda** abre o painel na web.

Elas ficam guardadas no servidor e não mudam nos próximos deploys. Para escolher as suas, preencha `SENHA` e `PAINEL_SENHA` em **Environment Variables** e faça o deploy de novo.

3. Abra `https://aizen.seudominio.com.br/health` no navegador. Tem que aparecer `"ok":true`.

## 4. Proteger o painel

**Faça isto logo depois do deploy.** Quem entrar primeiro com a senha é quem liga a verificação no próprio celular.

1. Abra `https://aizen.seudominio.com.br/painel` e entre com a **senha do painel**.
2. Leia o QR code com um aplicativo autenticador (Google Authenticator, Microsoft Authenticator...).
3. Digite o código de 6 números e **guarde os 8 códigos de reserva**. Cada um vale uma vez, se você perder o celular.

## 5. Conectar o primeiro Aizen

1. No computador, clique com o botão direito no Aizen > **Conectar ao servidor...**.
2. Responda no balão:
   - o endereço: `https://aizen.seudominio.com.br`
   - um nome para este computador: `trabalho`, `casa`, `ana`...
   - a **senha dos Aizens** (a primeira do log)
   - o **código de 6 números** do autenticador, o mesmo do painel. Sem o celular por perto, aperte Enter com o campo vazio e aprove o computador no painel.

Isso é pedido uma vez só. Para os próximos computadores, veja [outro-computador.md](outro-computador.md).

O servidor está funcionando, mas **ainda não está pronto para uso**. Antes de ligar outros computadores ou o acesso remoto, faça **todos** os passos de [Segurança do servidor](seguranca-do-servidor.md). Eles são obrigatórios.

## Cloudflare na frente

**Obrigatório.** Esconde o endereço do servidor e põe a proteção da Cloudflare (grátis) na frente do hub:

1. Na Cloudflare, em **Networking > Tunnels**, crie um túnel do tipo Cloudflared e copie o token (o texto que começa com `eyJ`).
2. No Coolify, no mesmo projeto do hub, crie um serviço Docker Compose com o `cloudflared` na rede do hub (a rede tem o nome do UUID da aplicação do hub), com o apelido `aizen-tunel`:
   ```yaml
   services:
     cloudflared:
       image: cloudflare/cloudflared:latest
       restart: always
       command: tunnel --no-autoupdate run
       environment:
         - TUNNEL_TOKEN=${TUNNEL_TOKEN}
       networks:
         hub:
           aliases: [aizen-tunel]
   networks:
     hub:
       name: <uuid da aplicação do hub>
       external: true
   ```
   e ponha o token em `TUNNEL_TOKEN`.
3. No túnel, em **Routes > Add route > Published application**: subdomínio `aizen`, o seu domínio e Service URL `http://hub:3000`. O túnel entrega direto ao hub, sem passar pelo proxy do Coolify.
4. No hub, ponha `CLOUDFLARE_TUNEL=aizen-tunel`: só quem chega pelo túnel tem o endereço contado pelo da Cloudflare.
5. Em **Turnstile**, crie um widget para o domínio e ponha `TURNSTILE_SITE` e `TURNSTILE_SEGREDO`.
6. Ponha `ENDERECO=https://aizen.seudominio.com.br` no hub: cada Aizen ligado confere que a sua chave funciona lá e passa a usar o endereço novo sozinho. Ou troque `servidor.url` dos Aizens para o endereço novo.

O plano grátis aceita até 100 MB por pedido; o Aizen e o painel mandam arquivos em pedaços de 64 MB, então arquivos grandes passam.

## Deploy automático a cada push

Serve para quem usa um fork, porque precisa das configurações dele no GitHub.

1. Em **Advanced > Deployment > Auto deploy**, escolha **Deploy on push (webhooks)**.
2. Em **Watch Paths**, coloque `integrations/hub/**`. Assim, mudanças só no programa do Windows não refazem o servidor. Use dois asteriscos: com um só, as subpastas não contam.
3. Se o recurso foi criado por um **GitHub App**, acabou. Se foi por **Public Repository**:
   1. No Coolify, abra **Webhooks**, crie um segredo (16 letras ou mais) na parte do GitHub, salve e copie o endereço.
   2. No GitHub, abra **Settings > Webhooks > Add webhook**. Cole o endereço e o segredo, escolha `application/json` e **Just the push event**.

Sem isso, para atualizar o servidor é só clicar em **Redeploy**.

## Avisos dos builds do Coolify

Para o Aizen contar quando um deploy começa, termina ou falha, o hub precisa ler a API do Coolify.

1. Nas configurações do Coolify, ligue o **acesso à API**. Se houver uma lista de IPs permitidos, ela precisa incluir o endereço de onde o hub chama.
2. Em **Keys & Tokens > API Tokens**, crie um token com permissão **`read`**. Com `read:sensitive`, o Aizen também conta o motivo da falha. Não dê permissão de escrita nem de deploy: ele não usa.
3. Preencha no hub e faça o deploy:

```
COOLIFY_URL=http://host.docker.internal:8000
COOLIFY_TOKEN=o-token-que-voce-criou
```

`host.docker.internal:8000` vale quando o hub roda no mesmo servidor do Coolify. Se não responder, use o endereço público, como `https://coolify.seudominio.com.br`.

Para conferir, pergunte: "Aizen, como está o servidor?".

## Todas as variáveis

Nenhuma é obrigatória. Há um modelo em [.env.example](../integrations/hub/.env.example).

| Variável | Padrão | Para quê |
| --- | --- | --- |
| `SENHA` | gerada | Senha que se digita nos Aizens |
| `PAINEL_SENHA` | gerada | Senha do painel. Use uma longa e diferente |
| `PAINEL_ZERAR` | | Ficou trancado fora do painel: `ips` libera os endereços bloqueados, `2fa` pede um celular novo, `ips 2fa` faz os dois. Age uma vez para cada valor diferente |
| `TOKEN` | gerada | Chave interna entre o hub e o wol. Se definir, use um texto aleatório com 16 letras ou mais |
| `COOLIFY_URL` | | Endereço do Coolify, para os avisos de build |
| `COOLIFY_TOKEN` | | Token de leitura da API do Coolify |
| `WATCH_PROJECTS` | todos | Só estes projetos do Coolify: `minha-loja,meu-blog` |
| `NOTIFY_PEERS` | todos | Quais computadores ouvem os avisos de build: `trabalho,casa` |
| `BUILD_START` | `true` | `false` para não avisar quando um build começa |
| `POLL_SECONDS` | `15` | De quantos em quantos segundos olhar os builds (mínimo 5) |
| `NTFY_URL` | | Tópico do [ntfy](servidor.md#aviso-no-celular-ntfy), para avisar também no celular |
| `NTFY_TOKEN` | | Se o seu ntfy pede login |
| `WOL_BROADCAST` | `255.255.255.255` | Endereço de broadcast da sua rede, se o padrão não funcionar |
| `SKILL_ID` | | Liga a [Alexa](servidor.md#alexa) |
| `DEFAULT_PEER` | `casa` | Computador que a Alexa usa quando você não diz qual |
| `ARQUIVO_MAX_MB` | `2048` | Tamanho máximo de cada arquivo enviado |
| `ARQUIVOS_TOTAL_MB` | `4096` | Espaço total para arquivos esperando entrega |
| `PROXIES` | `1` | Quantos proxies há na frente do hub. Com o proxy da Cloudflare ligado, use `2`, para os bloqueios pegarem o endereço certo |
| `RELEASE_KEY` | a do repositório | A sua chave pública de atualização, se você publica as suas versões |
| `CLOUDFLARE_TUNEL` | | O nome do container do `cloudflared` que leva o túnel direto ao hub (ex.: `aizen-tunel`): só as conexões vindas dele têm o endereço lido do `CF-Connecting-IP`. `sim` acredita em qualquer conexão; use só se o túnel for a única entrada. Sem túnel, o hub só acredita nesse cabeçalho vindo de um endereço da Cloudflare |
| `ENDERECO` | | O endereço que os Aizens devem usar (https). Um Aizen em outro endereço deste hub passa para ele sozinho, depois de conferir que a chave dele funciona lá |
| `TURNSTILE_SITE` | | Chave do site do Turnstile da Cloudflare: liga o "não sou robô" no login do painel |
| `TURNSTILE_SEGREDO` | | Chave secreta do mesmo Turnstile. Se o Turnstile não responder, o login é recusado |

## O serviço wol

Ele manda o sinal que liga um computador pela rede. Por isso usa a rede do próprio servidor (`network_mode: host`), na porta **3009**.

- **Servidor em casa:** funciona, se estiver no mesmo roteador do computador. Prepare o PC como em [Wake-on-LAN](servidor.md#ligar-o-pc-de-casa-wake-on-lan).
- **Servidor na nuvem (VPS):** não tem como alcançar a sua casa. Deixe a porta 3009 **fechada no firewall**, ou apague o serviço `wol` do `docker-compose.yml` no seu fork. O resto funciona igual.

A porta 3009 nunca precisa ficar aberta para a internet, mesmo só obedecendo com a chave interna.

## Dados e backup

| Volume | O que guarda |
| --- | --- |
| `aizen-data` | Senhas geradas, computadores, verificação em 2 etapas, arquivos esperando entrega |
| `aizen-backup` | Uma cópia por dia do que não dá para refazer, por 14 dias |

Se o volume principal voltar vazio, o hub restaura sozinho a cópia mais nova. Os dois ficam no mesmo disco: para não perder tudo junto com o servidor, inclua o `aizen-backup` no backup dele. Ao apagar o recurso no Coolify, **não marque para apagar os volumes** se quiser manter os dados.

## Atualizar

- **O servidor:** clique em **Redeploy** (ou use o deploy automático). Os Aizens se reconectam sozinhos. Se você usa um fork, atualize o fork antes (**Sync fork** no GitHub).
- **Os Aizens do Windows:** cada um pode se atualizar sozinho pelo seu servidor, mas só com versões assinadas pela **sua** chave. Para isso, use um fork e crie a chave uma vez, antes de instalar nos computadores: veja [atualização automática](acesso-remoto.md#atualização-automática). Sem isso, atualize cada computador com o `Shimeji-ee.bat` ou com o instalador novo.

## Problemas comuns

| O que acontece | O que fazer |
| --- | --- |
| `/health` mostra "no available server" ou 503 | O hub ainda está subindo ou caiu. Espere um minuto, veja se está **healthy** e leia o log |
| 502 ou 504 logo depois do deploy | Confira se o domínio está no serviço **hub**, com a porta `3000` |
| Aviso de certificado inválido | O domínio ainda não aponta para o servidor, ou as portas 80 e 443 estão fechadas |
| O build diz que não achou o compose | Base Directory `/integrations/hub` e Docker Compose Location `/docker-compose.yml`, com a barra no começo |
| Não vejo as senhas no log | Veja o log do **serviço hub**, não o do deploy. Se já passou, defina `SENHA` e `PAINEL_SENHA` e refaça o deploy |
| O Aizen diz que a senha está errada | São duas senhas: nos Aizens vai a `Password of your Aizens`. Depois de 5 erros, aquele endereço espera 15 minutos |
| O Aizen diz que falta aprovar | Entre no painel e clique em **Aprovar**, no alto da página. O pedido vale 24 horas |
| O código é recusado | Cada código vale uma vez: espere o próximo. Se continuar, acerte a hora do celular e a do servidor |
| Fiquei trancado fora do painel | Preencha `PAINEL_ZERAR` com `ips 2fa` e faça o deploy |
| O push não dispara o deploy | Veja no GitHub, em **Settings > Webhooks > Recent Deliveries**, se a entrega deu certo, e confira o Watch Paths |
| "Como está o servidor?" não fala dos apps | Confira `COOLIFY_URL`, `COOLIFY_TOKEN` e se a API do Coolify está ligada |
| Arquivo grande falha no meio (499 ou 504) | Quase sempre é o tempo limite do proxy do Coolify (`readTimeout`). Aumentar vale para todos os sites do servidor |
| "Liga o computador em casa" não faz nada | O servidor precisa estar na mesma rede, e o PC no cabo. Veja [Wake-on-LAN](servidor.md#ligar-o-pc-de-casa-wake-on-lan) |

## Sem o Coolify

O hub é um Docker Compose comum. Sem o Coolify, só não há os avisos de build. Você precisa de um proxy com HTTPS na frente.

1. Baixe e configure:

```bash
git clone https://github.com/duirron/shimeji-assistant.git
cd shimeji-assistant/integrations/hub
cp .env.example .env
```

2. O hub não abre porta no servidor. Crie um `docker-compose.override.yml` na mesma pasta, para só o proxy local chegar nele:

```yaml
services:
  hub:
    ports:
      - "127.0.0.1:3000:3000"
```

3. Suba e veja as senhas:

```bash
docker compose up -d --build
docker compose logs hub
```

4. Aponte o proxy para `127.0.0.1:3000`. Com o [Caddy](https://caddyserver.com), que cuida do HTTPS sozinho:

```
aizen.seudominio.com.br {
    reverse_proxy 127.0.0.1:3000
}
```

Em outro proxy, como o nginx, libere **WebSocket** (a tela remota usa), aumente o tempo limite e o tamanho máximo de envio, e repasse o cabeçalho `X-Forwarded-For`. Sem ele, todos os acessos parecem vir do mesmo endereço, e um bloqueio vale para todo mundo.
