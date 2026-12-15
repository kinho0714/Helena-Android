# Validação do complemento da laCreme 0.6.9

| Verificação | Resultado |
|---|---|
| Testes da build-base | 83 passaram |
| Testes do complemento | 88 passaram, 5 novos |
| Lint | 0 erros e 6 avisos |
| APK anterior → complemento | VersionCode 28 → 29, pacote br.com.helena.mobile.preview e nome 0.6.9 |
| Certificado SHA-256 | `e59382c3877589d46703aafe129315b5ca160187ccd166cf6639d7219b6773bb` |
| SHA-256 do complemento | `7d0d8e6a2a659416a0362b075a3baac8756964972398ffb410ef5ae6f67357d9` |
| Verificação do APK | Assinatura verificada em ambos os APKs e alinhamento a 16 KiB. |
| Preservação conferida no fonte | Roadmap idêntico, recursos visuais idênticos, navegador, armazenamento de contas, projetos, downloads, backup e arquivo da fila comparados com a 0.6.9 original. |
| Motor local | Biblioteca ARM64 idêntica à da 0.6.9 original. |

Os testes novos cobrem bloqueio antes da geração, identificação de migração ou remoção do modelo, política de acesso gratuito, erro 404 sem troca de provedor, virada diária no Pacífico e registro de tokens presentes ou ausentes. API e erros de rede foram exercitados por simulação. O script de downloads simulou PNG, ZIP, APK e MP4 e conferiu dados, repetição e tentativa posterior.

Nenhum A14 estava conectado. A compatibilidade de atualização foi conferida pela assinatura e pelo manifesto. Instalação, preservação das sessões, comportamento das APIs e visibilidade dos contadores ainda precisam de teste no aparelho.

## Checklist físico

1. Anote o estado da equipe, abas, sessões e projetos na 0.6.9 oficial anterior. Instale o complemento com **Atualizar** e confira os dados.
2. Em Inteligência da Helena, confirme o catálogo com sua conexão autorizada. Teste um ID que exige revisão e restaure a escolha original. Confira que nenhum modelo substituto foi executado.
3. Delegue um texto por uma API aprovada, abra **Equipe da Helena → funcionário → Uso da equipe** e confira a tentativa, a resposta e os tokens quando enviados. A cota real continua no painel do provedor.
4. Delegue uma atividade Web. Confira o rótulo de sessão assistida, abra a aba correta, registre o resultado e confira a atribuição de uso.
5. Interrompa uma etapa já iniciada e reabra o app. Confira que a fila mantém o estado e pede conferência em caso de envio incerto. Repita um download habitual e confira o projeto e o arquivo.
