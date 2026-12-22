# Funcionalidades pendentes · laCreme 0.7.3

## Entrega desta versão

- **APK 0.7.3 compilado e assinado.** Não foi gerado neste ambiente, por falta de Android SDK, acesso ao Maven e keystore. Compile na sua bancada com o comando do `TEST_REPORT_0.7.3.md`.
- **Compilação da interface Compose.** As telas novas e alteradas (`LaCremeShell.kt`, `LaCremeHubs.kt`, `HelenaChatScreen.kt`, `MainActivity.kt` e `LaCremeTheme.kt`) não passaram pelo compilador. Se houver erros, eles devem aparecer nesses arquivos.
- **Testes que dependem do CommonMark (19 casos)** e as classes `BrowserNavigationTest` e `QuotaReadingTest` não foram executados aqui. Rodam normalmente no Gradle.
- **Validação física no Galaxy A14.** Veja `CHECKLIST_A14_0.7.3.md`.

## Reformulação visual

Feito nesta versão: navegação em três destinos, gaveta de conversas, central "Mais", configurações agrupadas com busca, cabeçalho único com indicador de atividades, saudação com sugestões reais, campo em pílula com "+" contextual, mídia só quando pertinente e nova paleta escura em camadas.

Ainda com a aparência anterior, e com a paleta nova aplicada automaticamente:

- Navegador multiabas: barra de abas, menus e diálogos de aba e conta.
- Escritório e funcionários (`OfficePanel`) e Tarefas (`DelegationPanel`).
- Segundo Cérebro, grafo e revisão (`BrainScreen`, `BrainReviewScreen`).
- Biblioteca e importação de Markdown (`ProjectWorkspace`, `BrainStore`).
- Laboratório e Modelos locais (já reformulados na 0.7.1.8, só herdam a paleta).
- Diálogo "Inteligência da Helena" (`ConnectionsDialog`): continua em `AlertDialog`. O recomendado é convertê-lo em tela de configurações própria.
- Microinterações: animações de entrada e saída da gaveta, das transições de destino e do indicador. Telas internas ainda sem transições próprias.

## Helena e estabilidade

- **Manter o modelo local carregado entre pedidos.** Exige mudança em `local_inference.cpp` e recompilação de `libhelena_local.so`, com teste de RAM no A14.
- **Prazo nativo configurável** (hoje fixo em 90 s).
- **Troca automática em Comparar e Sequência.** Não implementada, de propósito, porque cada etapa depende do provedor escolhido.
- **Seleção de funcionário com contexto do Segundo Cérebro.** Hoje usa especialidades e histórico, sem consultar a memória.
- **Wake lock de 60 minutos** no serviço em segundo plano. Renovar em execuções longas.
- **Fluxo imagem → vídeo.** Sem mudanças nesta versão e dependente da interface web dos serviços. Validar no aparelho.
