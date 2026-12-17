# Interações com o Shimeji

Existe um Shimeji só: ele é um companheiro, sem clones. Você interage com ele de duas formas: pelo próprio mascote (arrastar, arremessar, botão direito) e pelo ícone dele na bandeja do Windows, ao lado do relógio. Os avisos que ele dá (email, agenda, intranet, Claude) estão em [notificacoes.md](notificacoes.md).

## No mascote

| Ação | O que acontece |
| --- | --- |
| Segurar com o botão esquerdo e arrastar | Ele fica pendurado no cursor e se debate enquanto você move |
| Soltar enquanto move o mouse | Ele é arremessado na direção e na velocidade do movimento e cai até achar chão, parede ou janela |
| Arremessar para fora da tela | Ele some e volta sozinho depois de 20 minutos, caindo do alto da tela (veja abaixo) |
| Clicar com o botão direito | Abre o menu do mascote (tabela seguinte) e pausa ele enquanto o menu estiver aberto |

Sozinho, ele anda pelo chão, sobe nas paredes, anda pelo teto, senta, deita e sobe em cima das janelas abertas. Às vezes até arrasta uma janela pela tela (dá para desligar em "Jogar janelas").

Enquanto fala, ele faz um gesto que combina com o assunto: abre uma carta no email, mexe no celular no WhatsApp, usa o notebook no aviso do Claude, quebra a engrenagem quando um build falha. Também dorme num futon quando você sai e lê um livro no modo foco. Os desenhos foram feitos com o [PROMPTS-ANIMACOES.md](../PROMPTS-ANIMACOES.md); depois de salvar uma imagem nova em `arte/novas`, `python integrations/arte/cortar.py` corta os quadros para `img/Aizen/gestos`.

### Menu do botão direito

| Item | O que faz |
| --- | --- |
| Seguir o cursor | Ele corre atrás do mouse |
| Restaurar janelas | Devolve para a tela as janelas que ele jogou para fora |
| Revelar Estatísticas | Abre uma janela de depuração com o comportamento atual, a posição e as variáveis dele |
| Definir comportamento | Lista do que ele sabe fazer (Sentar, Deitar, Escalar a parede…); escolher um faz ele fazer agora |
| Animações | Os gestos dele (tomar chá, meditar, ler, treinar com a espada...); escolher um faz ele fazer agora. Se estiver na parede ou no teto, ele desce antes |
| Comportamentos permitidos | Liga e desliga, só para esse mascote: Transformação, Jogar janelas, Efeitos sonoros e Vários monitores. "Restaurar o padrão" volta tudo ao normal |
| Pausar animações / Retomar animações | Congela ou descongela o Shimeji |
| Configurar trava de senha... | Conversa no balão dele para definir nome, senha e tempos (veja Trava de senha) |
| Trava de senha ligada | Liga e desliga a trava sem apagar a senha |
| Clima | Diz o clima agora. Na primeira vez pergunta a cidade; para trocar: Assistente > Trocar a cidade do clima |
| Assistente | Submenu com tudo o que a voz faz: hora, data, agenda, próxima reunião, lembretes, modo foco, abrir o AnyDesk, travar o computador, como está o computador e o servidor, vem aqui, programas cadastrados. Em **Outros computadores**, para cada Aizen conectado: mandar mensagem, chamar, ver como está, abrir o AnyDesk, travar e ligar. Também: pedir digitando, escutar comandos de voz e conectar ao servidor (veja [assistente.md](assistente.md)) |
| Dispensar todos | Fecha o Shimeji |

## No ícone da bandeja

| Ação | O que acontece |
| --- | --- |
| Clique esquerdo | Traz o Shimeji de volta, se ele tiver saído da tela |
| Clique direito | Abre o menu geral (tabela seguinte) |
| Clique duplo com o botão do meio | "Modo chefe": esconde todos os mascotes de uma vez. Repetir traz de volta |

| Botão do menu geral | O que faz |
| --- | --- |
| Chamar Shimeji | Traz o Shimeji de volta, se ele tiver saído da tela |
| Seguir o cursor | Todos os mascotes correm atrás do mouse |
| Restaurar janelas | Devolve para a tela as janelas jogadas para fora |
| Chamar de volta quem saiu da tela | Traz agora os mascotes que você arremessou para fora, sem esperar os 20 minutos. Mostra quantos estão fora e fica desativado quando não há nenhum |
| Comportamentos permitidos | Os mesmos interruptores do menu do mascote, para todos |
| Escolher Shimeji… | Escolhe quais personagens (pastas em `img\`) aparecem |
| Configurações | Escala, opacidade, filtros, tema, modo janela e janelas interativas |
| Linguagem | Idioma dos menus (está em português do Brasil) |
| Pausar animações / Retomar animações | Congela ou descongela todos |
| Dispensar todos | Fecha o Shimeji |

## Quando ele sai da tela

Quando um mascote sai inteiro da tela, ele fica fora pelo tempo configurado e depois volta caindo do alto, num ponto aleatório. Isso vale para a esquerda, para a direita ou para baixo, normalmente porque você o arremessou. Enquanto está fora:

- ele fica invisível e parado, sem gastar processamento com animação;
- os outros mascotes continuam normalmente;
- dá para trazer de volta antes pelo botão "Chamar de volta quem saiu da tela", no menu do ícone da bandeja.

O tempo fica em `conf\settings.properties`, na pasta do Shimeji:

```properties
# Minutos que um mascote arremessado para fora fica longe (0 = volta na hora, como antes)
OffscreenReturnMinutes=20
```

Depois de mudar, feche e abra o Shimeji. O idioma fica no mesmo arquivo: `Language=pt-BR`.

## Trava de senha

Depois de um tempo com o computador parado (30 minutos por padrão), na primeira vez que você mexer no mouse ou no teclado o mascote para onde está e pergunta, no balão dele: "Você não parece o Pedro. Me fala a senha aí!". Você responde no campo dentro do balão e aperta Enter.

Enquanto ele pergunta, o computador fica bloqueado: o mouse não mexe nem clica, e o teclado só escreve no balão dele. Tecla Windows, Alt+Tab, Alt+F4, Alt+Esc e Ctrl+Esc não funcionam, e se outra janela tentar aparecer, o balão pega o foco de volta.

- **Senha certa:** "Ah, é você, Pedro! Pode passar." e ele volta ao normal.
- **Senha errada:** na hora, mouse e teclado param de funcionar. Ele corre até a sua seta, agarra com a mão e segura pelo tempo configurado (30 segundos por padrão), com contagem regressiva no balão. Depois devolve e pergunta de novo.

**Para configurar**, clique com o botão direito no mascote e escolha "Configurar trava de senha...". A configuração é uma conversa no balão dele:

1. seu nome;
2. a senha, com no mínimo 4 caracteres (números, letras ou os dois);
3. a senha de novo, para conferir;
4. depois de quantos minutos parado ele pergunta;
5. por quantos segundos ele segura a seta se errarem.

Esc cancela a configuração. "Trava de senha ligada", no mesmo menu, liga e desliga a trava sem apagar a senha.

A senha não fica guardada: só um hash dela (PBKDF2) vai para o `conf\settings.properties`. Ctrl+Alt+Del sempre funciona (o Windows não deixa nenhum programa bloqueá-lo), e fechar o Shimeji por ali solta tudo na hora. Para travar o computador com a segurança do Windows, use Windows+L.

## Na tela de bloqueio do Windows

Diga ou escreva **"fica na tela de bloqueio"**. O Windows pede a permissão de administrador uma vez, e a partir daí ele aparece na tela de senha do Windows+L e na de entrada, depois de ligar o computador. Para tirar: **"sai da tela de bloqueio"**, ou em Configurações > Aplicativos, "Aizen na tela de bloqueio".

Nessa tela só entra programa do sistema, então isso é feito por um serviço separado (`integrations/bloqueio`), e não pelo Aizen, que tem internet, microfone e acesso remoto:

- Ele só desenha e pode ser pego com o mouse: arraste, jogue ou clique para ele pular. Não usa internet nem teclado (o campo da senha continua com o foco) e não mostra avisos lá.
- O Windows não deixa nada aparecer por cima da tela do relógio. Por isso a instalação liga a opção do próprio Windows que pula essa tela (`NoLockScreen`), e o Windows+L abre direto na da senha. Ao remover, a tela do relógio volta.
- Só vai no pacote montado com `AIZEN_BLOQUEIO=1`, porque não tem assinatura digital e o antivírus pode acusar um alarme falso.
- Fica em `C:\Program Files\Aizen`, onde só um administrador altera. As atualizações automáticas não mexem nele: para trocar pela versão nova, peça de novo "fica na tela de bloqueio".
- Se algo der errado, o motivo está em `C:\Program Files\Aizen\bloqueio.log`.

## Instalar, abrir com o Windows e trocar de personagem

O `Shimeji-ee.bat`, na pasta do projeto, faz tudo:

1. compila;
2. instala em `%LOCALAPPDATA%\Shimeji-ee`, mantendo o seu `settings.properties` (senha, nome, idioma, personagem);
3. cria atalhos no menu Iniciar e na Inicialização do Windows, para abrir sozinho quando o PC liga;
4. abre a pasta com o `Shimeji-ee.exe` selecionado.

Se o Shimeji estiver aberto, ele é fechado e aberto de novo no fim.

Personagens ficam em `img\<nome>\`. As imagens (`shime*.png`) vão em `img\<nome>\`, os movimentos (`actions.xml` e `behaviors.xml`) em `img\<nome>\conf\`, e o ícone da bandeja é o `img\<nome>\icon.png`. Personagens no formato original japonês também funcionam. O Aizen (arte de Kyuna) está em `img\Aizen\` e é o personagem ativo (`ActiveShimeji=Aizen`). Para trocar, use "Escolher Shimeji..." no menu do ícone da bandeja.
