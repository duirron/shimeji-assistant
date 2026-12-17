# Prompts de animações novas do Aizen

São 35 animações para gerar no Gemini. Cada uma tem 4 quadros e já tem uma função do Aizen escolhida para ela.

## Como usar

1. Abra uma conversa nova no Gemini e anexe [arte/aizen-referencia.png](arte/aizen-referencia.png).
2. Copie um prompt inteiro daqui, cole e envie. Peça uma animação por vez.
3. Confira a imagem:
   - é o mesmo personagem, com as mesmas cores, nos 4 quadros;
   - os 4 quadros têm o mesmo tamanho e nada está cortado;
   - o fundo é um verde só.
4. Baixe no tamanho original e salve em `arte/novas/`, com o nome indicado em cada animação.
5. Peça ao Claude: "coloca as animações novas no Aizen".

O Claude corta os quadros, tira o fundo, ajusta para o tamanho do mascote (128 x 128), cria o movimento e liga à função. O Gemini só faz os desenhos: salvar a imagem na pasta não muda nada no Aizen sozinho.

**Comece por uma só**, a de dormir, e coloque no Aizen antes de gerar o resto. Assim, se o estilo não ficar bom, dá para ajustar o prompt cedo.

## Se sair errado

Responda na mesma conversa com uma destas frases:

- **Mudou o personagem:** "O rosto e o cabelo mudaram. Refaça igual ao personagem da imagem anexada."
- **Quadros de tamanhos diferentes:** "Deixe o personagem do mesmo tamanho e na mesma posição nos 4 quadros."
- **Quadros quase iguais:** "A diferença entre os quadros está pequena. Exagere o movimento."
- **Fundo errado:** "Troque o fundo por verde puro #00FF00, liso, sem sombra."
- **Algo cortado:** "Afaste um pouco, com folga em volta do personagem em todos os quadros."

Depois de duas ou três tentativas ruins, abra uma conversa nova e anexe a referência outra vez. Os prompts não citam o nome do personagem de propósito, porque o Gemini pode recusar personagem de anime conhecido.

## Lista

| Animação | Função | Arquivo |
| --- | --- | --- |
| Dormir | soneca, quando o computador fica parado | `dormir.png` |
| Ouvindo você | comando de voz, depois de ouvir o nome dele | `ouvindo.png` |
| Pensando | enquanto procura a resposta | `pensando.png` |
| Falando | enquanto o balão dele está aberto | `falando.png` |
| Não entendi | quando o comando não é reconhecido | `nao-entendi.png` |
| Email novo | aviso de email novo e quando você pede para ler o último | `email.png` |
| Mensagem no celular | aviso do WhatsApp | `celular.png` |
| Lembrete tocando | quando um lembrete ou despertador toca | `despertador.png` |
| Olhar a agenda | quando você pergunta da agenda ou da próxima reunião | `agenda.png` |
| Ver as horas | quando você pergunta a hora ou a data | `hora.png` |
| Mandar arquivo | enviar arquivo para outro computador | `enviar-arquivo.png` |
| Receber arquivo | arquivo que chega de outro computador | `receber-arquivo.png` |
| Copiar e colar | copiar num computador e colar no outro | `copiar-colar.png` |
| Ver outra tela | ver a área de trabalho de outro computador | `luneta.png` |
| Ligar o computador | quando você pede para ligar outro computador | `ligar-pc.png` |
| Trancar o computador | quando você pede para travar o computador | `travar-pc.png` |
| Trabalhar no notebook | avisos do Claude e o VS Code | `notebook.png` |
| Chamar alguém | chamada ou mensagem entre computadores | `megafone.png` |
| Cuidar do servidor | quando você pergunta como está o servidor | `servidor.png` |
| Build quebrou | aviso de build que falhou | `build-quebrou.png` |
| Atualizando | quando ele instala uma versão nova | `atualizar.png` |
| Em guarda | trava de senha e tentativas de entrar no painel | `guarda.png` |
| Acenar | bom dia, boa noite e quando você volta | `acenar.png` |
| Agradecer | quando você diz obrigado | `reverencia.png` |
| Comemorar | humor feliz, quando algo dá certo | `comemorar.png` |
| Ficar triste | humor triste, quando algo dá errado | `triste.png` |
| Hora da pausa | aviso de pausa depois de muito tempo no computador | `alongar.png` |
| Acordar | quando você volta depois da soneca | `acordar.png` |
| Ler um livro | modo foco | `ler.png` |
| Correr | corrida normal, que hoje usa os desenhos de andar | `correr.png` |
| Tomar chá | movimento livre | `cha.png` |
| Treinar com a espada | movimento livre | `treinar-espada.png` |
| Meditar | movimento livre | `meditar.png` |
| Com calor | movimento livre; serve para o ar-condicionado, se um dia ele for ligado ao Aizen | `leque.png` |
| Com frio | movimento livre; serve para o ar-condicionado, se um dia ele for ligado ao Aizen | `frio.png` |

## Comece por estas: funções que hoje não têm desenho próprio

### Dormir

Função: soneca, quando o computador fica parado. Salve como `arte/novas/dormir.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: deitado de lado num futon baixo, com cobertor cinza-claro até o ombro e a cabeça num travesseiro branco.
Quadro 1: olhos fechados, peito baixo.
Quadro 2: peito um pouco mais alto, uma bolhinha de sono pequena no nariz.
Quadro 3: peito alto, bolha de sono maior.
Quadro 4: peito descendo, bolha pequena de novo.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Ouvindo você

Função: comando de voz, depois de ouvir o nome dele. Salve como `arte/novas/ouvindo.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com a mão em concha atrás da orelha.
Quadro 1: levando a mão à orelha.
Quadro 2: mão na orelha, cabeça inclinada para o lado.
Quadro 3: cabeça um pouco mais inclinada, olhos atentos.
Quadro 4: volta para a inclinação do quadro 2.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Pensando

Função: enquanto procura a resposta. Salve como `arte/novas/pensando.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, um braço cruzado e a outra mão no queixo.
Quadro 1: olha para a frente, mão no queixo.
Quadro 2: olha para cima.
Quadro 3: fecha os olhos e franze a testa.
Quadro 4: olha para cima com um meio sorriso, como quem achou a resposta.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Falando

Função: enquanto o balão dele está aberto. Salve como `arte/novas/falando.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, explicando algo com uma mão.
Quadro 1: boca fechada, mão na altura da cintura.
Quadro 2: boca aberta, mão subindo com a palma para cima.
Quadro 3: boca meio aberta, mão aberta na altura do peito.
Quadro 4: boca aberta, mão descendo.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Não entendi

Função: quando o comando não é reconhecido. Salve como `arte/novas/nao-entendi.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, confuso.
Quadro 1: cabeça reta, uma sobrancelha levantada.
Quadro 2: cabeça inclinada, ombros começando a subir.
Quadro 3: ombros altos e as duas palmas viradas para cima.
Quadro 4: ombros descendo, cabeça ainda inclinada.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Email novo

Função: aviso de email novo e quando você pede para ler o último. Salve como `arte/novas/email.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com um envelope branco de lacre vermelho.
Quadro 1: segura o envelope fechado com as duas mãos.
Quadro 2: abre a aba do envelope.
Quadro 3: puxa uma carta de dentro.
Quadro 4: lê a carta aberta, olhos baixos.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Mensagem no celular

Função: aviso do WhatsApp. Salve como `arte/novas/celular.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com um celular preto na mão.
Quadro 1: o celular vibra na mão, com dois risquinhos ao lado.
Quadro 2: olha para a tela do celular.
Quadro 3: toca na tela com o polegar.
Quadro 4: sorri de leve olhando para a tela.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Lembrete tocando

Função: quando um lembrete ou despertador toca. Salve como `arte/novas/despertador.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, segurando um despertador redondo de metal com dois sinos em cima.
Quadro 1: segura o despertador parado.
Quadro 2: levanta o despertador, sinos vibrando para a esquerda.
Quadro 3: despertador no alto, sinos vibrando para a direita, boca aberta avisando.
Quadro 4: abaixa o despertador.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Olhar a agenda

Função: quando você pergunta da agenda ou da próxima reunião. Salve como `arte/novas/agenda.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com uma agenda de capa preta aberta numa mão e um pincel na outra.
Quadro 1: lê a página.
Quadro 2: vira a página.
Quadro 3: faz uma anotação com o pincel.
Quadro 4: confere a página e acena com a cabeça.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Ver as horas

Função: quando você pergunta a hora ou a data. Salve como `arte/novas/hora.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com um relógio de bolso prateado preso a uma corrente.
Quadro 1: tira o relógio da manga.
Quadro 2: abre a tampa do relógio.
Quadro 3: aproxima o relógio do rosto e olha.
Quadro 4: fecha a tampa.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

## Computadores, arquivos e servidor

### Mandar arquivo

Função: enviar arquivo para outro computador. Salve como `arte/novas/enviar-arquivo.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com um avião de papel branco.
Quadro 1: segura o avião na altura do peito.
Quadro 2: leva o braço para trás, mirando para a esquerda.
Quadro 3: lança o avião, braço esticado, o avião logo à frente da mão.
Quadro 4: braço ainda esticado, o avião já perto da borda esquerda do quadro.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Receber arquivo

Função: arquivo que chega de outro computador. Salve como `arte/novas/receber-arquivo.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, pegando uma caixinha de papelão que cai de cima.
Quadro 1: olha para cima com os braços abertos, a caixa no alto do quadro.
Quadro 2: a caixa logo acima das mãos.
Quadro 3: pega a caixa nos braços, joelhos dobrados pelo peso.
Quadro 4: em pé, abraça a caixa e sorri.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Copiar e colar

Função: copiar num computador e colar no outro. Salve como `arte/novas/copiar-colar.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com folhas de papel.
Quadro 1: segura uma folha branca com linhas cinza.
Quadro 2: puxa uma segunda folha igual de trás da primeira.
Quadro 3: uma folha em cada mão.
Quadro 4: entrega uma das folhas para a esquerda.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Ver outra tela

Função: ver a área de trabalho de outro computador. Salve como `arte/novas/luneta.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com uma luneta dourada.
Quadro 1: abre a luneta com as duas mãos.
Quadro 2: leva a luneta ao olho, virado para a esquerda.
Quadro 3: inclina o corpo para a frente, olhando pela luneta.
Quadro 4: abaixa um pouco a luneta, com o olho arregalado.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Ligar o computador

Função: quando você pede para ligar outro computador. Salve como `arte/novas/ligar-pc.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, diante de um botão vermelho grande num pedestal cinza baixo, à esquerda dele.
Quadro 1: olha para o botão.
Quadro 2: levanta a mão aberta bem alto.
Quadro 3: bate no botão, que afunda.
Quadro 4: o botão se acende, com três risquinhos de luz, e ele sorri.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Trancar o computador

Função: quando você pede para travar o computador. Salve como `arte/novas/travar-pc.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com um cadeado dourado do tamanho da cabeça dele e uma chave.
Quadro 1: segura o cadeado aberto.
Quadro 2: encaixa a argola.
Quadro 3: gira a chave.
Quadro 4: mostra o cadeado fechado, com ar satisfeito.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Trabalhar no notebook

Função: avisos do Claude e o VS Code. Salve como `arte/novas/notebook.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: sentado no chão de pernas cruzadas, com um notebook cinza no colo.
Quadro 1: digita com a mão esquerda, olhos na tela.
Quadro 2: digita com a mão direita.
Quadro 3: digita rápido com as duas mãos.
Quadro 4: para e olha a tela, uma mão no queixo.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Chamar alguém

Função: chamada ou mensagem entre computadores. Salve como `arte/novas/megafone.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com um megafone branco e cinza virado para a esquerda.
Quadro 1: leva o megafone à boca.
Quadro 2: puxa o ar, peito cheio.
Quadro 3: grita no megafone, três risquinhos de som na frente.
Quadro 4: abaixa o megafone e espera.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Cuidar do servidor

Função: quando você pergunta como está o servidor. Salve como `arte/novas/servidor.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: ajoelhado ao lado de um gabinete de servidor cinza baixo, com luzinhas azuis.
Quadro 1: olha para o gabinete.
Quadro 2: aperta um parafuso com uma chave de fenda.
Quadro 3: bate de leve com a mão em cima do gabinete.
Quadro 4: limpa a testa com a manga.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Build quebrou

Função: aviso de build que falhou. Salve como `arte/novas/build-quebrou.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, segurando uma engrenagem cinza partida ao meio.
Quadro 1: segura a engrenagem inteira, mas rachada.
Quadro 2: a engrenagem se parte em duas.
Quadro 3: olha para as metades, uma em cada mão, com uma gota de suor.
Quadro 4: tenta encaixar as metades, aborrecido.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Atualizando

Função: quando ele instala uma versão nova. Salve como `arte/novas/atualizar.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, ajeitando o manto branco.
Quadro 1: puxa a gola do manto.
Quadro 2: gira o corpo, manto voando.
Quadro 3: termina o giro, manto ainda no ar.
Quadro 4: parado, arruma a manga, com um brilho pequeno no ombro.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Em guarda

Função: trava de senha e tentativas de entrar no painel. Salve como `arte/novas/guarda.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, com uma katana de cabo escuro na bainha.
Quadro 1: mão no cabo da espada, olhar sério.
Quadro 2: puxa a espada até a metade.
Quadro 3: espada na frente do corpo, em posição de defesa.
Quadro 4: mesma posição, um brilho correndo pela lâmina.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

## Humor e saudações

### Acenar

Função: bom dia, boa noite e quando você volta. Salve como `arte/novas/acenar.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, acenando com uma mão.
Quadro 1: mão subindo.
Quadro 2: mão no alto, inclinada para a esquerda.
Quadro 3: mão no alto, inclinada para a direita.
Quadro 4: mão no alto, inclinada para a esquerda, olhos fechados sorrindo.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Agradecer

Função: quando você diz obrigado. Salve como `arte/novas/reverencia.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, fazendo uma reverência japonesa.
Quadro 1: reto, mãos juntas na frente.
Quadro 2: corpo inclinado um pouco.
Quadro 3: corpo bem inclinado, olhos fechados.
Quadro 4: voltando a ficar reto, com um sorriso leve.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Comemorar

Função: humor feliz, quando algo dá certo. Salve como `arte/novas/comemorar.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: pulando de alegria.
Quadro 1: joelhos dobrados, pronto para pular.
Quadro 2: no ar, braços para cima, olhos fechados de alegria.
Quadro 3: ponto mais alto do pulo, confete pequeno azul e amarelo em volta.
Quadro 4: de volta ao chão, punho fechado para cima.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Ficar triste

Função: humor triste, quando algo dá errado. Salve como `arte/novas/triste.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: sentado no chão abraçando os joelhos, com uma nuvenzinha cinza em cima da cabeça.
Quadro 1: olha para o chão.
Quadro 2: a nuvem solta duas gotas de chuva azul-claras.
Quadro 3: encosta a testa nos joelhos, mais gotas caindo.
Quadro 4: levanta os olhos, quase sem chuva.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Hora da pausa

Função: aviso de pausa depois de muito tempo no computador. Salve como `arte/novas/alongar.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, se alongando.
Quadro 1: dedos entrelaçados na frente do corpo.
Quadro 2: braços esticados para cima, na ponta dos pés.
Quadro 3: corpo inclinado para a esquerda, braços no alto.
Quadro 4: corpo inclinado para a direita, braços no alto.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Acordar

Função: quando você volta depois da soneca. Salve como `arte/novas/acordar.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: sentado no chão, cabelo um pouco bagunçado.
Quadro 1: olhos quase fechados.
Quadro 2: boceja com a mão na frente da boca.
Quadro 3: estica os braços para cima.
Quadro 4: esfrega um olho e abre o outro.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Ler um livro

Função: modo foco. Salve como `arte/novas/ler.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: sentado no chão de pernas cruzadas, lendo um livro de capa azul.
Quadro 1: lê o lado esquerdo do livro.
Quadro 2: lê o lado direito do livro.
Quadro 3: vira a página.
Quadro 4: ajeita o livro, muito concentrado.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

## Para quando ele está à toa

### Correr

Função: corrida normal, que hoje usa os desenhos de andar. Salve como `arte/novas/correr.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: correndo para a esquerda, visto de lado, corpo inclinado para a frente e manto voando para trás.
Quadro 1: perna direita bem à frente, pé tocando o chão.
Quadro 2: as duas pernas juntas embaixo do corpo.
Quadro 3: perna esquerda bem à frente, pé tocando o chão.
Quadro 4: os dois pés fora do chão, pernas abertas.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Tomar chá

Função: movimento livre. Salve como `arte/novas/cha.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: sentado no chão sobre os joelhos, com uma xícara branca com vapor.
Quadro 1: segura a xícara com as duas mãos.
Quadro 2: sopra o vapor.
Quadro 3: bebe de olhos fechados.
Quadro 4: abaixa a xícara e suspira contente.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Treinar com a espada

Função: movimento livre. Salve como `arte/novas/treinar-espada.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, treinando com uma katana de cabo escuro.
Quadro 1: espada erguida acima da cabeça.
Quadro 2: corta para baixo, rastro branco em arco.
Quadro 3: espada embaixo, corpo inclinado.
Quadro 4: volta a espada para o lado do corpo.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Meditar

Função: movimento livre. Salve como `arte/novas/meditar.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: sentado de pernas cruzadas, olhos fechados e mãos nos joelhos.
Quadro 1: sentado no chão.
Quadro 2: flutua um pouco acima do chão.
Quadro 3: flutua mais alto, manto balançando, brilho branco fino em volta.
Quadro 4: desce um pouco.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Com calor

Função: movimento livre; serve para o ar-condicionado, se um dia ele for ligado ao Aizen. Salve como `arte/novas/leque.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, se abanando com um leque branco.
Quadro 1: leque aberto perto do rosto, uma gota de suor.
Quadro 2: leque inclinado para a esquerda, cabelo mexendo.
Quadro 3: leque inclinado para a direita, cabelo mexendo.
Quadro 4: para e limpa a testa.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

### Com frio

Função: movimento livre; serve para o ar-condicionado, se um dia ele for ligado ao Aizen. Salve como `arte/novas/frio.png`.

```text
Use o personagem da imagem anexada. Mantenha exatamente o mesmo personagem e o mesmo estilo: chibi de cabeça grande, cabelo castanho com uma mecha caída no rosto, manto branco comprido com faixa rosa-escura na cintura, contorno preto grosso, cores chapadas com pouca sombra.

Desenhe uma folha de animação quadrada com 4 quadros, numa grade de 2 colunas por 2 linhas, na ordem: em cima à esquerda, em cima à direita, embaixo à esquerda, embaixo à direita.

Ação: em pé, enrolado num cobertor cinza-claro.
Quadro 1: encolhido no cobertor.
Quadro 2: treme para a esquerda, dentes batendo.
Quadro 3: treme para a direita.
Quadro 4: sopra as mãos para esquentar.

Regras:
- O personagem fica virado para a esquerda, do mesmo tamanho e no mesmo lugar nos 4 quadros. Só muda o que a ação pede.
- Corpo inteiro e objetos dentro do quadro, com folga em toda a volta.
- Fundo liso de uma cor só, verde puro #00FF00, igual nos 4 quadros. Sem chão, sombra, cenário, linhas ou molduras.
- Nada de verde no personagem nem nos objetos.
- Sem texto, letras, números ou marca d'água.
```

## Para criar outra animação

Copie qualquer prompt e troque só a linha "Ação" e os 4 quadros. Funciona melhor com um objeto só, grande e fácil de reconhecer, porque o Aizen aparece pequeno na tela. O quadro 4 deve combinar com o 1, já que a animação se repete.

## Crédito

O desenho original do Aizen é de Kyuna, que pede para manter os créditos e o arquivo [LeiaMe.rtf](img/Aizen/LeiaMe.rtf) ao modificar as imagens.
