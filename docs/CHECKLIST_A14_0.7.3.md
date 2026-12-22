# Galaxy A14 · laCreme 0.7.3

Faça os testes em blocos curtos, com o aparelho frio. Interrompa ao primeiro alerta de calor. Não grave credenciais, códigos ou conversas privadas. Em cada caso, anote horário, resultado e mensagem exibida.

## Atualização e preservação

- [ ] Na 0.7.2, exportar um backup e anotar: abas e apelidos, funcionários, conversas por projeto, contagem do grafo, módulos Genesis e modelos instalados.
- [ ] Instalar a 0.7.3 por cima. Se o Android pedir para desinstalar, **parar** e registrar o aviso. Confirmar a versão 0.7.3 (45).
- [ ] Conferir sessões e cookies nas abas, contas, chaves de API (Inteligência → provedores), conversas, arquivos, modelos baixados e memória. Reiniciar o aparelho e conferir de novo.

## Navegação nova

- [ ] A barra inferior mostra Helena, Abas e Mais com rótulos. Testar com navegação por gestos e por três botões: nada pode ficar sob a barra do Android.
- [ ] Botão ☰: a gaveta abre com Helena, Abas, Mais, conversas, "Nova conversa", busca e configurações. Conferir "Voltar", toque fora e "Gerenciar" (renomear, arquivar, excluir).
- [ ] "Mais": todos os cartões abrem a área correta (Escritório, Tarefas, Atividades, Projetos, Segundo Cérebro, Revisão, Inteligência, Abas, Modelos locais, Laboratório, Genesis e Backup). Conferir os números exibidos e a busca.
- [ ] "Configurações": grupos, busca e cada item. "Voltar" retorna corretamente.
- [ ] Projetos e Segundo Cérebro abertos por "Mais" voltam para "Mais".
- [ ] Indicador de atividades (⚡) no topo do chat: a contagem bate com a Central de Atividades.
- [ ] Repetir os testes com fonte ampliada (Configurações do Android → Tamanho da fonte) e com o teclado aberto. Nenhum texto pode ficar cortado sem reticências.

## Chat da Helena

- [ ] Conversa vazia: saudação pelo horário e no máximo duas sugestões reais (sem inteligência configurada, atividades em andamento, tarefa aguardando, projeto). Não deve aparecer "Imagem → Vídeo" na tela vazia.
- [ ] "+": Delegar, Consultar a memória e Memória no chat. "Imagem → Vídeo" só aparece com aba de mídia configurada e campo vazio, ou quando o texto menciona imagem ou vídeo.
- [ ] Toque no subtítulo do cabeçalho: escolher o motor (Automático, Local, Gemini…).
- [ ] Gemini responde com a personalidade da Helena Genesis, como na 0.7.2. Comparar uma pergunta igual nas duas versões.

## Alternativas autorizadas

- [ ] Com Gemini e OpenRouter gratuitos e "Trocar automaticamente…" **desligado**: provocar limite ou indisponibilidade do Gemini (por exemplo, com limite diário local 1). A Helena mostra "Gemini não concluiu" e oferece OpenRouter e Helena Local. Escolher uma opção e conferir a resposta.
- [ ] Com a opção **ligada**: repetir. A resposta chega pelo OpenRouter com o aviso "Gemini atingiu o limite. Resposta gerada por OpenRouter…".
- [ ] Sem rede: a Helena **não** troca sozinha e deixa a escolha com você.
- [ ] O modo Comparar continua sem troca automática.

## Memória

- [ ] Memória no chat ligada e envio às APIs desligado: perguntar sobre um projeto aprovado no modo local. A linha "Memória consultada · N referência(s)" aparece. Com Gemini, nada da memória é enviado.
- [ ] Ligar "Enviar também às APIs autorizadas" e repetir com Gemini. A linha informa "enviada(s) à API".
- [ ] "Consulte a memória Pomar": o resultado mostra natureza e origem. Uma proposta pendente **não** aparece.
- [ ] Palavras comuns ("para", "como") não trazem notas sem relação.

## Modelo local e temperatura

- [ ] Pergunta longa no modo local. Se passar de 90 s com texto gerado, a resposta parcial aparece com "Continuar". Sem texto, a mensagem informa o tempo e o tamanho do pedido.
- [ ] Cancelar uma geração: a mensagem diz "Geração local cancelada", e não "tempo".
- [ ] Em Contexto, memória e energia → "Última inferência": conferir threads, tempo, tamanho do pedido, RAM e nível térmico.
- [ ] Com o aparelho morno (nível térmico 2, se ocorrer naturalmente, **sem induzir aquecimento**): o diagnóstico mostra 2 threads.

## Laboratório e atividades

- [ ] Primeiro benchmark depois de instalar: a Central mostra "Conferindo SHA-256 do GGUF" com progresso, e não um item parado.
- [ ] Com outra tarefa de processamento ativa, tentar iniciar o benchmark: a mensagem nomeia a atividade que bloqueia.
- [ ] Comparação: um caso com tempo esgotado aparece como "Tempo esgotado", e não como "Erro de execução".
- [ ] Iniciar o benchmark e bloquear a tela logo em seguida. Se o Android atrasar o serviço, a atividade fica pausada com "O Android não liberou a execução em segundo plano a tempo…". Retomar.
- [ ] Download de modelo, importação de memória e benchmark, um de cada vez, alternando apps: pausar, cancelar e retomar sem duplicar.

## Imagem → vídeo

- [ ] Pedir imagem na aba pelo apelido e concluir o vídeo. Conferir a prévia, o arquivo real e a ausência de dois envios. É o mesmo roteiro da 0.7.2, porque o fluxo não mudou nesta versão.
