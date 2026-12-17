# Contribuir

Ideias, correções e traduções são bem-vindas, em português ou inglês. *Issues and pull requests in English are welcome.*

## Antes de abrir uma issue

- Diga a versão do Windows, o que você fez, o que esperava e o que aconteceu.
- O `ShimejieeLog0.log`, na pasta instalada, costuma ter o erro. Ele guarda títulos de avisos: apague o que for pessoal.
- **Nunca publique** o `notify.properties`, senhas, tokens, nem o endereço do seu servidor.
- Falha de segurança? Não abra issue: veja [SECURITY.md](SECURITY.md).

## Como o projeto é dividido

| Pasta | O que é |
| --- | --- |
| `src/main/java/com/group_finity/mascot` | O programa do Windows (Java 21, Swing, JNA) |
| `.../notify` | Avisos e a API local |
| `.../assistant` | Voz, pedidos, servidor, acesso remoto, clima |
| `.../lock` | Trava de senha |
| `.../win` | Chamadas do Windows |
| `integrations/hub` | O servidor (Node 22, Express, ws) |
| `integrations/bloqueio` | Serviço opcional da tela de bloqueio |
| `integrations/claude-code` | Ligação com o Claude Code |
| `img/Aizen` | Desenhos e comportamentos do personagem |

Mais detalhes em [devnotes.txt](devnotes.txt).

## Compilar e testar

O programa do Windows, com JDK 21 ou mais novo:

- `build.cmd` gera o `.exe` em `target`, sem instalar.
- `Shimeji-ee.bat` compila e também instala.

O servidor, sem Docker (no PowerShell):

```
cd integrations\hub
npm install
$env:DATA_DIR = "$env:TEMP\aizen-hub"
node server.js
```

As senhas aparecem na tela, e o painel fica em `http://127.0.0.1:3000/painel`.

Não há testes automáticos. Conte no pull request como você testou.

## Mandar uma mudança

1. Faça um fork e crie um branch.
2. Mude uma coisa por vez e siga o estilo do arquivo.
3. O que o Aizen fala e os menus são em português do Brasil. Comentários no código são em inglês.
4. Mudou como algo funciona? Atualize o documento em `docs` e o [changelog.txt](changelog.txt).
5. Só mande imagens que você fez ou que tem permissão para distribuir.

Ao contribuir, você concorda que o seu código use a [licença New BSD](LICENSE) do projeto.
