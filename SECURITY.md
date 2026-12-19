# Segurança

## Contar uma falha

**Não abra uma issue pública.** Na página do projeto no GitHub, use **Security > Report a vulnerability**: só quem mantém o projeto vê. Diga o que acontece, como repetir e qual o impacto.

*In English: please report vulnerabilities privately, through Security > Report a vulnerability.*

Só a versão mais nova do branch `master` recebe correções. O projeto é mantido no tempo livre, sem prazo garantido de resposta.

## Como ele protege você

- Os computadores só fazem conexões de saída para o hub. Nenhuma porta é aberta neles para a rede.
- Cada Aizen tem a própria chave, protegida pelo Windows (DPAPI). O servidor guarda só um hash, e dá para cortar um computador pelo painel.
- A senha não passa pela rede: o Aizen prova que a conhece (PBKDF2 com 210 mil voltas e HMAC sobre um desafio de uso único), e a chave do computador volta cifrada com ela.
- Os comandos chegam por um WebSocket que o servidor abre para cada Aizen: nada de perguntar ao servidor a cada poucos segundos. O Aizen se apresenta como `Aizen/<versão> (Windows)`.
- **Ponta a ponta entre os Aizens.** Cada Aizen tem um par de chaves X25519, guardado pelo Windows (DPAPI). Comandos, respostas e arquivos entre dois Aizens vão cifrados (AES-256-GCM) para a chave do outro: o hub só repassa. Pedidos velhos, repetidos ou mexidos são recusados, e cada resposta só abre presa ao seu pedido. Um arquivo aparece no servidor só como `arquivo.aizen`.
- **Tela remota cifrada de ponta a ponta.** Cada conexão combina chaves novas (ECDH P-256) com as chaves fixas dos dois Aizens, e imagem, mouse e teclado vão em AES-GCM. O hub vê só o tamanho e o ritmo das mensagens.
- A primeira chave de cada computador é guardada na primeira vez que ele aparece. Se ela mudar depois, o Aizen para de mandar coisas para lá e pergunta: compare com o que o Aizen do outro computador responde a "qual a sua chave".
- O login do painel pode ter o Turnstile da Cloudflare (`TURNSTILE_SITE` e `TURNSTILE_SEGREDO`), e o hub entende o endereço verdadeiro de quem vem pela Cloudflare.
- Um computador novo só entra com a senha e o código do autenticador, ou com a aprovação no painel.
- O painel tem senha própria, verificação em 2 etapas e bloqueio por endereço.
- O acesso remoto vem desligado, e o Aizen avisa quem está vendo.
- As atualizações são assinadas (Ed25519). A chave privada fica só no computador de quem publica.
- Outro computador só pode pedir ações de uma lista fixa (`servidor.permitir`).
- A API local só aceita o próprio computador e exige um token.

## O que você precisa saber

- **O que o hub ainda vê:** quem fala com quem, quando, os nomes dos computadores, o tamanho das coisas e o que vai para o **painel** no navegador (avisos, a lista de computadores e o texto dos comandos dados por ele). A tela vista pelo navegador é cifrada, mas a página vem do próprio hub: um hub alterado poderia trocá-la. Use um servidor seu.
- **A senha dos Aizens pode ser testada fora do ar** por quem gravar um login (cada tentativa custa 210 mil voltas de PBKDF2). Use uma senha longa em `SENHA`.
- O firewall de uma empresa continua vendo que existe uma conexão com o seu servidor e quanto passa por ela. O conteúdo ele não lê.
- Quem entra no **painel** ou tem um **computador aprovado** chega à tela dos computadores que permitem. Use senhas longas e diferentes, ligue a verificação em 2 etapas do painel logo depois do deploy e só aprove computadores que você conhece. Os outros Aizens avisam quando um computador entra ou pede para entrar.
- O `notify.properties` pode ter senhas em texto, como a do Nextcloud. Não compartilhe.
- A **trava de senha** do Aizen afasta curiosos, mas não substitui o bloqueio do Windows (Windows+L).
- O **programa não tem assinatura digital**. Baixe só daqui e, se puder, compile você mesmo.
- O serviço `wol` usa a porta 3009 do servidor. Não a abra para a internet.
