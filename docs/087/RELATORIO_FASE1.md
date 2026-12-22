# Integração 0.8.7 · fase 1 — candidata para revisão

Base final: main commit 4cb8e40e39602d2dda021f9bc73728d2aa7bc1e7 (0.8.6 código 59), que inclui a branch atualizar-lacreme-086. Entrada incremental Claude: SHA-256 8cd47085ce8d462896fa1e825df13a01e52359f5ba960d4c5bee3834d5066b3b. O patch original não se aplica diretamente. As três versões de WorkflowEngine e WorkflowRunner foram comparadas; não substituí a base final pelos arquivos Claude.

## Alterações

- Preservado ProjectFence086.admit dentro do synchronized da gravação, e acrescentado hook de falha usado nos testes.
- Preservados acceptR4, retryBusy, bridgeLost, resolveCheck e caminhos R4 do Codex. A política de envio incerto não reinicia efeito externo.
- Integradas reserva antecipada, hash, marca de envio, ID estável, proteção de concorrência e recuperação, com flag privada desligada no padrão. Não é idempotência garantida pelo serviço remoto.
- 087-R1-A: exceção durante confirmação de etapa externa não vira recusa que autoriza repetição. Cancelamento de coroutine é propagado; recibo inequívoco DONE/WAITING pode ser reconciliado; efeito incerto fica CHECK. Proteção de exceções também para o modo legado. No caminho de confirmação da 086, SkillRunner persiste sua transição antes de despachar.
- 087-R1-B: campo opcional earlyReservation distingue reserva inicial sem hash de registros legados. Tentativa não enviada preservada, mesmo se a flag for desligada após a reserva. Registros antigos sem os novos campos continuam decodificáveis. Marca de envio tem precedência.
- TOOL: uma leitura da flag por reserva, chave capturada junto à chamada, revalidação da autorização depois das escritas e admissão final sob lock. Se cancelamento/revogação vencer antes da admissão, nenhuma chamada é disparada. Após admissão o cancelamento ainda pode ser incerto (não é garantia de interrupção remota).
- Identidade do build candidato: preview 0.8.7 código 60, applicationId e política de assinatura da 086 preservados. Build padrão legado não alterado.

## Testes

O teste Orq087R1Test traz 17 cenários originais e sete regressões adicionais (24 métodos @Test): reserva inicial antes de prepare/hash; persistência da tentativa sob desligamento; IOException após confirmação em ambos os modos; cancelamento após confirmação; TEAM preaprovado incerto; revogação de envio direto entre as escritas; proteção ProjectFence da base final. A validação dos campos JSON inclui compatibilidade legado/earlyReservation.

No host de coordenação a tentativa de clone HTTPS não completou (cadeia de certificado não confiável), e não há javac, Kotlin, SDK/Gradle/apksigner. Sem contornar TLS. As versões exatas foram obtidas pelo conector GitHub e verificadas pelos hashes dos blobs. Testes Android completos serão registrados pelo CI; não considerar os 543 casos do relatório Claude como nova execução integrada. O workflow Android Preview roda tests, lint e assemble da variante Dev sem segredos; Orquestracao 087 roda a suíte completa com default forçado apenas na cópia descartável e Node. O fonte de produção mantém padrão desligado.

## Aceite

- [ ] CI de auditoria pública, suíte normal, lint, build Dev e suíte modo ligado + Node verdes.
- [ ] Verificar versão do commit que passou, sem contar testes repetidos como novos casos.
- [ ] Build privado pós-validação, certificado permanente comparado com 0.8.6, apksigner e hash. Nenhuma chave, senha ou APK assinado enviado ao repositório.
- [ ] Roteiro físico A14 (ROTEIRO_A14_087.md). Candidata ainda não aprovada, não iniciar Fase 2.

Nenhuma alteração na ponte, credenciais, UI, manifesto, dados reais ou permissões; sem uso de contas/modelos reais no teste. A chave não está no GitHub. Não mergear sem revisão dos resultados.
