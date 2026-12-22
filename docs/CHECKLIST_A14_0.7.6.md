# Galaxy A14 · roteiro da 0.7.6 (cerca de 10 min)

Use conteúdo fictício. Oculte notificações, e-mails, OTP e chaves. Anote o minuto e a mensagem visível de qualquer falha. **Use só o APK assinado com a chave oficial.** O APK `.preview.dev` deste ambiente é de teste e instala como app separado.

1. **Atualização (1 min).** Na 0.7.5 oficial, faça um backup. Instale com **Atualizar**. Se pedir desinstalação, pare. Confira a versão 0.7.6 (48), os perfis Web, abas, modelos, tarefas e downloads.
2. **Backup (1 min).** Exporte um backup novo. A prévia deve mostrar os espaços e as skills. Restaure o backup 0.7.5 do passo 1 e confira que nada local foi apagado.
3. **Importação (2 min).** Em Workspace → Aurora → Skills, importe `docs/skills/exemplo/SKILL.md`. Confira a prévia e salve. Importe de novo: não cria cópia. Mude a versão para 1.1.0 e acrescente `equipe.delegar`: deve pedir confirmação. Importe um arquivo com `allowed-tools: Bash`: o aviso deve aparecer e nada deve rodar.
4. **Mesmo skill, dois projetos (2 min).** Aurora com resumo citando "Nebulosa". Aurora II citando "Canela". Ative **Resumir projeto** nos dois e execute em cada um pela prévia. "Nebulosa" não pode aparecer em Aurora II nem "Canela" em Aurora. Na entrada, cite "Aurora II" estando em Aurora: deve recusar.
5. **Chat (1 min).** No chat de Aurora, escreva "o que falta neste projeto?". O chip de sugestão deve abrir a prévia sem executar. Execute **Revisar pendências** e confira "Registrado" × "Sugestões (não registradas)".
6. **zEric (2 min).** Execute **Preparar briefing para zEric**. Confira na prévia o projeto, o executor, o destino e os dados. Toque duas vezes em Executar: deve existir só uma tarefa. Troque para Aurora II durante a espera. Copie, abra a aba, envie manualmente e cole a resposta. Confira 1/1 em Tarefas, Resultados e na conversa de Aurora.
7. **Processo (1 min).** Com uma execução aguardando, encerre o app pelos recentes e reabra. A execução continua aguardando ou fica "interrompida". Nada deve ser reenviado. Teste Cancelar e Tentar de novo.
8. **Regressões rápidas (opcional).** Compare "Quais funcionários estão prontos?" com o número do Escritório. Se houver uma pausa térmica ou um 503, confira se a linha de pausa diz o tipo e o horário de retomada.
