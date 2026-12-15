# Auditoria da laCreme 0.6.8

- O cadastro do AI Office é persistido em `Workspace`. Cada funcionário Web aponta para o ID de uma aba e seu perfil. As APIs apontam para o cofre `ConnectionVault`. Modelos locais apontam para um modelo instalado. A equipe não mantém WebViews próprias.
- `HelenaWorkspace` monta fontes dinamicamente, abre a conversa Web original ou escolhe uma API no chat. `OfficeRuntime` observa disponibilidade e atividade dos fluxos existentes. As permissões e preferências eram apenas registradas.
- O chat da 0.6.8 tem seleção de modelos e recuperação própria, sem fila de tarefas vinculadas a funcionários. Ele também tem um modo de comparação voluntário, que permanece separado da delegação.
- `ImageVideoWorkflow` persiste o trabalho, os endereços de conversa e os arquivos verificados. Seu progresso e suas intervenções pertencem ao fluxo existente. Reutilizar a validação de arquivos e expor uma passagem assistida permite manter esses controles e a identidade dos perfis.
- `HelenaChat.generateWith` já controla faturamento, orçamento configurado e cooldown. O cliente usa endpoints autorizados e guarda as chaves fora do APK. A arquitetura nova pode reutilizá-lo sem expor chaves ao planejador.
- Backup v2, ProjectStore, importação Markdown, isolamento de abas, sessões, downloads e recursos visuais têm caminhos próprios. O orquestrador não requer migração deles.
- A proteção contra reenvio da fila precisa gravar a tentativa antes de iniciar a rede e diferenciar execução recusada de resultado incerto. Disponibilidade, cotas e geração Web não devem ser inferidas apenas pelo login ou pelas especialidades declaradas.
