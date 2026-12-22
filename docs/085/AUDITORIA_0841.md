# laCreme Android • auditoria para 0.8.5

20/12/2026 · Galaxy A14, Android 15 · Copilot estacionado por decisão do usuário.

**Decisão** — manter dois perfis, preservar a ponte que funcionou e simplificar o caminho entre escrever e receber uma resposta. A próxima versão precisa sobreviver à atualização por cima, sem obrigar a refazer logins. A orquestração com vários executores e o Studio ficam para depois dos testes de isolamento e recuperação.

## Evidência e limites

Auditoria dirigida dos caminhos críticos, das pendências e dos registros físicos disponíveis. Usei as duas cópias idênticas de laCreme_0.8.4.1_Claude.zip (SHA-256 71d3e629096531f48da0e1bc8fa45997f7eeeca43f53fcf93b2c5808ff4fe5f4), o APK do chat de compilação, os scripts R2–R4, registros anteriores, o roteiro A14 e os documentos do projeto. Não é uma certificação integral do APK. Não tive acesso ao sistema de arquivos atual do celular.

- O ZIP interno da ponte no APK e no código tem SHA-256 99c8c862c77ab36dd677ed3753d7cbf348690b1960036e07384b8d26d3b21b47. Isso atesta igualdade desse componente apenas.
- Node 24.24.0, ambiente local. Executei as suítes perfil, bridge, adapter e docs/083_C/control na base e na reconstrução. 36/36 em cada, mais 10 verificações do parser da R4. Logs em REFERENCIA_R4. A suíte original passa mesmo sem as correções físicas. Não cobre sozinha o launcher do Termux.
- Reconstruí só as transformações de fonte na ordem R2 → R3 → R4, conferindo hashes de entrada. O diff passou em git apply --check na raiz HelenaAndroid. Não executei instaladores no aparelho. O diff não atualiza sozinho o asset. R1 foi uma tentativa intermediária.
- Gradle 8.10.2 indisponível localmente e download bloqueado pela rede. Não reexecutei Kotlin, lint ou build. TESTES_0841.md registra 453 testes, 3 ignorados, zero falhas e 18 avisos de lint na execução anterior do autor. Preservar a distinção.
- Rastreabilidade adicional em PENDENCIAS_085.md, ROTEIRO_TESTE_FISICO_084.md, docs/084/AUDITORIA_083.md e docs/084/{MUSE,CLAUDE}/PENDENCIAS.md. Os IDs antigos abaixo são riscos a reproduzir, salvo indicação de confirmação.

## O que os testes físicos permitem encerrar

| Evidência | Resultado | Limite da conclusão |
|---|---|---|
| Termux, prints 08h51 a 10h16 e posteriores | Instalação da 0.8.4.1, pareamento e funcionamento posterior aos ajustes. Antes houve EACCES e UNSUPPORTED. | Serviço pronto não garante que Codex executa. Conferir de novo após exportar a próxima ponte. |
| 20_34_15, 00:12–24, 00:42–01:03 e 01:12–33 | Business 1 → principal → Business 1. Três retornos corretos e executor correspondente na interface do Projeto B. | Não prova contas de cobrança distintas, paralelismo ou recuperação após morte do serviço. |
| 21_34_03 e 21_37_10 | Muse logado, canal WhatsApp de leitura, conversa paralela com resposta. Após parada forçada o usuário voltou à conversa sem novo login. | Encerrar login e persistência básica nesse aparelho. Sem prova de isolamento entre duas contas Muse ou automação por API. |
| 21_44_30, 00:15–01:07 | Gemini abre internamente, aviso de login, navegador com perfil reconhecido, aba interna volta sem sessão. | Não foi demonstrado envio anônimo. Não atribuir a conta do navegador à aba ou à API. |
| Mesmo vídeo, fim | GPT recarregou na troca de aba. | Não houve evidência suficiente de logout ou perda do rascunho. |
| Print antigo da lixeira e vídeo de chat | Zero elegíveis com motivos repetidos na 0.8.4. Na 0.8.4.1, aprovação adicional e dados técnicos ocupam o chat. | O código novo já trata parte da lixeira. Retestar antes de reescrever. |

## Achados que afetam a entrega

1. **Ponte divergente, bloqueia a entrega.** A exportação original não leva as correções locais. Reexportar e instalar por cima pode reintroduzir a falha. Integrar runtime.js (biblioteca Termux validada), capabilities.js (opções removidas e capacidades efetivas) e jsonl.js (exceção restrita ao aviso conhecido antes do turno). A tolerância a flags exige revisão e testes negativos. Não suprimir erros gerais. Distinguir versão instalada, versão exportada e processo ainda em execução.
2. **Título excede o contrato.** CodexPlan.kt:65 soma prefixo de 17 à primeira linha de até 48 caracteres. Workflows.kt:18,296,422–423 limita a 60. Há nomes de 61–65 que excedem a validação ou leitura. Corrigir o título completo e preservar texto e identidade integral. Testar criação, persistência e reabertura. Sem reprodução Kotlin nesta rodada.
3. **Confirmação repetida.** CodexRunner.kt:484–490 e WorkflowRunner.kt:228–231 encaminham approval=true. WorkflowEngine.kt:532 em diante combina isso com a necessidade de ativação. O cartão em CodexUi.kt e HelenaChatScreen.kt:448 expõe detalhes demais. Trocar só um booleano não resolve a autorização da ferramenta. Verificar também o envio real e as retomadas.
4. **Arquivos e memória.** TabDownloadScript.kt:26 materializa response.blob() mesmo sem tamanho conhecido. O limite posterior pode chegar tarde. Já existem verificações de gesto em alguns caminhos. Reavaliar a entrada nativa, expiração e origens antes de classificar AUD-WEB-01 como corrigido. AccountBrowser.kt:392 reduz views em memória. Medir recriação e restauração separadamente.
5. **Fila.** tools/helena-bridge/jobs.js:122 recusa com BUSY a partir de 512 registros ou oito na fila. Separar saturação temporária de retenção. Não apagar histórico de idempotência para liberar espaço. Simular tarefa 513 com tarefas anteriores concluídas.
6. **Gemini.** BrowserNavigation.kt:220 documenta a alternativa. A tela mistura uso do site e chave de API. Oferecer seleção explícita pelo provedor quando suportada e retorno claro. Não prometer importar a sessão.

## Pendências consolidadas e ordem de decisão

**Bloqueiam envio direto ou atualização se reproduzidas**

- AUD-PER-03/04 — simular arquivo corrompido, falha de leitura e disco sem espaço. Preservar última cópia válida, impedir sobrescrita vazia e sucesso sem gravação. Verificar resultado na conversa certa.
- AUD-COD-02/03/05/06/07, AUD-ORQ-03, H-MCP-01 — recusar placeholder, aceitar resposta JSON legítima, expirar verificação após reinício, testar timeout e retomada após limite, troca de destino durante prévia, escolha numérica antiga, deduplicação por texto integral e perfil. 03/07 de Codex e ORQ-03 já receberam correções. Verificar regressão. Sem prova de autorização válida, manter revisão.
- AUD-BRN-01/02/03 — documento duplicado, seções, um salto de relações, substituição, origem indisponível e reimportação. Inativar deve retirar da busca e do contexto inclusive por caminhos brutos. Nenhuma exclusão de arquivo original. Cobrir nota com credencial fictícia e vínculo comum.
- AUD-WEB-01/02/03 e H-SEC-01 — testar origem, gesto, redirecionamento, DNS, tamanho desconhecido, cancelamento, serviço indisponível e retry. Restringir hosts e não iniciar gravação sem intenção válida.

**Regressões físicas a validar na candidata**

- 003 e TAB-03 — alternar Gmail/OTP, bloquear, voltar, pressão de memória e processo morto. Testar contas distintas do mesmo provedor, cookies isolados, perfil sem suporte, aba duplicada, anexos, downloads repetidos do GPT, arquivo pequeno e erro. Formulário transitório não equivale a sessão.
- 004–009 e MED-01 — “crie uma tarefa” sem falso aviso de credencial, prévia editável e uma tarefa após confirmar. “Quais IAs estão disponíveis?” local e sem cobrança. Busca por projeto e global com títulos iguais e fontes. Cancelamento local imediato, sem resposta tardia no novo chat. Verificar calor. Ações de imagem e vídeo só na conversa certa, inclusive mídia antiga.
- 010 e BRN-04 — seleção protegida, comum e mista, motivo agrupado, inativação individual e em lote, restauração, importação Markdown e ZIP, organização, revisão e grafo. Conferir núcleo, zoom, seleção e visão geral com filtro de projeto explícito.
- 011/012, P0-FIS e SVC-01 — exportar em pasta escolhida com nome alterado, conferir versão, reiniciar serviço, testar pareamento sem permissão opcional. Dois projetos no mesmo perfil sem novo pareamento, revogar acesso, matar Termux em tarefa e retomar sem reenvio. Validar cancelamento local e remoto, inclusive fila.
- VIS-01/02/03 e H-HIS-01 — busca no seletor, Mais, Workspace, Equipe, Tarefas, Atividade, Terminal, Skills, histórico lateral, rascunho, teclado, fonte grande e botões inferiores. Diferenciar apagar registro de interromper tarefa. Confirmar antes de limpeza em massa.

**Fila posterior, sem ampliar o escopo**

- AUD-PER-02, AUD-HIS-01, H-MEM-01/02/03 — manter Skills abertas, medir histórico longo, gravações redundantes, memória das abas e grafo com 50/250/1000 nós. Medir antes de otimizar.
- PAR-01, L-ORQ-01 — dois slots simultâneos, encadear Codex com revisão assistida, fechar e reabrir, aceitar retorno uma vez. Só então ampliar decomposição de missões. Separar API, aba assistida e executor real.
- Validar Grok, Mistral, Qwen, OpenRouter, Outro site HTTPS e retorno federado. Validar modelos locais e provedores de nuvem já presentes, erros de chave, rede e limites. Sem compra ou geração paga automática. Estúdio, novos provedores e contas adicionais ficam fora.
- Copilot permanece estacionado, sem correção, remoção ou mudança de hosts.

## Roteiro de seis testes no A14 após os testes automatizados

1. Atualizar por cima após backup. Se exigir desinstalação, parar. Conferir dois perfis, projetos, histórico, abas e memória. Verificar versão da ponte realmente ativa.
2. No projeto autorizado, enviar @codex com primeira linha de 80 caracteres. Conferir um envio, resultado e título. Alternar perfis e projeto. Primeiro uso pede autorização. Pedido ambíguo ou com anexo exige revisão.
3. Interromper o serviço com tarefa de teste em andamento. Reiniciar e verificar uma única entrega na origem ou estado explícito de incerteza. Não repetir o pedido às cegas.
4. Alternar abas, Gmail e bloqueio. Conferir Muse, Gemini no navegador correto, duas contas GPT, anexo e download repetido. Reabrir após parada forçada.
5. Importar duas vezes um Markdown descartável. Misturar itens protegidos e comuns, inativar, buscar, restaurar e conferir fontes e grafo.
6. Fonte 130%, teclado aberto. Criar tarefa, cancelar geração, abrir histórico por gesto, voltar ao rascunho e revisar Atividade. Nada encoberto ou enviado duas vezes.

Registrar versão, perfil por apelido, esperado e observado. Não gravar códigos, tokens ou dados pessoais.
