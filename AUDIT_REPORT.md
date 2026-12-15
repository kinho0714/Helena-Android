# Auditoria do snapshot para GitHub

- **Origem:** projeto Android fonte da laCreme 0.7.1.10. A raiz Gradle foi movida para a raiz da árvore de publicação. Documentação, CI e checagens foram adicionados, com exemplos sintetizados em quatro arquivos de testes/recursos. Aplicativo e biblioteca nativa mantidos.
- **Versão:** em `app/build.gradle.kts`, `helenaPreview=true` define 0.7.1.10, code 41. O caminho oficial é `br.com.helena.mobile.preview`; o CI usa o pacote de desenvolvimento `br.com.helena.mobile.preview.dev`.
- **Conteúdo:** `.github/workflows` para auditoria e CI, `app/src/main` para app, manifesto, recursos e JNI, `app/src/localPreview` para o motor ARM64, `app/src/test` para testes, `gradle/wrapper` para o Wrapper e `tools` para scripts.
- **Segurança:** pacote construído da subárvore fonte. Geração de APKs, pesos, logs, caches, backups, relatório de benchmark privado e material de assinatura ficam fora. Verificador de arquivos e expressões de segredo em `tools/verify-public-tree.py`.
- **Integridade:** checksums do Wrapper e do motor verificados. Os arquivos de execução presentes foram auditados no pacote e em um índice Git local. O tamanho do maior arquivo é 4.918.616 bytes. Veja a estratégia de recuperação em [dependências](DEPENDENCIES_AND_LICENSES.md).
- **Limites:** SDK/JDK, distribuição Gradle, dependências de repositórios Maven, pesos e checkout upstream do llama.cpp são externos. O script nativo indica b12088, mas o SHA completo do checkout original não foi preservado. A compilação normal com o binário incluído não depende do checkout upstream.
- **Integração:** instruções em [CONTRIBUTING.md](CONTRIBUTING.md). O tamanho e SHA-256 do ZIP final constam no relatório externo entregue com o download. O ZIP não inclui a si próprio.
