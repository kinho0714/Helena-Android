# laCreme · roteiro físico 0.8.7, Fase 1 (Galaxy A14, Android 15)

**Só iniciar depois de CI verde e confirmação do certificado.** A 0.8.6 permanece a base instalada. A candidata 0.8.7 tem versionCode 60; a variante oficial deve manter br.com.helena.mobile.preview e o certificado definitivo verificado. A variante Dev (.preview.dev) é separada, usa assinatura de depuração e não substitui o app instalado. Não desinstale a 0.8.6, não apague dados e não use o dossiê real.

## Preparação

- No app 0.8.6 exporte um backup e guarde fora do app. Anote contagens de projetos, conversas e perfis, não seus dados pessoais.
- Confirme teste JVM integrado, lint e build. Verifique package, versionCode, certificado SHA-256 e hash do APK assinado antes de instalar. Se assinatura divergir: pare.
- A durabilidade experimental é **desligada por padrão**. A variante oficial não é depurável e não aceita run-as. Para os testes com flag ligada, use uma instalação Dev separada, sem dados, contas ou chaves reais. Não use root nem altere preferências privadas do app oficial.
- Se houver ADB autorizado a partir de um computador, instale apenas o APK Dev identificado e ligue a flag nele, com o app parado. Não use estes comandos no pacote sem o sufixo .dev.

```sh
adb shell am force-stop br.com.helena.mobile.preview.dev
adb shell 'run-as br.com.helena.mobile.preview.dev mkdir -p shared_prefs'
printf '%s\n' '<?xml version="1.0" encoding="utf-8"?><map><boolean name="durable-effects" value="true" /></map>' | adb shell 'run-as br.com.helena.mobile.preview.dev sh -c "cat > shared_prefs/orq-087.xml"'
```

Verifique no fluxo local concluído se o log da etapa contém o identificador de efeito hx-…; não leia/exporte outros dados das preferências. Para desligar (Dev apenas):

```sh
adb shell am force-stop br.com.helena.mobile.preview.dev
adb shell 'run-as br.com.helena.mobile.preview.dev rm -f shared_prefs/orq-087.xml'
```

Se estiver apenas no celular e não houver ADB/Dev, marque testes com flag ligada **bloqueados**, não aprovados. Não tente contornar o isolamento.

## Rodada A — regressão 086 e atualização oficial, flag desligada (após pacote assinado disponível)

| ID | Ação | Esperado | Observado |
|---|---|---|---|
| A1 | Atualizar por cima; reabrir duas vezes | Dados preservados, versão 0.8.7, histórico e rascunho | ___ |
| A2 | Sem destino explícito perguntar “Quais IAs estão disponíveis?”, “Quais projetos tenho?” | Inventário local, nenhuma chamada externa | ___ |
| A3 | Abrir dois projetos descartáveis; tentar remover um com workflow pendente; cancelar antes de remover | Limpeza bloqueada até resolver pendências; outro projeto intacto | ___ |
| A4 | Importar Markdown fictício, duplicar, lixeira, restaurar, expurgar e reimportar | Estado e mensagens coerentes, nenhum dado real | ___ |
| A5 | Conferir ponte e dois perfis existentes sem atualizar/reparear só por causa da versão interna | Status apenas local; não confundir ready com resposta real. | ___ |

## Rodada B — durabilidade (Dev descartável, flag ligada, sem conta real)

Crie projetos “Aurora teste 087” e “Canela teste 087”. Use uma skill local, funcionário assistido fictício e servidor MCP demonstração. Não use provedor pago. Para casos de atraso, use fixture de teste local que possa bloquear a resposta e contabilizar as chamadas. Sem um executor lento controlado, marque as janelas de queda como não reproduzidas.

| ID | Ação | Esperado | Observado |
|---|---|---|---|
| B1 | Fluxo local; confira Detalhes; reabrir duas vezes | Resultado único; ID hx-; nenhuma transferência real | ___ |
| B2 | Fluxo SKILL/TEAM assistido, aprovar e fechar antes de registrar a resposta; reabrir e concluir | Uma tarefa; resultado na conversa de origem apenas uma vez | ___ |
| B3 | Aprovar TOOL lento; force-stop durante a chamada; reabrir duas vezes | CHECK/conferir envio; contador do servidor continua 1; nenhuma repetição automática | ___ |
| B4 | Repetir B3; desligar a flag com o app parado e reabrir | Registro marcado permanece CHECK, não reaparece automaticamente nem reenvia | ___ |
| B5 | Dois toques na aprovação; aguardar resultado; reabrir | Uma única execução/entrega | ___ |
| B6 | Cancelar durante TOOL lento e liberar retorno atrasado | Fluxo permanece cancelado; retorno não conclui outro pedido; cancelamento remoto pode ser incerto | ___ |
| B7 | Alternar projetos/perfis durante espera; conferir histórico e retorno | Não tomar resultado de A como B; não trocar conta automaticamente | ___ |

## Rodada C — recuperação Codex R4 (só com sua autorização e cota conhecida)

Preferir simulação. Se testar no seu perfil real posteriormente, use mensagem curta e distinta por perfil, uma única vez. Verifique projeto, perfil e destino no cartão antes de autorizar. Interrompa sessão/app durante tarefa e use recuperação, não iniciar novamente. Esperado: recibo confirmado conclui a etapa pelo caminho R4, resposta única no chat de origem; BUSY comprovado oferece nova aprovação, evidência incerta mantém CHECK. Com revisão posterior, Codex concluído e revisão pausada/aguardando. Se cancelar antes da recuperação, não concluir novamente.

## Registro

Para cada ID: data/hora, versão e variante, flag, dispositivo, esperado, observado, status PASS/FALHA/BLOQUEADO e evidência sem tokens ou e-mails. Não avance para Fase 2 se houver duplicação, perda de dados ou transição incorreta. Não misture testes da 086 e 087.
