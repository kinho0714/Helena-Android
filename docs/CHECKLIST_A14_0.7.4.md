# Galaxy A14 · laCreme 0.7.4

Use o APK gerado **com a chave definitiva** (pacote `br.com.helena.mobile.preview`). O APK de depuração entregue (`br.com.helena.mobile.preview.dev`, "laCreme Dev") instala **ao lado** da 0.7.3, com dados próprios: serve para conferir a interface, não a atualização.

## Atualização e preservação

- [ ] Na 0.7.3, exportar um backup e anotar: abas e apelidos, funcionários, conversas, contagem do grafo (60 conhecimentos, 2 documentos, 2 projetos, 0 relações), módulos Genesis e modelos instalados.
- [ ] Instalar a 0.7.4 por cima. Se o Android pedir para desinstalar, **parar** e registrar. Conferir 0.7.4 (46).
- [ ] Conferir sessões e cookies das abas, contas, chaves de API, conversas, arquivos, modelos baixados e memória. Reiniciar o aparelho e conferir de novo.

## Ferramentas e delegação

- [ ] "Quais funcionários estão disponíveis?" lista só os prontos, com o rótulo "Ferramenta · Consultar equipe".
- [ ] "O que o zEric pode fazer?", "Quais abas estão abertas?" e "O que está rodando agora?" respondem com dados reais.
- [ ] "Peça para o zEric escrever um parágrafo sobre o Cyberfield." A tarefa aparece atribuída ao zEric e aguardando aprovação. A Helena diz que nada foi enviado.
- [ ] Aprovar. Na etapa, "Copiar pedido e abrir aba" abre a aba do zEric com o pedido na área de transferência. Colar e enviar na aba. Copiar a resposta e usar "Colar resposta".
- [ ] "Mostre o resultado da tarefa" traz o texto colado.
- [ ] Com um funcionário de API (por exemplo, Gemini), delegar e conferir que a etapa executa sozinha após a aprovação.
- [ ] Os chips de atividade acima do campo mostram "trabalhando" ou "aguardando você" e somem ao terminar.

## Memória

- [ ] "O que sabemos sobre o Cyberfield?" (Gemini, com "Enviar também às APIs autorizadas" ligado): a resposta usa a memória e mostra chips de fonte. Tocar num chip abre o conhecimento no Segundo Cérebro.
- [ ] Repetir com o envio às APIs desligado: a resposta é local e avisa.
- [ ] "O que sabemos sobre o Projeto Abacaxi Lunar 987654?" → "Não encontrei registros na memória…". Nenhuma fonte.
- [ ] Segundo Cérebro → cartão "Organização": conferir órfãos e possíveis duplicatas. "Sugerir relações" leva à revisão. Aprovar algumas individualmente e outras em lote, descartar uma e repetir "Sugerir relações": a descartada não volta.
- [ ] Aprovadas as relações, o grafo mostra as arestas e a contagem de relações deixa de ser 0.

## Decisões e contradições

- [ ] Com o Aurora já registrado no Segundo Cérebro: "Registre a decisão: o Aurora vai usar PostgreSQL." A proposta fica no grupo do Aurora (não em "Geral"), sem a frase de instrução, com vínculo ao Aurora. Aprovar.
- [ ] Em **nova conversa**: "Registre a decisão: o Aurora vai usar MongoDB." Aparece o aviso de divergência e a proposta cita a decisão anterior. Aprovar: a anterior continua no grafo, marcada como substituída e ligada por "substitui".

## Interface

- [ ] O teclado fecha ao enviar e ao rolar a conversa.
- [ ] Os botões de imagem e vídeo somem ao digitar. "Detalhes da tarefa" só aparece com tarefa ativa.
- [ ] Uma resposta com tabela Markdown aparece alinhada, sem barras "|".
- [ ] O design da 0.7.3 (barra inferior, gaveta, paleta) está igual.

## Estabilidade e LFM3

- [ ] Benchmark sequencial com tela apagada por mais de 60 min: continua (wake lock renovado).
- [ ] Atividade sem progresso por 4 min mostra "Sem progresso há N min".
- [ ] LFM3 em modo local: "Quem está disponível?" responde pela ferramenta, sem depender do modelo. Uma pergunta livre longa: anotar tempo, resposta parcial e "Continuar".
- [ ] Login, OTP, isolamento de abas e downloads: repetir os itens do `CHECKLIST_A14_0.7.3.md`.
