# Segundo Cérebro — gerenciamento de conhecimentos

## Fluxos

- Biblioteca: toque e solte para abrir, toque longo ou botão de três pontos para gerenciar. **Selecionar** permite marcar itens individualmente ou todos os resultados do filtro; a confirmação mostra elegíveis, seções, relações e bloqueios. Os bloqueados ficam intactos.
- Grafo: no modo Tudo ou Foco, toque breve, pinça, pan, busca, lista e animação continuam disponíveis. Toque longo em um nó abre o menu; o painel de seleção e a lista também têm três pontos com descrição acessível. A geometria antiga não é exibida enquanto um novo recorte é calculado.
- Ocultar do grafo: somente visual. O item permanece na biblioteca, busca, contexto e origem. Para reexibir, abra o menu na biblioteca; relações ocultas podem ser reexibidas nos detalhes de qualquer ponta. O filtro do atlas indica quantos foram ocultados.
- Relações: relações manuais podem ser removidas ou ocultadas. Relações geradas são protegidas e apenas ocultáveis. A remoção manual registra supressão de mesma direção/label normalizado, liberada por criação manual explícita.
- Abrir origem: projeto do ProjectStore é aberto no fluxo já existente; seções e fatos com fonte Markdown apontam para o documento de origem; originais particulares são lidos no detalhe. Nota manual sem arquivo não possui fonte externa navegável.
- Enviar à lixeira: snapshots guardam IDs originais, corpo, metadados, seções derivadas, referências de origem e relações. Desfazer imediato ou entrar pela lixeira (ícone no cabeçalho). Restaure ou exclua definitivamente individualmente ou em lote. Nenhum prazo/limpeza automática da lixeira.
- Exclusão definitiva: confirmação exclusiva. Retira conteúdo recuperável, revisões diretamente afetadas e títulos históricos do item; mantém evento genérico e marcadores de supressão. Originais privados e arquivos auxiliares de análise são limpos após commit, com nova tentativa ao carregar se necessário. Nunca apaga arquivo externo escolhido no Android nem o arquivo do ProjectStore.

## Proteções adotadas

- PROJECT_STORE, SECTION, documentos ligados ao ProjectStore, itens ligados a mais de um projeto e itens com referência explícita de Workspace (inclusive seções dependentes) não podem ir diretamente à lixeira. Ações possíveis: ocultar do grafo, abrir origem e administrar vínculos. Isso inclui uma referência explícita de Workspace mesmo em um só espaço, por decisão conservadora, para não invalidar registros compartilhados.
- Documento privado com conhecimentos aprovados que o usam diretamente como origem também é protegido. Primeiro revise esses conhecimentos. A seleção mista não exclui o documento junto sem mostrar a proteção; após mover os dependentes elegíveis, pode-se confirmar o documento separadamente.
- A ocultação **não** promete ignorar a memória inteira. O Markdown e o contexto de projeto podem continuar fornecendo texto, inclusive seção visualmente oculta.
- O grafo ativo não contém snapshots de lixeira. BrainStore.review, stage e decideBrain impedem uso de IDs descartados, fontes removidas e conteúdo/citações equivalentes conhecidos. Importar o mesmo Markdown normalizado não ressuscita item. Selecionar referência antiga avisa se o item está na lixeira ou indisponível.
- A supressão por hash de conteúdo/citação exata pode ser conservadora (bloquear uma proposta equivalente). Não tenta deduplicação semântica de toda paráfrase possível. Uma anotação manual nova deliberada continua permitida.
- Sugestões pendentes não são fatos aprovados; ficam excluídas da fila ativa enquanto usam item descartado; novas gravações da fila podem descartar sugestões antigas. Versões aplicadas permanecem enquanto o item está recuperável; restore de exclusão aprovada marca essa revisão desfeita. Não reverte alterações posteriores em outros nós.
- Restauração é atômica para os itens selecionados. ID/conhecimento equivalente ativo, capacidade, origem privada ausente/corrompida, ou documento de origem ainda na lixeira sem seleção conjunta impedem a restauração. Relações com outra ponta na lixeira aguardam segunda restauração; relações com ponta definitivamente ausente, suprimidas ou em conflito não são inventadas e são contabilizadas. Um fato cujo documento foi descartado pode voltar como fato com indicação de origem removida.
- Os limites existentes (1.000 nós, 3.500 relações distintas, 96 documentos, 24 MiB de JSON) abrangem ativos + snapshots. Assim a lixeira não excede deliberadamente o espaço necessário para reativar itens. Sem evicção silenciosa: operações acima do limite falham, e o usuário pode liberar espaço explicitamente.

## Persistência e portabilidade

second-brain/knowledge.json, formato lacreme-brain v3, agrega lixeira, visibilidade e supressões no mesmo snapshot validado e substituído atomicamente (arquivo temporário, sync e rename atômico do BrainJournal existente). v1/v2 são lidos sem estado de gerenciamento. Não houve alteração no versionCode/versionName. Um binário antigo não lê v3; preserve backup da base antes de testar a integração e não use downgrade direto sobre a base migrada.

BrainArchive conserva o contrato do manifesto ZIP, inclui originais ativos + recuperáveis e aplica as verificações de integridade/credenciais também à lixeira. knowledge.md exporta só a memória ativa; knowledge.json e originals/ incluem lixeira, histórico e supressões. PortableBackup usa esse contrato existente sem mudanças de código. Mescla prioriza nós ativos/descartados locais em conflito, sem apagar conhecimento ativo local com tombstone estrangeiro e sem reativar ID descartado local. Marcadores de supressão podem ser importados como prevenção de recriação, não como autorização para apagar localmente.

## Limites de alcance

- Não apaga conversas, saídas já produzidas, caches de outros módulos, memória de provedores, histórico externo, arquivos externos, backup anterior, telas previamente abertas em outros módulos ou cópias externas. Não é apagamento seguro de mídia/disco.
- Conhecimentos independentes podem citar texto do item. Não há varredura destrutiva de conteúdo livre; permanecem enquanto não forem administrados explicitamente.
- Análise já despachada a um provedor não pode ser desfeita; novas iterações consultam a presença ativa, estágio/aprovação e gravação de progresso descartam resultados incompatíveis. Cache de chamada já em curso pode sobreviver até terminar.
- Arquivos auxiliares ficam separados do snapshot por contrato legado. Commit do descarte precede remoção física; falha de I/O pode deixar arquivo auxiliar órfão, mas não reativa conhecimento. O aplicativo informa falha de limpeza e tenta remoção dos originais privados comprovadamente descartados em leituras subsequentes.
- Validação física de toque longo/zoom/TalkBack e concorrência real no A14 exige teste de integração. Veja ENTREGA/TESTES.md.
