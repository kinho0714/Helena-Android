# Roteiro A14 · 0.8.2 · até 5 minutos

Galaxy A14 com Android 15, versão 0.8.2 (54) instalada por cima da 0.8.1, com os dados mantidos.

Marque cada item como OK ou FALHOU. Se falhar, anote o que apareceu.

## 1. Exemplo 1 offline (1 min 30 s)
1. Ligue o modo avião.
2. Abra um espaço que tenha resumo e próxima ação, por exemplo a Aurora.
3. No chat, envie: `Helena, resuma este projeto, confira o que ficou pendente e me entregue um plano curto com a próxima ação.`

Confira:
- [ ] A Helena responde "Entendi. Montei um plano…" e logo depois mostra o plano (3 etapas no aparelho).
- [ ] O resultado chega na mesma conversa, com estas seções:
  - Situação;
  - Registrado;
  - Sugestões (não registradas);
  - Próxima ação, com [Registrado] ou [Sugestão];
  - Fontes;
  - Dados ausentes.
- [ ] Nenhum pedido de chave e nenhum aviso de rede.
- [ ] Se as skills não estiverem ativas: o cartão mostra **Ativar e aprovar**. Toque e confira que o resultado chega.

## 2. Exemplo 2 com dois funcionários automáticos (1 min 30 s)
Precisa de rede e de dois funcionários API **gratuitos**, autorizados e com permissão de texto, por exemplo "Redator" e "Revisor".

1. Desligue o modo avião.
2. Envie o pedido do exemplo 2.

Confira:
- [ ] O cartão mostra Redator → Revisor, o canal de cada um e "texto entregue na etapa 1".
- [ ] Toque em **Aprovar** duas vezes seguidas: a execução acontece uma vez só.
- [ ] O resultado consolidado chega na conversa, com a versão revisada e "Como foi feito", sem copiar e colar nada.

## 3. Acompanhamento e nova conversa (1 min)
1. Repita o exemplo 2 com o revisor como **aba** (ou sem revisor).
   - [ ] A Helena diz isso antes de iniciar.
2. Aprove. Abra uma **nova conversa** e envie `O que está rodando?`.
   - [ ] A resposta lista o pedido com a etapa.
3. Envie `O que falta de mim?`.
   - [ ] A resposta indica a aba.
4. Envie `Cancele o pedido`.
   - [ ] O cancelamento é confirmado.
   - [ ] A entrega parcial aparece na conversa original.

## 4. Fechar no meio (1 min)
1. Com um pedido API em andamento, feche o app pelos recentes e reabra.

Confira:
- [ ] Nada é reenviado sozinho.
- [ ] Se o retorno não foi confirmado, `O que falta de mim?` pede conferência.

## Fora deste roteiro
Os testes físicos acumulados das versões anteriores continuam **pendentes**. Veja `PENDENCIAS_0.8.2.md`.
