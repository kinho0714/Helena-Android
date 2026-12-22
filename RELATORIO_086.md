# laCreme Android 0.8.6 • integração final R4

## Base e escopo

Consolidado PRE R2 + ponte Muse R3 + Claude, Muse e Codex R4. Os 494 arquivos listados em BASE.sha256 conferiram antes das edições. Li LEIA_PRIMEIRO.md e os três relatórios. Não reapliquei patches. As notas de cada frente em docs/086/frentes registram o estado anterior à integração. Não incorporei o protótipo 0.8.7 nem usei o dossiê nos testes.

## Respostas do Codex

A recuperação da R4 conseguia mostrar o texto mantendo o registro em CHECK. O novo caminho CodexRunner → WorkflowRunner → WorkflowEngine.acceptR4 verifica o recibo, a execução esperada, o projeto, a conversa, a autorização, a ferramenta, a sessão e o perfil. Uma mudança durante a leitura invalida a transição. O motor usa o mesmo mutex das demais transições e recusa recibos antigos, respostas incompletas e cancelamentos que tenham vencido a corrida.

Em um pedido simples, o resultado e DONE são gravados juntos antes da entrega à conversa de origem. A entrega usa o identificador estável do workflow e pode ser repetida em caso de falha de gravação sem chamar iniciar. Se existe revisão posterior, a etapa Codex fica concluída, o fluxo pausa e o resultado parcial pode ser conferido antes de continuar. Evidência tardia incerta não vira conclusão. A ponte antiga sem recuperar exige conferência manual. Evite repetir um envio incerto.

A retomada de BUSY exige sinal estruturado ligado à tarefa, com erro da ponte, indisponibilidade e pronto falso. Volta à aprovação explícita. Texto solto ou ausência de resposta não autoriza repetição. O roteamento R4 mantém a escolha explícita de destino e o tratamento local para os casos cobertos pela suíte.

## Segundo Cérebro

O estado visível da análise não abrangia todas as filas. ProjectFence086 coordena a admissão de gravações com a limpeza. A prévia e a aplicação verificam workflows, skills e tarefas do escritório. A leitura estrita bloqueia registros inválidos. O reset abrange todas as filas. A intenção da limpeza só é registrada após validar o backup e reconferir a prévia. A recuperação de intenção volta a verificar os bloqueios. O controle é local ao processo do aplicativo.

O gerenciador em Segundo Cérebro → Organização → Gerenciar projetos oferece restauração por mescla com confirmação. Há retenção local dos três backups mais recentes após a limpeza. Documentos compartilhados que dependiam de um arquivo de projeto recebem uma cópia privada verificada antes da remoção. A restauração preserva IDs distintos mesmo quando dois projetos contêm o mesmo texto e recusa colisão com um arquivo local diferente. O projeto ativo é reavaliado após a mudança. Durante a operação a interface bloqueia navegação e toques. Zerar a memória reindexa os projetos mantidos.

Como a restauração envolve arquivos e preferências diferentes, mantenha também uma cópia externa. O backup privado não substitui uma exportação e não sobrevive à limpeza dos dados do app. Não foi testado corte de energia durante uma restauração.

## Ambiente e reprodução

JDK 21, SDK e Build Tools 35, Gradle 8.10.2. No host foi usado o Gradle da mesma versão do wrapper com um init script temporário para resolução de dependências por espelho local. A tentativa de atualizar listas remotas do SDK retornou Network is unreachable. A plataforma já estava instalada. O espelho e a configuração privada de assinatura ficam fora das fontes.

Com a chave externa, configure LACREME_SIGNING_STORE, LACREME_SIGNING_ALIAS, LACREME_SIGNING_STORE_PASSWORD e LACREME_SIGNING_KEY_PASSWORD no ambiente seguro. O projeto verifica o certificado. A variante chama-se debug com helenaPreview=true, assinatura permanente e depuração desativada. Sem as variáveis a variante de desenvolvimento não serve para atualizar a instalação oficial.

```sh
bash gradlew -PhelenaPreview=true -Pkotlin.compiler.execution.strategy=in-process --no-configuration-cache :app:testDebugUnitTest :app:lintDebug
bash gradlew -PhelenaPreview=true -Pkotlin.compiler.execution.strategy=in-process --no-configuration-cache :app:assembleDebug
node --test tools/helena-bridge/*.test.js tools/helena-bridge/codex/*.test.js docs/083_C/control.test.js
apksigner verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
```

## Validação no host

O empacotador informou que libandroidx.graphics.path.so e libhelena_local.so foram mantidas sem remover símbolos. Os 13 avisos de lint abrangem gravação síncrona de preferências (6), acessibilidade de toque (2), consulta de espaço disponível (2), regras de extração de dados (1), verificação antiga de SDK (1) e JavaScript em WebView (1). Não alterei as gravações síncronas necessárias à persistência só para eliminar avisos.

Gradle concluiu testes JVM, lint e assembleDebug. Em 58 classes, 530 casos registrados, 527 aprovados, zero falhas e três pulados por dependerem de dossiê privado ou replay físico. Resultado do lint em texto original:

0 errors, 13 warnings

O APK 0.8.5 de referência e o APK 0.8.6 passaram na verificação v2, com CN=laCreme Android Release e SHA-256 do certificado e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb. Mesmo pacote br.com.helena.mobile.preview, versionCode de 58 para 59. O manifesto final não indica depuração. Alinhamento de 4 bytes, CRC, presença da biblioteca ARM64 e igualdade dos ZIPs incorporados com os assets de origem foram conferidos.

Node 24.24.0 aprovou 77 de 77, incluindo controle concorrente, encerramento, perfis isolados, fila, recibos, recuperação R3 e adaptador Codex. Os 16 arquivos do ZIP da ponte conferiram byte a byte com tools. O ZIP anterior no APK 0.8.5 tinha SHA-256 ac7d3180b018a9d018b33595bd71201c3b4d5ab25ea40a241be103a0f6e567a1. O novo tem 40332cb8b0e0c20e5e5db0c170cf7d2ec904229e54f54c546019070daed6d79b. A versão textual interna segue 0.8.5 nos dois casos. A ferramenta recuperar apareceu com indicação de leitura no catálogo em modo Codex.

Em HOME temporário Linux, com perfil fictício, o serviço extraído do APK anterior iniciou e parou. A troca pelo ZIP R3, o status ready, a parada e o retorno à ponte anterior passaram mantendo a mesma chave temporária do perfil. O roteiro de comandos da atualização também foi exercitado. Não houve instalação no Termux do usuário nem chamadas pagas.

A suíte JVM usa dados fictícios, motor e persistência de teste, além de portas simuladas. Cobriu recuperação única após reinício, resposta posterior a cancelamento, sessão obsoleta, indisponibilidade, bloqueio de exclusão, arquivo de fila inválido, documento compartilhado, limpeza, lixeira, reimportação, integridade de backup e retomada por partes com 503 simulado. Não equivale à execução de Compose, SharedPreferences e WebView no Android. Consulte docs/086 para os registros por teste.

## Roteiro físico pendente • Galaxy A14, Android 15

1. Exporte o backup. Registre a contagem de projetos, conversas e perfis. Instale por cima. Se o Android recusar a atualização, pare e confira a assinatura. Não desinstale.
2. Abra duas contas isoladas, alterne com Gmail durante OTP, confira as abas e baixe um ZIP de teste. Confira histórico, modelos e permissões.
3. Siga ATUALIZAR_TERMUX_086.md. Confira o perfil correto em dois projetos, o destino com teclado aberto e uma pergunta local sem envio para o Codex. Mude de conversa e verifique que o destino anterior não ficou armado.
4. Apenas em tarefa de teste autorizada, simule perda da sessão, reconecte e recupere. Reabra duas vezes. Esperado um único resultado no chat original. Com revisão adicional, confira a pausa. Em caso incerto, não repita. Com cancelamento anterior à recuperação, não deve haver nova conclusão.
5. Use dois projetos fictícios com um Markdown compartilhado. Tente remover um com execução pendente, depois cancele a tarefa, gere outra prévia e remova. Teste Voltar durante a limpeza. Confira o projeto ativo, reabra e leia a fonte pelo outro projeto.
6. Em Organização → Gerenciar projetos, restaure o backup privado duas vezes e confira IDs, vínculos e ausência de duplicatas. Experimente lixeira e reimportação apenas com dados descartáveis. Reserve o teste de zerar memória para uma instalação isolada com dados fictícios.
7. Verifique grupos, trechos e contagem da revisão com análise parcial e retomada. Não use dados pessoais. Registre erros sem exibir credenciais.

A equivalência do certificado é verificada nos arquivos. A preservação efetiva dos dados no telefone, a interface com teclado, a reconexão em Termux e o comportamento sob encerramento forçado dependem do teste físico.
