# Contribuir e integrar a 0.7.1.10

Use uma branch por alteração. Mantenha o namespace, os formatos persistidos e o design da laCreme. Para reportar erro, inclua versão, passos de reprodução e o tipo de origem (aba, API ou modelo local); use dados sintéticos. Rode as verificações em [README_BUILD.md](README_BUILD.md) antes de pedir revisão.

## Atualizar kinho0714/Helena-Android preservando o histórico

Parta de um clone de `kinho0714/Helena-Android` com acesso autorizado. Verifique que já está na branch padrão remota correta (por exemplo, `main` ou `master`), que ela contém o histórico da 0.5.8 e que o checkout está limpo. O ZIP é um snapshot do projeto. Integre ao clone existente em um commit novo para conservar todos os commits anteriores.

1. Baixe o ZIP para `Downloads/laCreme` e extraia em pasta separada. No Termux, o Android costuma expor a pasta como `~/storage/downloads/laCreme` após `termux-setup-storage`. Compare o SHA-256 com o relatório de entrega. A pasta extraída contém `settings.gradle.kts`, `app/` e `.github/` na raiz.
2. Confira o remoto e escolha a base a partir da branch padrão atual:

   ```bash
   git remote -v
   git fetch origin
   git status --short
   git log -5 --oneline
   git remote show origin
   base=$(git symbolic-ref --short refs/remotes/origin/HEAD)
   git switch -c integracao/0.7.1.10 "$base"
   ```

   Se `origin/HEAD` não estiver configurado, use explicitamente o nome remoto mostrado pelo servidor. Verifique a estrutura da 0.5.8 com `git ls-tree --name-only HEAD`. O projeto atual é plano: Gradle na raiz do repositório e o módulo em `app/`.

3. Aponte `snapshot` à pasta extraída. Copie os arquivos incluindo os ocultos e compare os caminhos:

   ```bash
   snapshot="/caminho/para/laCreme_0.7.1.10_GitHub_Source"
   test -f "$snapshot/settings.gradle.kts"
   cp -a "$snapshot/." .
   git status --short
   git diff --stat
   ```

   Revise arquivos legados que estiverem apenas na 0.5.8, principalmente fontes, módulos, APKs, configuração e workflows obsoletos. Remova explicitamente apenas os que foram substituídos. Preserve arquivos do repositório que continuam pertinentes, como licença autoral ou configuração de mantenedores. Se a base antiga aninhar o projeto, consolide na raiz antes de preparar o commit, evitando duas árvores Gradle. O APK e o Developer Handoff ficam fora do checkout.

4. Revise e prepare o índice, depois execute o verificador e a regressão:

   ```bash
   git add -A
   python3 tools/verify-public-tree.py --tracked
   git diff --cached --check
   git diff --cached --stat
   git commit -m "Integra a base laCreme 0.7.1.10"
   git log --oneline --graph -10
   ```

   Confirme que a branch inclui a base anterior com `git merge-base --is-ancestor "$base" HEAD`. Sem SDK no Termux, rode o verificador local e registre que o build está pendente de CI.

5. Com autorização para publicar, envie **apenas** a branch de integração com `git push -u origin integracao/0.7.1.10`. Abra um pull request para a branch padrão e espere a auditoria e o CI. Prefira um merge que preserve o histórico existente. Depois da revisão e validação, confirme que `v0.7.1.10` está livre. Crie uma tag anotada no commit validado da branch padrão e envie essa tag explicitamente, mediante autorização. Preserve qualquer tag preexistente e use push normal.
