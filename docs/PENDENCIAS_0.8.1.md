# Pendências · 0.8.1 (reforma visual)

## Testes acumulados: PENDENTES

Nesta rodada, nenhum teste físico e nenhuma campanha funcional foram feitos ou aprovados. Continuam PENDENTES:

- os checklists A14 de 0.7.1.11 a 0.8.0 (`docs/CHECKLIST_A14_*.md`);
- o checklist desta versão (`docs/CHECKLIST_A14_0.8.1.md`).

**O que foi verificado no ambiente de desenvolvimento** (nada disso substitui o aparelho):
- `-PhelenaPreview=true :app:assembleDebug` concluiu sem erro, gerando versionCode 53 / versionName 0.8.1.
- A suíte de testes de unidade existente passa: 38 classes, 349 testes, 0 falhas, 3 ignorados. Inclui o novo `BrainAtlas081Test`.
- `:app:lintDebug`: 0 erros, 19 avisos e 1 informação. A base tinha 18 avisos. O aviso a mais (`ModifierParameter` em `LaCremePageTitle`) foi suprimido com justificativa depois dessa execução; o lint não foi rodado de novo.
- Renders Robolectric a 360 dp, em `docs/renders_0.8.1`:
  - "antes" a partir do commit base;
  - "depois" com dados fictícios;
  - fonte 150% em Mais e em Hoje.

## Telas não renderizadas no Robolectric

| Tela | Motivo | Como conferir |
|---|---|---|
| Chat da Helena (vazio e com mensagens), gesto do histórico | Precisa de `AccountBrowser` e WebView reais | Aparelho, cenários H1–H9 |
| Abas (cabeçalho e seletor) | WebView e perfis | Aparelho, cenário A1 |
| Segundo Cérebro (Biblioteca, Organização, Histórico) | Precisa de `BrainStore` com arquivo real | Aparelho, com dados de teste numa instalação de teste |
| Inteligência, Modelos locais, Laboratório, Genesis | Precisam de chaves, runtime ARM64 ou assets | Aparelho |
| Fluxos (linha do tempo), Workspace, Equipe, Tarefas, Integrações, Skills, Terminal | Motores e armazenamento reais | Aparelho |

## Limites conhecidos

- **Grafo:**
  - Não há tags no modelo (`BrainNode`). Os núcleos usam projeto, relações aprovadas e componente; os subtemas usam categoria.
  - O destaque de vizinhança ignora sugestões.
  - O limite de 140 títulos por quadro vale só para os rótulos; os nós continuam todos desenhados.
- **Seções do Segundo Cérebro:** a fila de seções (Biblioteca … Histórico) rola na horizontal a 360 dp. O último rótulo aparece cortado na borda, como numa fila de abas roláveis.
- **Gesto do histórico:**
  - Na navegação por gestos, a faixa da borda esquerda continua sendo o Voltar do sistema.
  - Um carrossel horizontal já no início da rolagem pode consumir o arraste com o efeito de borda do Android 12+. Nesse caso, quem ganha é o carrossel.
- **Nova conversa com a Helena respondendo:** nada muda e aparece um aviso curto. A conversa nova não entra numa fila para abrir depois.
- **Atividade:** a exclusão de um registro passa pelo modo de seleção (menu ⋮). Não há mais botão em cada cartão.
- **Outras telas:** Workspace, Skills, Terminal, Integrações, Equipe e Tarefas receberam o tema, os nomes ("Equipe") e os plurais. A estrutura interna foi mantida. O redesenho completo nos moldes Notion/Linear/Android Settings fica como próxima etapa visual.
