# Auditoria da base 0.7.1.1

O teste físico do responsável confirmou login e OTP no Galaxy A14. O código de AccountBrowser, BrowserNavigation e Workspace veio do hotfix oficial. A publicação usa o mesmo pacote, a mesma chave e a biblioteca JNI ARM64 existente.

LocalInference é a entrada JNI. LocalModels controla instalação, inferência e métricas e guardava pesos completos em filesDir. A transferência apagava o parcial ao reiniciar. LocalLabScreen prendia os testes à composição, embora já gravasse cada caso. BrainAnalysisRunner dependia da Activity. HelenaChat delegava texto pela API apenas se chamado pelo executor. No modo Automático com modelo local, o chat comum chamava apenas LocalModels.generate. HelenaRouting e ConnectionVault controlam destino, modelo e credenciais. As chaves continuam no cofre. HelenaOrchestrator já guarda o plano, permissões, evidências de envio e resultados. Uma etapa enviada e interrompida volta como incerta. Funcionários Web já podem esperar atuação manual com entrega de resultados pelo painel.

O relatório do A14 contém a execução MiniCPM5. Na versão 1, “aguarde”, “Planejamento” sem JSON e “Etapa 2: revisão” foram rejeitados pela rubrica. A revisão separa evidência semântica, conformidade JSON, validade operacional e erro de execução. Mantém o resultado original no relatório histórico e permite reavaliar saídas sem rodar o modelo.

O importador já preserva o original, IDs, hashes, projetos e aprovação de propostas. Faltava distinguir o parser nativo da análise de outro motor e guardar a posição por motor. O WebView permanece sujeito ao ciclo do Android, inclusive nos downloads cujo conteúdo depende de um blob ativo.

## Dependências e limites rastreados

| Fluxo | Situação na 0.7.1.1 | Mudança na 0.7.1.2 |
|---|---|---|
| Modelos | Transferência descartava o parcial. Ativação, catálogo e JNI já existiam. | Serviço de transferência, intervalo validado e SHA-256 integral. |
| Arquivos de abas | Transferência e publicação criadas na Activity. Retry da mesma sessão e ponte blob já existiam. | HTTP em serviço no Android 10 ou posterior. Retomada pelo link da mesma aba se houver ETag forte. Blob continua dependente da página. |
| Laboratório | Cancelava ao sair da tela. Já media tempo, tokens e RSS amostrado. | Serviço local, checkpoints por caso, casos individuais e bateria v2. Temperatura da bateria e estado térmico são opcionais. |
| APIs e delegação | Planos persistentes, recuperação de despacho incerto, autorização por funcionário e adaptadores de API existentes. | A LFM3 escolhe entre destinos elegíveis, a execução usa o aplicativo e o resultado fica no chat e na fila. A conexão registrada expressamente com nome também pode ser escolhida diretamente. |
| Markdown | Original, hash, seções, propostas e aprovação no grafo já existiam. O processamento local era disparado pela tela. | Escolha de analisador, extração estrutural nativa, checkpoint por fonte e consentimento externo explícito. |
| Backup e autenticação | Base já exportava dados portáteis e o teste físico confirmou a alternância Gmail/OTP. | Algoritmos de backup e identidade dos perfis preservados. A atualização mantém o armazenamento local. Fragmentos temporários e despachos em curso ficam fora do ZIP portátil. |

O estado exibido distingue tarefa em espera de progresso mensurável. O usuário retoma após perda de processo, dentro das regras do Android. O aplicativo conserva a referência local de um despacho incerto para conferência, em vez de enviar a mesma solicitação de geração novamente por conta própria.
