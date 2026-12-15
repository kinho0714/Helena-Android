# Teste físico no Galaxy A14

Anote a versão instalada, o modo de navegação e o horário de cada teste. Se quiser registrar em vídeo, oculte e-mails, códigos OTP e chaves de API.

1. **Atualização**. Instale o APK sobre a 0.7.1.9. Confira que a tela de instalação oferece **Atualizar**. Ao abrir, confira nomes das abas, sessões, permissões, projetos, grafo, downloads, modelos e relatórios.
2. **Navegação**. Com três botões e depois com gestos, abra cadastro, permissões, delegação, conversas e Memória. Com o teclado aberto, role até Salvar, Contratar ou Delegar. Repita com fonte ampliada.
3. **Sessões**. No escritório, selecione a aba autenticada e toque em Verificar sessão. Se necessário, teste login com OTP em uma aba e volte do Gmail para o mesmo ponto. Confirme a independência da outra aba.
4. **Helena**. Envie “Gere uma imagem na aba Origem gpt”. Confira se a Helena pergunta o assunto. Depois envie “Gere uma imagem de um cubo roxo sobre fundo escuro na aba Origem gpt”. Confira a aba utilizada, a solicitação, a geração real e o arquivo salvo. Repita com funcionários permitidos e negados.
5. **Memória**. Analise o mesmo dossiê com Gemini. Confira se os trechos existem no original e se há propostas sobre conteúdo além dos títulos. Interrompa a rede em uma seção, retome e confira as propostas anteriores. Aprove uma proposta e confirme a atualização do grafo.
6. **Conversas**. Confira a conversa migrada. Crie outra, teste a independência do contexto, busque uma frase antiga, renomeie, arquive e reabra. Exclua uma conversa de teste e confira que arquivos, tarefas e conhecimento aprovado continuam acessíveis.
7. **Central**. Inicie uma tarefa e conclua ou cancele outra. Teste exclusão individual e coletiva. Confira que a tarefa ativa segue visível e que os arquivos e resultados da atividade removida continuam acessíveis.
8. **Laboratório**. Atualize a lista e execute um caso individual com LFM3 Q4_K_M, LFM3 QAD Q4_0, MiniCPM5 2B e Qwen3.5-2B Q4_K_M. Depois execute uma sequência. Confira relatórios anteriores, exportação e disponibilidade da LFM3 no chat depois do teste.
9. **Segundo plano**. Durante download, Benchmark e análise de Markdown, alterne para WhatsApp, bloqueie a tela e retorne. Confira notificações e progresso real. Pause, cancele e retome quando disponível. Teste a retomada após o processo ser encerrado pelo Android.
10. **Downloads**. Baixe imagem, ZIP, APK e vídeo. Confira conclusão, tamanho e abertura. Repita alguns toques no mesmo link e teste uma perda de conexão.

## Reproduções adicionais para a transferência

| Etapa | Conferência |
|---|---|
| Registro inicial | Anote Android, versão do WebView, RAM do aparelho, modo de navegação, versão do app e condição da bateria. Comece em 0.7.1.10 com o APK oficial. Use dados de teste. |
| Botões inferiores | Anote a tela e botão exatos. Repita com gestos e três botões, teclado fechado e aberto. Deslize a lista até o fim e confira se o alvo responde ao toque. |
| Roteamento e sessão | Use abas e colaboradores com nomes diferentes e depois nomes equivalentes. Compare pedido explícito à aba, pedido à API e delegação de imagem. Confirme o executor, o perfil correto e onde o arquivo apareceu. Verifique sessão ativa, em login e desconhecida. |
| Markdown | Comece com um documento sintético contendo título, decisão, trecho literal e dois projetos. Revise vínculos, descartes e checkpoint. Repita com uma resposta inválida simulada e com erro de rede, depois retome. Para testar Gemini real, autorize o uso de dados de teste. |
| Qwen, RAM e temperatura | Rode Qwen3.5-2B e registre os quatro primeiros casos, momento de eventual pausa, mensagem, RAM disponível se mensurada e estado térmico. Retome a partir da Central e confirme o primeiro caso restante. Repita com o aparelho frio e com o chat local ou WebView em uso. Evite forçar superaquecimento. |
| Conversas e atividades | Troque de projeto, reabra histórico após reiniciar, conclua uma tarefa em outra conversa e teste limpeza seletiva com uma atividade ativa e uma interrompida. Verifique arquivo baixado e relatório do laboratório após apagar a entrada. |
| Atualização | Quando houver um APK oficial seguinte, compare certificado, pacote e code. Atualize sem desinstalar. Registre se nomes das abas, sessões, funcionários, conversas, grafo, modelos e checkpoints continuam. |

Marque cada cenário como aprovado, falhou ou pendente e inclua hora, passos, resultado esperado e observado. Ao compartilhar logs e capturas, oculte identificadores pessoais, OTP e segredos.
