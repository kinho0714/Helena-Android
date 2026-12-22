# Galaxy A14 · roteiro da 0.7.7 (cerca de 10 min, filmável)

Use conteúdo fictício. Oculte notificações, e-mails, OTP e chaves antes de gravar. Anote o minuto e a mensagem visível de qualquer falha. **Use só o APK assinado com a chave oficial.** O APK `.preview.dev` deste ambiente é de teste e instala como app separado. Não esgote cotas nem provoque aquecimento de propósito.

Preparação (fora da gravação): Aurora com resumo citando "Nebulosa" e Aurora II citando "Canela"; **Resumir projeto** e **Preparar briefing para zEric** ativos nos dois.

| Min | Passo | Esperado | OK? |
|---|---|---|---|
| 0:00 | **1. Atualização.** Na 0.7.6 oficial, exporte um backup. Instale com **Atualizar**. Se pedir desinstalação, pare. | Versão 0.7.7 (49). Perfis Web, abas, modelos, tarefas, downloads, grafo, projetos e skills intactos. | |
| 1:00 | **2. Primeiro acesso.** Workspace → Aurora → **Terminal**. Toque em **Agora não**, digite `projeto`. Depois **Autorizar nesta sessão** e `projeto` de novo. | Cartão de escopo. Recusa com "Nada foi lido". Após autorizar, resumo com Nebulosa. | |
| 2:00 | **3. Isolamento.** `memoria "Nebulosa"`. Troque para Aurora II pelo menu ⋮. | Aurora II pede autorização de novo, campo e saída vazios. Após autorizar, `memoria "Nebulosa"` não encontra nada; `memoria "Canela"` encontra. `status` com um ID de Aurora: "Nenhuma execução … neste projeto". | |
| 3:30 | **4. Prévia e troca.** Em Aurora, `executar lacreme.resumir_projeto`. Com a prévia aberta, troque para Aurora II e volte. | A prévia foi descartada, nada foi executado. Repita e toque **Confirmar e executar**: resultado em Markdown com Nebulosa, ID igual em Skills e Tarefas/Resultados. | |
| 5:00 | **5. zEric.** `executar lacreme.briefing_zeric "Apresente a Aurora"`. Toque duas vezes rápido em **Confirmar e executar**. Abra uma segunda conversa no mesmo projeto. Copie, abra a aba, envie manualmente e cole a resposta. | Uma tarefa só. 1/1 em Tarefas e Resultados. O registro da Helena aparece na conversa onde o briefing começou. O Terminal de Aurora mostra Concluída; o de Aurora II não. | |
| 7:00 | **6. Teclado e navegação.** Com o teclado aberto, use **Anterior**, **Seguinte**, um exemplo e **Copiar saída**. Repita com gestos e com 3 botões. Aumente a fonte. | Ações visíveis acima do teclado. Exemplos e histórico só preenchem. Texto selecionável. Nada cortado com fonte grande. | |
| 8:00 | **7. Cancelar e processo.** Prepare outro briefing e deixe aguardando. `cancelar ID` → **Manter**. Encerre o app pelos recentes e reabra. Ative o modo avião e rode `projeto` e `tarefas`. | "Nada foi cancelado". Após reabrir: autorização pedida de novo, execução aguardando ou "interrompida", nada reenviado. Leitura funciona offline. `cancelar ID` → **Confirmar cancelamento** com o aviso sobre envio manual. | |
| 9:00 | **8. Erros e limpeza.** `abrir /sdcard`, `projeto; tarefas`, `executar ../x`. Depois `limpar` e **Apagar histórico**. Opcional: restaurar o backup do passo 1 num perfil de teste. | Mensagens claras, nenhuma tarefa criada. `limpar` mantém histórico; apagar remove só o histórico do projeto. Backup sem perda de dados locais. | |

Ao final, registre: aparelho, Android, versão instalada, tempo total e falhas com minuto.
