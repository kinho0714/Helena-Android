# laCreme e Helena · posição em 22/12/2026

Base integrada 0.8.6, código 59, br.com.helena.mobile.preview. Helena é a assistente e laCreme é o app. O objetivo é interpretar um pedido, consultar dados locais, distribuir etapas autorizadas e entregar o resultado na conversa de origem sem duplicar execuções. Exemplo futuro do Studio — imagem original usada no anúncio em vídeo de 10 segundos.

## Retomada imediata

A instalação no Galaxy A14, Android 15, foi confirmada pelo responsável. A ponte R3 foi atualizada no Termux, o serviço legado parou, recuperar passou na verificação local e dois perfis ficaram ready. A versão interna esperada da ponte é 0.8.5. Não repetir instalação ou pareamento por causa dessa diferença. O retorno ponta a ponta no app ainda precisa de validação.

1. Reconectar os dois perfis no app. Sem destino explícito perguntar quais IAs e projetos estão disponíveis. Validar inventário local. Em seguida testar um pedido autorizado por perfil. Conferir destino visível com teclado, isolamento e ausência de reenvio após interrupção.
2. Com dados fictícios verificar exclusão de projetos, lixeira, restauração, expurgo e reimportação, documentos compartilhados e análise parcial com 503. Zerar memória preserva e reindexa projetos. Não usar o dossiê real. Conferir grafo, nomes, zoom e teclado. Roteiro em RELATORIO_086.md. Logins estáveis no uso diário, repetir só se houver regressão.
3. Verificar se chegou CLAUDE_087_PRE_R1.zip antes de redistribuir trabalho. Kit enviado para preparação sobre PRE R4, anterior às correções finais. Revisar diferenças e aplicar só o necessário sobre esta base, especialmente WorkflowEngine.kt e WorkflowRunner.kt. Preservar acceptR4, CHECK, BUSY, proteção contra reenvio e isolamento. O protótipo e o retorno 087 não integram esta árvore.

## Roadmap de orquestração

0. Protótipo Kotlin isolado entregue, 62 testes informados pelo autor.
1. Próxima frente prevista para Claude — durabilidade de SKILL, TOOL e TEAM, com chave interna inicialmente desligada. Reserva e envio persistidos antes do efeito. Estado incerto exige conferência. Testar quedas, cancelamento, concorrência, entrega única e dados antigos.
2. Inventário de executores, capacidade, custo e escolha explicável.
3. Interpretação em português, pedidos encadeados e referências.
4. Dependências entre etapas, ramos e junções.
6. Orçamento e autorização de gastos antes de liberar paralelismo.
5. Paralelismo limitado por perfil e condições do aparelho.
7. Servidor pessoal no Moto G14.
8. Integração com laCreme Studio.

Coordenação acompanha prioridades, testes e contratos. Claude cuida da arquitetura e interface, Muse atua em persistência e testes, Codex faz integração, build e assinatura fora do repositório. Em paralelo, registrar SHA da mesma base e separar arquivos por frente. Decisões de publicação e gastos são do responsável.

Pendências — login do Gemini nas abas, separado de erros da API. Copilot pausado. Depois do roadmap, regressão ampliada da ponte, INTELLECT-4 via OpenRouter versus Gemini, diagnóstico sem dados pessoais, extensões MCP e tokens restritos Cloudflare. Estudo futuro de assistência financeira. Revisar o Markdown privado antes de qualquer importação definitiva.

## Reprodução

Consulte RELATORIO_086.md e docs/086. A entrega original registrou 527 testes JVM aprovados, três pulados e zero falhas. Não confundir com validação física. Usar JDK 21, SDK 35 e o wrapper Gradle 8.10.2.

```sh
bash gradlew -PhelenaPreview=true :app:testDebugUnitTest :app:lintDebug
node --test tools/helena-bridge/*.test.js tools/helena-bridge/codex/*.test.js docs/083_C/control.test.js
```

Origem do snapshot — laCreme_0.8.6_integrado.zip, SHA-256 777be8972c97546de8cab6cfaf7bdb10a4c932d7548d01d85a23c80f2dfa6faa. A árvore Git acrescenta instruções e exclusões locais. Atualize este documento com branch, versão, evidências e próximo passo. Não registre dados de contas.
