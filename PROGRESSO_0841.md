# Progresso 0.8.4.1 · frente Claude

Retomada: base em `HelenaAndroid/` (0.8.4, código 56). Cada bloco concluído fica registrado aqui.

## Bloco P0a · Ponte por perfil (Node) · concluído
- `tools/helena-bridge/service.js` (novo): um serviço por perfil atende vários projetos em `/p/<projeto>/mcp`, com token derivado, fila, sessões, recibos e destino próprios. `/ola` serve para o serviço provar que conhece a chave; `/parear/1,2` faz o pareamento por código de uso único.
- `private.js`: `profileStore` (chave 0600 em `~/.helena-083/.perfis/<perfil>`, tokens e portas derivados) e vagas de paralelismo `HELENA_CODEX_PARALELO`.
- `control.js`: `perfil start|status|stop|parear <perfil>` e `versao`. O modo por par da 0.8.4 não mudou.
- `server.js`: rota configurável, `handle` e `stop` expostos. `codex-mode.js`: espera de vaga configurável.
- Testes: `tools/helena-bridge/perfil.test.js` (4) mais os anteriores, 36/36.

## Bloco P0b · App: perfil, autorização por projeto, auditoria · concluído
- `CodexProfiles.kt` (novo):
  - código de pareamento, derivação, desafio `/ola`, cliente loopback;
  - `CodexLink`, autorização por projeto e resumo com próxima ação;
  - diagnóstico da permissão.
- `CodexBridge.kt`:
  - `CodexState` ganhou `links` e `authorized`, compatível com o arquivo da 0.8.4;
  - `CodexChannel.via`;
  - URL `/p/<id>/mcp`;
  - operações de perfil por RUN_COMMAND;
  - AUD-COD-03: o estado "verificado" não sobrevive a reabrir o app.
- `CodexRunner.kt`:
  - `pairProfile`, `pairProfileByTermux`, `startProfileByTermux`, `useInProject`, `connectProject`;
  - descoberta, `refreshLinks` e revogação por perfil ou por projeto;
  - reconexão automática antes da prévia e da aprovação;
  - autorização do projeto ao aprovar.
- AUD-COD-07 (`WorkflowEngine.propose`, `sameOrchestrationRequest`) e AUD-ORQ-03 (`OrqChoice` com projeto, conversa e prazo).
- `IntegrationsRunner.kt`: chave do perfil no cofre e `pairBridgeIfChanged`.
- Testes: `CodexProfiles0841Test` (7), com vetores iguais aos do Node.

## Bloco P0c · Tela do Codex e asset · concluído
- `CodexUi.kt`: resumo com uma próxima ação (Conectar Codex, Usar neste projeto, Reconectar); diálogo de código; "Avançado" com ponte, permissão, serviço do perfil e modo por projeto; nova leitura da permissão em ON_RESUME.
- `ProjectDesk.kt`: a linha de Integrações usa o resumo por perfil.
- `assets/helena-bridge.zip` regenerado da fonte sem testes nem fixture; conferido com diff e smoke.

## Bloco P1a · Helena · concluído
- **004** · Bloqueio por credencial.
  - Causa com evidência: o módulo Genesis 11 tem o texto "Autenticação/OTP: preserve …", que casa com o marcador `otp:`.
  - Pedidos de tarefa carregam os módulos de execução.
  - Correção: o módulo que dispara o filtro fica fora do envio remoto e fica registrado em "last". O filtro final não mudou.
  - O motivo aparece por categoria (`CredentialOrigin`), com "Tentar só com o pedido".
- **005** · "Crie uma tarefa para X":
  - abre a prévia editável em Tarefas;
  - registra uma única tarefa local ao confirmar, sem modelo e sem execução;
  - "Ver tarefa" aparece na mensagem do plano;
  - na retomada ou com toque duplo, abre a tarefa existente em vez de duplicar.
- **006** · Cancelamento:
  - libera a conversa na hora; o motor nativo encerra em segundo plano, e um job antigo não apaga o estado de um novo;
  - a pausa térmica diz que nada se repete sob calor e que a API só é usada se o usuário autorizar;
  - "Repetir local" passa a "Verificar temperatura e tentar" (a checagem acontece antes de gerar).
- **007** · "Quais IAs estão disponíveis?": resposta local que separa APIs conectadas, abas assistidas, equipe (prontos e motivo) e modelo no aparelho.
- **008**:
  - a resposta da memória informa o escopo;
  - o mesmo título em tipos diferentes aparece agrupado, sem deduplicar;
  - "busque em todos os projetos …" faz uma busca global local que não entra no histórico remoto.
- **009**:
  - ações de imagem e vídeo só na conversa de origem, com a identificação do artefato;
  - "Usar Wan 2.2" fica oculto quando a tarefa já terminou (antes não fazia nada);
  - novo "Dispensar".
- Testes: `Helena0841Test` (9).

## Bloco P1b · Abas e Segundo Cérebro · concluído
- **001** · Muse aceita o host exato `auth.muse.ai`.
- **002** · Guia federado com três linhas: suporte, sessão e alternativa.
- **003** · Camada de carregamento ou recuperação com "Recarregar".
- **Segundo Cérebro:**
  - árvore projeto → documento → seção;
  - "Tirar da memória ativa" reversível e persistido;
  - remoção com motivos agrupados e plural correto;
  - nome do núcleo do grafo legível;
  - 360 dp e 130% sem cortes ("Novo" e título).
- Testes: `Brain0841Test` (5).

## Encerramento · concluído
- Versão de preview: 57 / 0.8.4.1.
- Testes: suíte completa com 453 testes, 0 falhas e 3 ignorados; Node 36/36; lint com 0 erros.
- Renders antes/depois.
- Documentação: MANIFESTO, TESTES, ATUALIZAR_TERMUX, PENDENCIAS e CODEX_PERFIS.
- Fora desta versão: o que não coube está em PENDENCIAS_085.md (VIS-01, VIS-02 e outros).
