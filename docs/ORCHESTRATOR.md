# Helena Orchestrator na 0.6.9

## Configurar e executar

1. Em **Equipe da Helena**, adicione os funcionários desejados. No perfil de cada um, ative atribuições e conceda **tarefas de texto** ou **uso de arquivos selecionados**, conforme sua função.
2. Em **+ → Delegar à equipe**, escreva o pedido, ou envie uma mensagem começando por `/equipe`. Para definir as etapas com precisão, escreva uma por linha com `Imagem:`, `Legenda:` e `Vídeo:`.
3. Revise o conteúdo e o funcionário de cada etapa. **Trocar funcionário** oferece as origens compatíveis. A aprovação de uma API potencialmente paga exige a política existente de faturamento e autorização para o plano específico.
4. Toque em **Aprovar plano** e depois em **Executar**. Em API e modelo local elegível, a integração de texto produz o resultado. Em Web, abra a aba vinculada, faça a operação manual e registre o texto ou arquivo. Em trabalho com imagem e vídeo, salve a imagem indicada na etapa anterior e anexe-a ao pedido de vídeo.
5. As tarefas aparecem em cartões no chat do projeto e no histórico global em **Opções → Tarefas da Helena**. Toque para acompanhar, abrir a origem ou salvar um resultado.

## Evidências e limites

- Helena interpreta o pedido por regras locais e produz um plano estruturado de até oito etapas. O pedido complexo pode explicitar entregáveis por linha. O planejador roda no aparelho e envia a cada funcionário apenas o texto revisado daquela etapa. O Markdown do projeto permanece local por padrão. O UUID do projeto também identifica a entrada do ProjectStore e seu documento de origem.
- API e modelo local têm capacidade de texto conhecida pelo app. A mídia Web é assistida. O fato de uma sessão estar ativa, uma aba aceitar o fluxo de mídia ou uma especialidade estar preenchida não estabelece que a plataforma concede geração. O fluxo legado Imagem → Vídeo continua acessível. O usuário pode importar seu resultado validado. Para vídeo dependente, a incorporação verifica o digest da imagem do fluxo contra o da etapa anterior. Arquivos selecionados manualmente têm tipo, tamanho, digest e etapa conferidos. A relação visual entre imagem de entrada e vídeo manual depende da confirmação do usuário.
- Uma operação automática por vez. A fila aguarda decisão humana ao chegar a um passo Web, a um envio incerto ou a um limite. Ao fechar o app, o envio já aceito pode terminar na plataforma. Antes da rede, o app grava o identificador da tentativa. Na próxima abertura, um envio sem resultado registrado fica aguardando conferência, sem disparo automático.
- Pausa e cancelamento operam entre chamadas. O HTTP 429 libera retomada manual depois do prazo conhecido. Timeout, falha de rede ou resposta inválida após registrar a tentativa exigem conferência. A fila mantém resultados confirmados. Arquivos da tarefa ficam privados até você exportá-los.
- O histórico retém até 48 tarefas. Pode apagar registros encerrados e seus arquivos privados pelo painel. O backup portátil v2 continua com o formato da 0.6.8. A fila é persistida localmente e acompanha a atualização do APK.
- A retomada automática de operações em segundo plano exigiria suporte de consulta ou idempotência pelo provedor. A identificação de dependências gerais a partir de pedidos ambíguos e o anexo automatizado por provedores Web com suporte oficial ficam como extensões futuras. O vínculo por IDs prepara o grafo para o marco da 0.7.0.
