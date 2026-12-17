# Segurança

## Contar uma falha

**Não abra uma issue pública.** Na página do projeto no GitHub, use **Security > Report a vulnerability**: só quem mantém o projeto vê. Diga o que acontece, como repetir e qual o impacto.

*In English: please report vulnerabilities privately, through Security > Report a vulnerability.*

Só a versão mais nova do branch `master` recebe correções. O projeto é mantido no tempo livre, sem prazo garantido de resposta.

## Como ele protege você

- Os computadores só fazem conexões de saída para o hub. Nenhuma porta é aberta neles para a rede.
- Cada Aizen tem a própria chave, protegida pelo Windows (DPAPI). O servidor guarda só um hash, e dá para cortar um computador pelo painel.
- Um computador novo só entra com a senha e o código do autenticador, ou com a aprovação no painel.
- O painel tem senha própria, verificação em 2 etapas e bloqueio por endereço.
- O acesso remoto vem desligado, e o Aizen avisa quem está vendo.
- As atualizações são assinadas (Ed25519). A chave privada fica só no computador de quem publica.
- Outro computador só pode pedir ações de uma lista fixa (`servidor.permitir`).
- A API local só aceita o próprio computador e exige um token.

## O que você precisa saber

- **Quem controla o hub conseguiria ver o que passa por ele.** Telas, mensagens e arquivos vão por HTTPS até o servidor, mas não são cifrados de ponta a ponta. Use um servidor seu.
- Quem entra no **painel** ou tem um **computador aprovado** chega à tela dos computadores que permitem. Use senhas longas e diferentes, ligue a verificação em 2 etapas do painel logo depois do deploy e só aprove computadores que você conhece. Os outros Aizens avisam quando um computador entra ou pede para entrar.
- O `notify.properties` pode ter senhas em texto, como a do Nextcloud. Não compartilhe.
- A **trava de senha** do Aizen afasta curiosos, mas não substitui o bloqueio do Windows (Windows+L).
- O **programa não tem assinatura digital**. Baixe só daqui e, se puder, compile você mesmo.
- O serviço `wol` usa a porta 3009 do servidor. Não a abra para a internet.
