# Progresso 0.8.3 — Frente B

- Base integrada verificada com SHA-256; LEIA_PRIMEIRO.md, CONTRATO_083.md, EVENTOS.jsonl e JUNTAR.md lidos. Cópia independente criada.
- Auditoria: servidor e jobs pertencem à C; somente novos arquivos no subdiretório codex e documentação própria.
- Decisão: verificar ajuda/recursos locais, restringir ferramentas explicitamente e validar isolamento com controle negativo sem login; nenhuma chamada real nos testes.
- Implementação: API CommonJS v1; runtime Termux com seleção privada de perfil; verificação da CLI/recursos, execução em stdin, parser JSONL incremental; limite de tempo/saída, cancelamento e coleta de cotas via RPC somente leitura.
- Testes iniciais: 19/20; fixture de filesystem encontrou política real do ambiente hospedeiro. Corrigida a injeção interna da pasta de política de teste (produção permanece fixa e bloqueia política não verificada). Incluído caso de bloqueio explícito.
- Verificação de robustez: quota fica desconhecida se snapshots contraditórios; recursos de execução unificada também desabilitados quando detectados; EOF RPC validado inclusive no encerramento assistido.
- Testes finais Node 24.24.0: 20/20 novos, 5/5 ponte original; verificações auxiliares de download, mídia e MCP aprovadas. Nenhum processo Codex real, conta, token real ou chamada de modelo.
- Preparação da integração: guia Termux e documentação do contrato. APK, asset original da ponte, versão e código Android não modificados. Validação física e composição B+C ficam para a etapa conjunta.
- Auditoria de propriedade: 377 arquivos da base idênticos em SHA-256 e modo; 12 arquivos novos exclusivamente nos dois diretórios B, zero alterados e zero removidos. Wrapper 0755 e ambos os ZIPs de assets intactos. Preparado delta reproduzível e entrega única.
