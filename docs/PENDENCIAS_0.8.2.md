# Pendências · 0.8.2

## Não validado em aparelho
- **Exemplos 1 e 2 no Galaxy A14.** Ainda não foram rodados. O roteiro está em `CHECKLIST_A14_0.8.2.md`.
- **Exemplo 2 com provedores reais.** Foi validado só com provedores simulados (testes JVM).
  - O caminho real é a fila do Escritório: `HelenaOrchestrator.add`, depois `approve`, depois `start`, depois `executeDelegatedText`.
  - Esse caminho já existia e não foi alterado.
- **Cartão do plano.** Foi verificado em render Robolectric. O toque real, o teclado aberto e a fonte do sistema ainda precisam de conferência no aparelho.
- **Avisos de intervenção e "Retome" de tarefa em pausa por limite (429).** Só têm teste puro. A rota Android não foi exercitada.
- **Testes físicos acumulados.** Os das versões 0.7.x a 0.8.1 continuam PENDENTES.

## Limitações conhecidas
- **Planejador por modelo.** A validação da saída estruturada está pronta e testada (`parseModelPlan`), mas não foi ligada ao chat.
  - Pedidos livres sem caso conhecido e sem funcionário citado seguem o chat normal.
  - Próximo passo: chamar uma API gratuita autorizada só com o pedido (nunca dados do projeto) e sempre exigir Aprovar.
- **Espaço obrigatório.** A orquestração exige um espaço ativo. No contexto geral, a Helena pede para abrir o espaço; o pedido de um único funcionário segue a rota antiga do Escritório.
- **Dependências só lineares.** Cada etapa depende da anterior. Ramos paralelos entre funcionários não foram feitos, porque ramos do motor só aceitam etapas no aparelho.
- **Seleção por número.** Vive só na memória do app: se o app fechar, basta repetir o comando.
- **"Ajustar".** Só troca o pedido e o funcionário de etapas de equipe. Não reordena nem adiciona etapas.
- **Pedido de um só funcionário com projeto aberto.** Agora vira plano com aprovação. Antes, gerava tarefa no Escritório.
- **CLI.** Pedidos da Helena aparecem como execuções de fluxo. A listagem da CLI com a origem "Pedido no chat da Helena" não foi conferida.

## Backlog (fora do escopo desta rodada)
- Treinar ou trocar modelo.
- Servidor próprio.
- Lixeira do grafo.
- Redesenho geral do app.
- Etapas que produzem arquivos (imagem, vídeo) dentro de um pedido orquestrado. O fluxo de mídia continua separado.
- Ramos paralelos com funcionários.
