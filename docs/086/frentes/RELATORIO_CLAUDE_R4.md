# RELATORIO_CLAUDE_R4 · laCreme 0.8.6 PRE R4 · Interface do Segundo Cérebro

- **Base:** kit `laCreme_086_PRE_R4_CLAUDE` (PRE R2 consolidado + patch Muse R3).
- **Base conferida:** pelo `SHA256_BASE.txt`. Só os três arquivos abaixo divergem dele depois da rodada.
- **Perímetro:** só arquivos da frente Claude. Nada de versão, assinatura, dependências, Gradle, manifesto, ponte JS ou asset.
- **Sem APK, sem contas, sem dados reais.** Nenhum teste físico foi feito.

## Arquivos

| Arquivo | Situação | SHA-256 (12) base → novo |
|---|---|---|
| `HelenaAndroid/app/src/main/java/br/com/helena/BrainScreen.kt` | alterado | `0630a9ba02dd` → `24ec350444bd` |
| `HelenaAndroid/app/src/main/java/br/com/helena/BrainReviewScreen.kt` | alterado | `375562dea981` → `b7c72a3ce8bf` |
| `HelenaAndroid/app/src/main/java/br/com/helena/BrainTrashScreen.kt` | alterado | `58e01127af67` → `b8fc3626a8b0` |
| `HelenaAndroid/app/src/main/java/br/com/helena/R4UiCleanup.kt` | novo | `d2870d1c6296` |
| `HelenaAndroid/app/src/main/java/br/com/helena/R4UiReview.kt` | novo | `ef74fc264573` |
| `HelenaAndroid/app/src/test/java/br/com/helena/R4UiCleanupTest.kt` | novo | `372c944218f0` |
| `HelenaAndroid/app/src/test/java/br/com/helena/R4UiReviewTest.kt` | novo | `d3f8097fdc39` |

- **Remoções:** nenhuma.
- **`Visual086BrainGraph.kt`:** intocado (grafo e visual R2 preservados).
- **Assinatura de `BrainScreen`:** inalterada.
- **Evidências** (fora de `HelenaAndroid/`, não vão para o app): `evidencias/CLAUDE_R4/`, com 19 renders e o harness `RenderR4Test.kt` + `RenderBase084.kt`. O harness usa um stub fictício (`R4StubControl`, prévia e resumo de demonstração) que existiu só na cópia de render e não está no pacote.

## 1 · Limpeza (prioridade do teste físico)

**Problema da 085:** selecionar 12 protegidos só os tirava da memória ativa, e os quatro projetos de teste continuavam visíveis.

**Acesso.** Organização ganhou um cartão **Limpeza**, no topo, com dois botões separados:
- **Gerenciar projetos · N**: abre uma página própria, no estilo da Lixeira, com voltar.
- **Zerar memória**: em vermelho, abre a mesma página no outro modo.

A confirmação de lixeira com protegidos de projeto agora diz "Tirar da memória ativa não remove projetos da lista" e oferece **Gerenciar projetos**. A mensagem depois de desativar também aponta para lá.

**Seleção.**
- A lista mostra **nome e ID real** (`ProjectDocument.id`, em fonte mono), mais quantos itens da memória vêm de cada projeto.
- A busca vale por nome (sem acento e sem caixa) ou por trecho do ID.
- A seleção pode ser individual ou em lote: "Selecionar todos" ou "Selecionar resultados (N)".
- Projetos são lidos **de novo do `ProjectStore`** ao abrir e depois de aplicar. A lista recebida por parâmetro não é usada após o sucesso. `BrainScreen` também passa a usar a lista lida de novo (`knownProjects`) para "Abrir projeto".

**Fluxo.** Escolher → **Ver prévia** → prévia legível → caixa "Li a prévia e quero…" → **Aplicar** → resultado.
- A prévia vem de `r4Preview`, em IO, e é exibida como dado. Junto dela aparecem a seleção (nome + ID) e o texto fixo do que permanece.
- **Exatamente um modo por vez:**
  - Projetos: IDs não vazios + `false`, só IDs presentes na lista atual.
  - Memória: conjunto vazio + `true`.
- **Aplicar** chama `r4Apply` com o mesmo pedido e o mesmo texto da prévia.
- **Mudança de seleção ou de modo:** descarta a prévia e desmarca a confirmação.
- **Duplo toque:** os botões ficam desabilitados durante o trabalho, e há uma trava atômica (`R4SingleFlight`). Dois toques no mesmo quadro geram **uma** chamada, verificado no render.
- **Cancelar:**
  - antes de aplicar, a qualquer momento, inclusive durante a prévia (o job é cancelado);
  - voltar do sistema volta da prévia para a seleção;
  - durante a aplicação, voltar é ignorado. A aplicação roda em `NonCancellable`, para o resultado nunca se perder.
- **Depois do sucesso:** recarrega grafo, revisão, protegidos e projetos. Limpa seleção, foco, nó aberto, marcações, "desfazer lixeira" e avisos antigos.
- **Falha** (exceção): mensagem segura (sem controle, sem credencial, até 240 caracteres), "Voltar" e "Nova prévia". Nunca há sucesso simulado: o resultado mostra só o resumo devolvido por `r4Apply`.
- **Análise da memória em andamento:** prévia e aplicação ficam bloqueadas, com o motivo.
- **O que diferencia as ações:** o cartão "O que cada ação faz", em Organização, cobre:
  - ocultar;
  - tirar da memória ativa;
  - reativar;
  - lixeira;
  - excluir definitivamente;
  - gerenciar projetos;
  - zerar memória.
- **O que permanece** (texto fixo do contrato): fontes compartilhadas, arquivos externos, abas, contas, credenciais, conversas, integrações e tarefas. Também diz que há backup antes e que a falha do backup bloqueia a limpeza.

## 2 · Revisão coerente

**Problema da 085:** com o Gemini em 503 na parte 1/9 e seis pendências, a tela mostrava "Tudo revisado".

A causa era que "Tudo revisado" dependia só de não haver propostas. Agora `r4ReviewStatus` decide um estado único, nesta ordem:

| Estado | O que a tela mostra |
|---|---|
| Em andamento | "Análise em andamento" |
| Falhou | "A análise parou na parte N de M", com o motivo, por exemplo "Serviço indisponível · HTTP 503" |
| Interrompida | "Análise interrompida na parte N de M" |
| Parcial | partes por analisar e partes com trechos para refazer |
| Concluída | com propostas aguardando |
| Análise incompleta salva | partes pendentes lidas por `pendingParts`, inclusive depois de reabrir o app |
| Tudo revisado | só sem propostas, sem execução e sem nenhuma parte pendente |

- **Um cartão só** traz barra, motivo, contagens e "Ver partes". O contador ambíguo "Pendências" (partes, não propostas) saiu dessa tela.
- **Retomar partes pendentes** só aparece com ação real:
  - documento ainda ativo;
  - nada em execução;
  - o app não ocupado.
- **Como retoma:** abre o seletor de analisador já existente, com o motor anterior pré-escolhido se ainda estiver disponível, e "Recomeçar" desmarcado. O executor retoma só as partes que faltam (`remainingSections`), sem reenviar as concluídas. Uma API externa continua exigindo a autorização marcada.
- **Avisos antigos:**
  - o aviso da última análise (`runner.notice`) aparece só na Revisão, pode ser dispensado e não aparece com outra análise rodando;
  - fora da Revisão, se a análise falhou ou parou, há só um atalho "… · ver na Revisão";
  - as mensagens da tela são limpas ao trocar de aba.

## Testes reais

As duas cópias temporárias estão fora do kit e foram descartadas. Nelas, um stub de `r4Preview`/`r4Apply` existiu só para compilar. Ele não está na entrega, e a entrega não define essas funções.

| Execução | Comando | Resultado |
|---|---|---|
| Cópia limpa (só o stub) | `bash gradlew -PhelenaPreview=true --no-configuration-cache --continue :app:testDebugUnitTest :app:lintDebug` | **56 suítes, 512 testes, 0 falhas, 0 erros, 3 ignorados** (491 da base + 21 novos). Lint **0 erros**, 20 avisos, os mesmos da base, nenhum nos arquivos R4 |
| Cópia de render (+ Robolectric 4.14.1 e ui-test só nela, 360×800 dp) | `RenderR4Test` | **19 renders**, todos passaram |

**Testes novos:**
- `R4UiCleanupTest`, 12 testes:
  - exatamente um modo;
  - só IDs reais;
  - aplicar exige a prévia vigente e a confirmação;
  - a prévia cai com a mudança de seleção;
  - cancelar sim, menos durante a aplicação;
  - recarregar mantém só o que existe;
  - busca por nome e ID;
  - trava contra duplo toque;
  - mensagem segura;
  - textos do que permanece e das ações;
  - protegidos de projeto apontam para Gerenciar;
  - seleção legível.
- `R4UiReviewTest`, 9 testes:
  - o cenário 503 1/9 não vira "Tudo revisado";
  - em andamento não oferece retomar;
  - interrompida;
  - parcial;
  - concluída com e sem propostas;
  - estados vazios e análise salva;
  - falha prevalece sobre interrupção;
  - o aviso antigo só aparece na Revisão e pode ser dispensado;
  - alvo da retomada pelo lote.

**Renders** (`evidencias/CLAUDE_R4/renders/`):
- **Seleção e busca:** seleção a 100% e 130%; busca por ID; lista vazia.
- **Prévia:** a 130%; confirmada.
- **Resultado:** resultado; lista recarregada sem os removidos.
- **Falhas:** na prévia ("projeto em execução"); na aplicação ("a prévia mudou").
- **Zerar memória:** a 130%; com a prévia.
- **Bloqueios:** bloqueado por análise; duplo toque com 1 chamada.
- **Organização** a 130%, com o guia das ações aberto.
- **Revisão:** 503 a 130%; em andamento; tudo revisado; interrompida com proposta.

**O que faltou executar:**
- **`BrainScreen` inteira:** não foi renderizada, porque depende de `HelenaChat` e do `BrainStore` em disco. A integração foi verificada por compilação e pelos componentes isolados.
- **Teclado:** só verificado em código (ação de busca fecha o teclado, `imePadding`), sem o IME real.
- **Botão voltar:** só por leitura do código (`BackHandler` interno com prioridade).
- **Implementação real da Muse:** os testes contra ela ficam para a união.

## Dependências entre frentes

- **Muse:**
  - `r4Preview`/`r4Apply` exatamente como no contrato, em `br.com.helena`;
  - mensagens de exceção já seguras e legíveis, porque a tela mostra até 240 caracteres;
  - a remoção precisa refletir em `ProjectStore.list()`, que é o que a tela relê.
  - Se a "lista ativa" de projetos ficar em outro lugar, a Muse informa, e eu troco `loadProjects` em `BrainScreen` (uma linha).
- **Codex:** ao sair de MEMORY, atualizar `chat.projects` e a seleção global sem reativar os removidos. Dentro da Memória a tela já não depende dessa lista depois de aplicar.
- **Integrador:**
  - nenhuma ligação extra em `MainActivity`;
  - sem a Muse, o app **não compila**, porque a entrega consome as duas funções e, de propósito, não traz stub.

## Roteiro curto no A14

1. Com os 4 projetos de teste, abra Memória › Organização › Gerenciar projetos. Confira nomes e IDs.
2. Busque por um trecho do ID. Selecione 2, use "Ver prévia" e depois Cancelar. Nada muda.
3. Selecione os 4 e gere a prévia. Troque um item: a prévia some. Gere de novo, marque a confirmação e toque **duas vezes rápido** em Aplicar. Deve haver um único resultado.
4. Confira a lista recarregada sem os 4. O grafo e a Biblioteca não devem mostrar derivados exclusivos. Saia da Memória: os projetos não podem voltar (frente Codex). Reinicie o app: não podem reaparecer.
5. Zerar memória: a prévia mostra que os projetos permanecem. Aplique e confira os projetos intactos.
6. Na Revisão, com o Gemini indisponível (ou rede desligada), a tela deve mostrar "A análise parou…", e não "Tudo revisado". Retome: só as partes restantes rodam. Interrompa e confira "Análise interrompida".
7. Repita com a fonte em 130%, o teclado aberto na busca, rolagem longa e o voltar do sistema em cada etapa (durante "Aplicando…" o voltar não deve fazer nada).
