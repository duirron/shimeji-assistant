# Segurança do servidor (obrigatório)

O hub liga os seus computadores e pode mostrar a tela deles. Quem invadir o servidor chega perto disso. Por isso **todos os passos desta página são obrigatórios** antes de usar o acesso remoto ou de ligar o hub a mais de um computador.

Esta página não esconde nada de quem ataca, e nem precisa. A proteção vem das suas senhas, chaves e regras, não de segredo sobre como o projeto funciona. **Nunca publique os seus valores**: endereço IP, domínio, e-mails liberados, tokens, ID do túnel, senhas e códigos de reserva.

Nos exemplos, troque:

| No exemplo | Pelo seu |
| --- | --- |
| `aizen.seudominio.com.br` | O endereço do hub |
| `coolify.seudominio.com.br` | O endereço do painel do Coolify |
| `<IP de casa>` | O IP de onde você usa a API do Coolify, se usar |

## Lista rápida

Marque cada item. O resto da página explica como fazer.

- [ ] Senhas longas e diferentes em `SENHA` e `PAINEL_SENHA`
- [ ] Verificação em 2 etapas no painel do hub, logo depois do primeiro deploy
- [ ] Turnstile no login do painel
- [ ] O hub atrás de um túnel da Cloudflare, sem porta publicada
- [ ] Só as portas 80 e 443 abertas para a internet, **inclusive as que o Docker publica**
- [ ] SSH só com chave, sem senha e, se puder, só por uma rede interna ou VPN
- [ ] O painel do Coolify só pelo túnel, protegido pelo Cloudflare Access
- [ ] O painel do Coolify recusado quando alguém chega pelo IP do servidor
- [ ] A API do Coolify fechada por IP ou por token de serviço
- [ ] Atualizações automáticas do sistema e bloqueio de quem erra o login
- [ ] Backup guardado no próprio servidor (ou em outro servidor seu)
- [ ] Conferir a chave de cada computador novo
- [ ] Acesso remoto ligado só nos computadores que precisam

## 1. Senhas do hub

- `SENHA` é a senha dos Aizens. Quem gravar um login pode testar senhas fora do ar, então use **pelo menos 20 caracteres**, de um gerenciador de senhas.
- `PAINEL_SENHA` abre o painel. Use outra, também longa.
- Nunca mande essas senhas por mensagem, e-mail ou foto. Se mandou, troque.

## 2. Verificação em 2 etapas do painel

Faça **logo depois do primeiro deploy**: quem entrar primeiro com a senha é quem liga a verificação no próprio celular. Guarde os 8 códigos de reserva fora do computador. [Como fazer](instalar-no-coolify.md#4-proteger-o-painel)

## 3. Túnel da Cloudflare na frente do hub

Com o túnel, o hub não fica exposto pelo IP do servidor, e a Cloudflare filtra ataques antes de chegarem a ele.

1. Crie o túnel e o serviço `cloudflared` na rede do hub, com o apelido `aizen-tunel` ([passo a passo](instalar-no-coolify.md#cloudflare-na-frente)).
2. A rota do túnel aponta para `http://hub:3000`, direto ao hub.
3. No hub, ponha `CLOUDFLARE_TUNEL=aizen-tunel`. Só quem chega pelo túnel tem o IP contado pelo cabeçalho da Cloudflare. Sem isso, qualquer um poderia mentir o próprio IP e fugir do bloqueio por tentativas.
4. Ponha `ENDERECO=https://aizen.seudominio.com.br` para os Aizens já ligados passarem a usar o endereço novo sozinhos.
5. Tire o domínio do hub no Coolify (ou deixe só o do túnel), para ele não responder também pelo proxy do servidor.

## 4. Turnstile no login do painel

Na Cloudflare, em **Turnstile**, crie um widget só para o domínio do hub e ponha `TURNSTILE_SITE` e `TURNSTILE_SEGREDO` no hub. Ele barra robôs que testam senhas no painel. Não inclua no widget domínios de teste que você não usa mais.

## 5. Firewall: só 80 e 443

Feche tudo o que não for 80 e 443. Com o túnel, até essas duas só precisam ficar abertas para os outros sites do servidor.

**Atenção:** o `ufw` **não bloqueia as portas que o Docker publica**. O Docker passa por cima dele. Para essas, use a cadeia `DOCKER-USER`, comparando a porta original da conexão:

```bash
# Coolify: painel (8000) e tempo real (6001, 6002). Troque pelas portas que o seu servidor publica.
iptables -I DOCKER-USER -p tcp -m conntrack --ctorigdstport 8000 --ctdir ORIGINAL -j DROP
iptables -I DOCKER-USER -p tcp -m conntrack --ctorigdstport 6001 --ctdir ORIGINAL -j DROP
iptables -I DOCKER-USER -p tcp -m conntrack --ctorigdstport 6002 --ctdir ORIGINAL -j DROP
```

Guarde essas regras para voltarem depois de reiniciar (por exemplo com `iptables-persistent`). Confira de **fora** do servidor, por exemplo do celular sem Wi-Fi, que `http://IP-DO-SERVIDOR:8000` não abre.

O serviço `wol` do hub usa a porta 3009: **nunca** a abra para a internet.

Antes de mexer no firewall de um servidor com outros sites, combine um horário: uma regra errada derruba todos eles.

## 6. SSH

No `/etc/ssh/sshd_config`:

```
PasswordAuthentication no
PermitRootLogin prohibit-password
```

Entre só com chave. Se o seu provedor tem rede interna, console web ou VPN, libere a porta 22 só por eles (`ufw allow from <rede interna> to any port 22`) e feche para o resto. Teste uma segunda sessão antes de fechar a primeira, para não ficar trancado do lado de fora.

## 7. O Coolify atrás do túnel e do Access

O painel do Coolify manda em todos os projetos do servidor. Ele não pode ficar aberto para a internet.

1. No mesmo túnel (ou em outro), crie uma rota para `coolify.seudominio.com.br` apontando para o Coolify pela rede interna do Docker.
2. Na Cloudflare, em **Zero Trust > Access > Applications**, crie uma aplicação para `coolify.seudominio.com.br`:
   - política **Allow** só para os e-mails de quem administra;
   - login por **One-time PIN** (código no e-mail) ou outro provedor com 2 etapas.
3. Crie uma segunda aplicação só para o caminho `/webhooks` do mesmo domínio, com política **Bypass**. É por onde o GitHub avisa o Coolify de um push. Não libere nenhum outro caminho.
4. Se você usa a **API** do Coolify de fora, crie uma aplicação para `/api` com **Bypass** só para `<IP de casa>`, ou use um **token de serviço** do Access. Nunca um Bypass para todo mundo.
5. Ligue também a verificação em 2 etapas da conta do Coolify.

## 8. Recusar o Coolify pelo IP do servidor

Mesmo com o túnel, o proxy do servidor (Traefik) ainda responde ao domínio do Coolify para quem apontar o DNS direto para o IP. Recuse esse caminho com um arquivo dinâmico do proxy. No Coolify: **Servers > Proxy > Dynamic Configurations**:

```yaml
http:
  middlewares:
    so-pelo-tunel:
      ipAllowList:
        sourceRange: ["127.0.0.1/32"]
  routers:
    coolify-so-pelo-tunel:
      rule: Host(`coolify.seudominio.com.br`)
      entryPoints: [http, https]
      middlewares: [so-pelo-tunel]
      service: noop@internal
      priority: 10000
```

Quem chegar pelo IP recebe 403. Quem vem pelo túnel não passa pelo proxy e continua entrando. Confira que os outros sites do servidor continuam abrindo depois de salvar.

Em **Settings > Advanced**, preencha também **Allowed IPs** da API, se a sua versão tiver.

## 9. Manutenção do servidor

- `unattended-upgrades` ligado, para as correções de segurança do sistema.
- `fail2ban` ligado para o SSH.
- Atualize o Coolify e o proxy quando ele avisar, de preferência num horário com pouco uso.
- Chaves SSH e tokens antigos que você não usa mais: apague.
- Backup do hub (pasta de dados) **no próprio servidor ou em outro servidor seu**, nunca num computador pessoal que vive fora de casa.

## 10. No dia a dia

- **Conferir a chave.** Quando um computador novo entra, pergunte ao Aizen dele "qual a sua chave" e compare com o que os outros mostram. Se a chave de um computador mudar sem motivo, não aprove.
- **Aprovar só quem você conhece.** Os outros Aizens avisam quando um computador entra ou pede para entrar.
- **Acesso remoto desligado** nos computadores que não precisam. Quando ligado, o Aizen sempre diz quem está vendo. Use "só deixar ver" quando não precisar de controle, e **Travar quando eu sair** quando sair de uma tela de outra pessoa.
- **Cortar na hora** um computador perdido ou roubado, pelo painel.
- **Trocar as senhas** se alguma vazou, e de tempos em tempos.

## Como conferir

Faça de fora do servidor (por exemplo, pelo celular sem Wi-Fi):

| Teste | Esperado |
| --- | --- |
| `https://aizen.seudominio.com.br/health` | `"ok":true` |
| `https://coolify.seudominio.com.br` | Tela de login do Cloudflare Access |
| `http://IP-DO-SERVIDOR:8000` | Não abre |
| `curl -k --resolve coolify.seudominio.com.br:443:IP-DO-SERVIDOR https://coolify.seudominio.com.br` | `403` |
| `ssh root@IP-DO-SERVIDOR` de uma rede de fora | Recusado ou sem resposta |

Achou uma falha no projeto? Veja como contar em [SECURITY.md](../SECURITY.md).
