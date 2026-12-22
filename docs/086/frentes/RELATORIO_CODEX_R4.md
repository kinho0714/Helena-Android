# laCreme Android · 0.8.6 PRE R4 · Codex

**Estado da entrega** — patch sobre o kit Codex PRE R4. A consulta R3 e a entrega ao chat estão ligadas. Falta uma ligação no motor compartilhado para fechar o fluxo persistente após recuperar uma resposta. Não aprovar a integração como final antes da ligação e da validação conjunta.

## Aplicação e escopo

SHA-256 do ZIP recebido `882b5395bc3bec24cc0fe32bbc5639025cd6b07ccd1e2ac0b5cefa998da55d4d`. Na extração original, 486/486 entradas de SHA256_BASE.txt conferiram. Li LEIA_PRIMEIRO.md, CONTRATO_R4.md, contexto/RELATORIO_MUSE_R3.md e os contratos reais da ponte. Use o consolidado PRE R2 + Muse R3. Sobreponha somente a árvore HelenaAndroid/ do patch na raiz do kit, após conferir alterações concorrentes. Se algum desses caminhos já mudou, faça merge de três vias usando a base desse kit.

Em HelenaAndroid/app/src/main/java/br/com/helena/ foram alterados

- CodexRunner.kt — reconexão, consulta R3, atestação, BUSY, bloqueios por vínculo e tentativa.
- CodexBridge.kt — reconhecimento do cartão de revisão de tentativa com fingerprint. A transmissão exige também a prova de retomada no runner.
- CodexProfiles.kt e CodexUi.kt — diagnóstico, recuperação, solicitação única e aprovação.
- HelenaChat.kt e HelenaChatScreen.kt — ciclo da seleção, cabeçalho, teclado e atualização de projetos.
- MainActivity.kt — saída de MEMORY e inventário antes do planejador e dos provedores.
- Novo R4CodexProtocol.kt — validação de recibos, seleção, inventário, tempo de validade e transição pura.

Novo teste HelenaAndroid/app/src/test/java/br/com/helena/R4CodexTest.kt. Remoções — nenhuma. Sem stubs, APK, assinatura, cache, mudanças em Gradle, versão, manifesto, JS, asset ou protótipo 087. Os números atuais da base continuam intactos.

## Decisões e limites

1. O fluxo comum continua usando consultar na sessão original. Perda da sessão leva à conferência. A volta ao primeiro plano, a verificação do perfil autorizado e a ação Recuperar sem reenviar podem consultar uma tarefa já tentada em CHECK. Descoberta por prova do perfil e portas derivadas, sem porta fixa. Em 404 de sessão comprovado na sondagem, renova a conexão uma vez, só para leitura. Não confundir indisponibilidade, HTTP de autenticação, resposta incompatível, login do executor, cota e último estado conhecido. Um processo 0.8.4.1 que indicou ready em outro momento não comprova a causa da falha no app.
2. recuperar é opcional. Requer canal verificado, servidor e perfil correspondentes, projeto autorizado, conversa existente, tarefa original, schema compatível com o destino atual, ferramenta anotada para leitura e nova conferência após a chamada. Usa IntegrationsRunner.callTool com checkTool. Os únicos argumentos são destino e tarefa. Nenhum iniciar ou executar na recuperação. Não há fallback por troca de conta. A ausência da ferramenta, uma resposta expirada ou a falta de vínculo inequívoco mantém a conferência. Registros antigos sem follow ou sem conversa rastreável não são adotados.
3. Texto final não vazio e sem indícios de credenciais, tarefa exata, situacao concluido e pronto booleano verdadeiro permitem entrega de resposta confirmada. incerto e falso permitem só evidência identificada. Demais formatos não são aceitos. Entrega local pelo officeId estável de appendSkillEntries, com distinção de evidência e resultado. Consulta concorrente protegida por ID. A deduplicação no histórico usa o mecanismo já existente. O retorno não vira instrução executável.
4. BUSY indisponivel no formato da ponte habilita revisão explícita, mantendo tarefa, argumentos, perfil e destino. A decisão de reconhecer BUSY usa a mensagem que o motor persiste. Se o texto mudar, a opção falha fechada. O botão reabre a aprovação, sem enviar. Uma impressão da tentativa fica em preferências privadas codex-r4-retry, sem prompts, sessão ou segredo. Exige autorização atual e o fingerprint original na aprovação manual. Mudança de contrato ou destino bloqueia. Timeout ou CHECK genérico não autorizam retry. A ponte R3 conserva a reserva e a reivindicação atômica para o mesmo ID e hash. Não há garantia além da retenção dos recibos.
5. Envio direto continua restrito ao prefixo explícito e concessão prévia. Antes da transmissão revalida estado_codex por sessão e canal com TTL de 30 segundos, relógio monotônico mais validade de observadoEm. Voltar ao fundo invalida o cache. Relógio incoerente, falha ou revogação não liberam envio direto. Seleção no chip vale um pedido, inclusive em erro, e não concede envio direto. O destino pode ser cancelado no compositor. A mudança de conversa ou projeto limpa a seleção.
6. Sem destino, perguntas de inventário usam configurações, abas e equipe locais, lista de projetos ativos e tarefas do escritório do espaço atual. Sem inferir login ou testar APIs. O reconhecimento é lexical. Não cobre toda formulação livre nem substitui a central de atividades.
7. Ao deixar MEMORY, a lista local é relida. Se a seleção desapareceu, limpa-se o ID ativo e volta-se à conversa geral, aguardando o fim de eventual resposta. IDs ausentes não podem voltar via seleção obsoleta. Muse é responsável pelo armazenamento, limpeza e backup. Claude mantém a assinatura da tela. Não há dependência de stubs. Conferir em conjunto se a limpeza terminou antes de sair. Se a UI permitir sair durante apply, aguardar o retorno de apply ou sinalizar afterMemoryR4 após sucesso na thread principal.

## Instruções separadas para o integrador do motor

O contrato exclui WorkflowEngine.kt e WorkflowRunner.kt. followBridge aceita apenas consultar em REPLY. resolveCheck com null declara que nada foi enviado e permite repetição. Nunca usar essa via para uma resposta recuperada. O patch entrega o texto ao chat e deixa o registro em CHECK, sinalizando isso. Não escreve por fora do lock. A função r4Recovered calcula e valida o novo estado, mas só o dono do motor pode persistir a transição.

Proposta de ligação em WorkflowEngine.kt, dentro da classe. Validar no consolidado antes de aplicar. O código abaixo é instrução externa, não foi incorporado ou compilado.

```kotlin
internal suspend fun acceptR4(expected: WorkflowRun, receipt: R4CodexReceipt,
    result: McpToolResult): WorkflowOutcome = lock.withLock {
    val actual = locate(expected.id, expected.projectId)
        ?: return@withLock WorkflowOutcome.Refused("Execução ausente.")
    val next = actual.r4Recovered(receipt, expected, result, port.now())
        ?: return@withLock WorkflowOutcome.Refused("Recibo inválido ou execução alterada.")
    put(next)
    if (next.steps.size == 1) complete(next.id)
    WorkflowOutcome.Ok("Resposta recuperada.", get(next.id))
}
```

Em CodexRunner.fetchReceipt, para confirmado, depois das verificações de canal e antes da entrega, agendar via chat.workflows.act a chamada acceptR4(r, receipt, result), rechecando autorização, canal, sessão e origem no instante de aplicar. Usar o retorno publicado para atualizar a UI e confirmed somente se Ok. Para uma etapa, deixar complete/deliver entregar com o mesmo officeId workflow:<id>, sem o append paralelo. Para revisão posterior, manter a entrega parcial na conversa e PAUSED até decisão do usuário. Não passar evidência incerta a acceptR4. Remover do motor a mensagem absoluta de que outra sessão jamais recebe resposta. Evoluir o erro BUSY para campo estruturado validando a tarefa antes de persistir, em vez de depender da redação. Testar corrida com cancelamento, mudança de vínculo, gravação interrompida e duas recuperações concorrentes sob o lock.

## Migração reversível no Termux

Nenhuma operação em aparelho foi realizada. O asset app/src/main/assets/helena-bridge.zip tem SHA-256 `40332cb8b0e0c20e5e5db0c170cf7d2ec904229e54f54c546019070daed6d79b`. ZIP íntegro, 16/16 entradas idênticas a tools/<entrada>. Versão interna 0.8.5. Não encontrei hash antigo bloqueando o cliente ou seus testes em app/src. Diferenciar pacote, versão em disco e processo ativo. Confirmar recuperar em tools/list.

Antes de migrar, aguardar o fim de trabalhos, anotar perfis e conferir os comandos de status do README da ponte. Exportar o asset, conferir o hash, extrair em diretório temporário privado, parar os serviços pelo controlador, guardar a pasta de código atual com nome único e mover a nova pasta para ~/helena-bridge. Iniciar os mesmos perfis, verificar versão, instância e ferramentas. Para voltar, parar os serviços, guardar o código novo em outro caminho e restaurar a pasta de código anterior. Nunca apagar recibos, ~/.helena-083, autenticações ou configurações. A ponte anterior ignora sidecars. Retenção R3 de respostas de até 24 h ou 512 por projeto/perfil. Os recibos terminais têm política separada de poda acima de 2.000 e mais de 30 dias. Não forçar downgrade do app nem limpar armazenamento.

## Roteiro físico pendente · Galaxy A14

1. Teclado aberto, projeto A. Selecione Business 1, confira cabeçalho, cancele e pergunte “Quais IAs tenho disponíveis?”. Repita com projetos e tarefas. Verifique zero chamadas externas.
2. Arme novamente e troque de conversa e depois de projeto. Confira destino limpo. Com fixtures, recuse uma prévia e simule falha. O pedido seguinte deve ficar local. Teste @codex/perfil e aprovação explícita.
3. Em ponte de teste sem IA paga, interrompa depois da gravação, reconecte com instância nova e recupere duas vezes. Conte um início, uma resposta. Confira perfil e projeto distintos, versão sem recuperar e evidência tardia. Teste BUSY, espera e nova aprovação, além de TTL expirado e revogação.
4. No consolidado com Muse e Claude, remova um projeto de teste ativo com prévia e backup. Saia da memória, reabra e confira seleção geral e preservação dos demais. Repita limpando só a memória.

## Testes executados

- Na raiz do kit original, `sha256sum -c SHA256_BASE.txt`. Na cópia de HelenaAndroid, `sha256sum app/src/main/assets/helena-bridge.zip` e comparação de cada entrada com Python zipfile, sem divergência.
- `node --test tools/helena-bridge/*.test.js tools/helena-bridge/codex/*.test.js docs/083_C/control.test.js` — 77 aprovados, zero falhas e zero ignorados. Ponte, adaptador e controlador com fixtures.
- JVM com JDK 21, Gradle 8.10.2, Android SDK 35 e cache temporário de dependências. Primeira tentativa durante a edição falhou com referências novas ainda ausentes no compilado. Repetição bem-sucedida. Após o ajuste final de sessão expirada, nova execução offline bem-sucedida em 1 min 30 s. Comando final no ambiente temporário, a partir de HelenaAndroid, com init.gradle externo para espelho local de Maven Central e Google Maven.
  
  `../gradle-8.10.2/bin/gradle -I ../init.gradle -PhelenaPreview=true --offline -Pkotlin.compiler.execution.strategy=in-process --no-daemon --max-workers=16 --no-configuration-cache --console=plain --continue :app:testDebugUnitTest`

  Para repetir no ambiente do integrador com repositórios configurados, usar Gradle 8.10.2 com `-PhelenaPreview=true :app:testDebugUnitTest`. Não precisa do espelho temporário. XML de 55 suítes, 500 testes, 497 aprovados, zero erros ou falhas, 3 ignorados (privateDossierWhenProvided, realDossierWhenSupplied, deviceOutputReplayWhenSupplied). Os 9 novos passaram, já incluídos no total. Cobrem ausência de ferramenta, troca de vínculo e instância, resposta tardia, TTL, roteamento, destino único, detecção de BUSY, diagnóstico e transição pura. O teste MCP usa transporte simulado com timeout seguido por duas leituras e verifica que foram três chamadas apenas a recuperar.
- Sem instrumentação em dispositivo, instalação, APK, assinatura, serviço real, conta, modelo, dossiê privado ou teste visual. O teste de transição não prova gravação pelo WorkflowEngine. A retomada BUSY completa com UI, a expiração HTTP em processo real e a saída de MEMORY integrada às duas outras frentes exigem validação adicional.
