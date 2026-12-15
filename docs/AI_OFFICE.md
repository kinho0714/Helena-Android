# AI Office

## Uso na 0.6.8

Abra **Helena → Opções da Helena → Equipe da Helena**. Em **Adicionar**, escolha uma aba, uma API com chave configurada ou um modelo local instalado. Ao adicionar ou configurar uma fonte, ela se torna elegível para cadastro. A equipe é voluntária e continua editável. Duas abas do mesmo provedor têm vínculos distintos.

Em cada funcionário é possível abrir a aba original, abrir as configurações da API ou conversar com ela pelo chat da Helena. Funcionários locais levam ao painel de modelos instalado no app. Nome, especialidades, preferência, atribuições futuras, permissões e histórico são independentes do nome e dos dados da conexão. Remover um funcionário mantém a origem.

| Estado | Evidência |
|---|---|
| Configurado | A origem está cadastrada ou instalada, ou a conexão aguarda verificação. |
| Disponível | Último teste da API, geração da API ou verificação explícita de sessão com resultado positivo, ou modelo local selecionado. |
| Trabalhando | Uma consulta, teste de conexão ou etapa de mídia observada está usando a origem. |
| Aguardando | Login manual, página em carregamento ou etapa existente que aguarda retomada. |
| Indisponível | Falha conhecida do perfil, conexão ou modelo removido, ou última falha conhecida de API. |
| Desconhecido | A sessão precisa ser verificada ou depende de um navegador externo. |

A verificação de sessão é manual nas opções da Helena. O painel abre sem iniciar WebViews ou chamadas de API. A abertura manual de uma API no chat seleciona o modo existente e depende de envio pelo usuário. A autenticação de um provedor só representa o estado observado da sessão. As permissões de tarefas são cadastradas com a delegação futura em mente. O processamento de pedidos de mídia continua usando os controles e as autorizações já existentes.

## Persistência e recuperação

O cadastro usa o armazenamento privado do Workspace. O histórico guarda até 30 eventos por funcionário, com horário e tipo. Não inclui prompts, resultados de conversa nem credenciais.

A versão 2 do backup exporta projetos, metadados de abas e configuração da equipe. O vínculo Web é identificado pelo UUID da aba original. Numa instalação distinta a aba restaurada recebe outro UUID e perfil. A mesclagem nunca liga funcionários a uma conta existente apenas pelo apelido. O backup não inclui cookies, chaves, OTP, e-mails cadastrados, modelos baixados ou histórico. As atribuições e permissões restauradas começam desativadas. Um funcionário Web cuja aba foi removida fica no cadastro local como indisponível. O backup inclui funcionários Web com aba exportável.

## Uso pela Helena na 0.6.9

A 0.6.9 usa atribuições e permissões para propor funcionários em planos revisados pelo usuário. A autorização de arquivos vale para a seleção no escritório e o controle das etapas. A sessão Web continua no perfil original. Veja [Helena Orchestrator](ORCHESTRATOR.md).
