# Checklist físico · Galaxy A14 · 0.8.1 (PENDENTE)

Use uma instalação de teste. Todos os itens estão PENDENTES. Teste com navegação por gestos e com três botões, fonte padrão e fonte máxima, TalkBack ligado e desligado e "Remover animações" ligado e desligado.

## Helena e nova conversa

- **H1.** Com uma conversa aberta, toque em Helena na barra. Esperado:
  - composer vazio no mesmo espaço;
  - a conversa anterior continua no histórico com as mensagens.
- **H2.** Toque em Helena três vezes seguidas. Esperado: o histórico não ganha conversas vazias.
- **H3.** Digite um rascunho, toque em Helena e abra o histórico. Esperado:
  - o rascunho virou uma conversa com esse título;
  - o rascunho foi preservado.
- **H4.** Durante uma resposta, toque em Helena. Esperado:
  - aparece o aviso;
  - a resposta termina na conversa de origem.
- **H5.** Abra uma conversa nova e bloqueie a tela por 10 min. Desbloqueie e use os recentes. Depois force o encerramento do processo pelas Opções do desenvolvedor e reabra. Esperado:
  - volta à mesma tela;
  - o rascunho continua lá.
- **H6.** Abra uma conversa por Hoje → "Continuar", por um resultado e pelo histórico. Esperado: abre a conversa com o ID pedido, nunca uma nova.
- **H7.** Apague uma conversa e tente abri-la por Hoje. Esperado: o diálogo "Registro não encontrado" aparece.

## Gesto do histórico

- **H8.** Na conversa vazia e na com mensagens, arraste da esquerda para a direita:
  - devagar além de 40%;
  - rápido e curto;
  - devagar e curto (deve cancelar).

  Feche arrastando de volta, tocando fora e com Voltar.
- **H9.** Arraste na vertical para rolar, selecione texto com toque longo e arraste, mova o cursor no campo de mensagem e role chips horizontais. Esperado: o histórico não abre em nenhum desses casos.

## Grafo

- **G1.** Abra Segundo Cérebro → Grafo sem escolher nó. Esperado:
  - aparece "Tudo";
  - os núcleos têm nomes legíveis;
  - existe a região "Sem conexões" (se houver nós soltos).
- **G2.** Pince até aparecerem os subtemas e depois os títulos. Toque num nó e confira o painel: título completo, origem, Abrir conteúdo.
- **G3.** Numa nota, use "Abrir no grafo" (Foco), depois "Tudo" e volte. Esperado: os filtros e o zoom de cada modo são preservados.
- **G4.** Abra a busca, escolha um resultado e confira o foco animado. Depois teste o modo lista com TalkBack.
- **G5.** Com propostas pendentes, confira as linhas pontilhadas "Sugestão", o "Ocultar sugestões" e o atalho para a Revisão.
- **G6.** Com cerca de 1.000 conhecimentos numa instalação de teste, meça:
  - o tempo até o primeiro quadro;
  - a fluidez da pinça;
  - a temperatura depois de 2 min parado (não deve haver animação contínua).

## Outras telas

- **T1.** Hoje sem pendências mostra a próxima ação no topo. Hoje com pendências mostra "Precisa de você" primeiro.
- **A1.** Abas: o contador abre o seletor com conta e domínio, "Nova aba" funciona e a navegação e o modo expandido continuam iguais.
- **M1.** Mais: confira cada linha, incluindo Configurações. Busque "backup".
- **B1.** Backup:
  - Criar cópia mostra o aviso de privacidade antes;
  - Restaurar mostra a prévia e Mesclar;
  - Voltar retorna à origem.
- **I1.** Inteligência:
  - "Configurar" aparece sem chave;
  - "Indisponível" aparece após uma falha;
  - "Permitir chamadas pagas" pede consentimento.
- **R1.** Revisão vazia mostra "Tudo revisado". Com versões, o botão leva a Versões.
- **X1.** A 360 dp e com fonte máxima, nenhum controle fica cortado ou sobreposto. Os alvos são de pelo menos 48 dp.
