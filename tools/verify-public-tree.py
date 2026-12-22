#!/usr/bin/env python3
"""Check the publishable source tree or Git index without displaying secret values."""
import argparse
import hashlib
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parent.parent
REQUIRED = {
    ".github/workflows/android.yml", ".github/workflows/public-audit.yml", ".gitignore",
    "settings.gradle.kts", "build.gradle.kts", "gradle.properties", "gradlew", "gradlew.bat",
    "gradle/wrapper/gradle-wrapper.properties", "app/build.gradle.kts",
    "app/src/main/AndroidManifest.xml", "app/src/main/cpp/CMakeLists.txt",
    "app/src/main/cpp/local_inference.cpp", "app/src/main/assets/llama.cpp-LICENSE.txt",
    "app/src/main/res/drawable/lacreme_mark.xml",
    "app/src/main/java/br/com/helena/MainActivity.kt",
    "app/src/test/java/br/com/helena/ImageVideoJobTest.kt", "tools/build-local-runtime.sh",
}
BINARIES = {
    "gradle/wrapper/gradle-wrapper.jar": "2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046",
    "app/src/localPreview/jniLibs/arm64-v8a/libhelena_local.so": "e1f2a720b244324a5451e4ac9c5fd0b08a8e30a59bc664d6a99fbace1323b7bd",
}
# Origem: laCreme_0.8.6_integrado.zip, SHA-256
# 777be8972c97546de8cab6cfaf7bdb10a4c932d7548d01d85a23c80f2dfa6faa
# Apenas os dois assets obrigatorios. O checksum continua obrigatorio.
ASSET_ZIPS = {
    "app/src/main/assets/Helena_Genesis_v1.0.zip": "b88510eb1c9591722bdba0d92d1ea9c47f117362ef31cf7f9bca5bcaae8f0ef5",
    "app/src/main/assets/helena-bridge.zip": "40332cb8b0e0c20e5e5db0c170cf7d2ec904229e54f54c546019070daed6d79b",
}
# Evidencias de interface 0.7.7 a 0.8.4.1, opcionais, caminho e bytes exatos.
DOC_IMAGES = {
    "docs/084/CLAUDE/CAPTURAS/01_workspace_sem_projeto.webp": "ef97f6217c2a7458171b11340d7de02f5e7134632c6a531b18263c7b737d5218",
    "docs/084/CLAUDE/CAPTURAS/02_workspace_projeto.webp": "7b9f85d28be961bcfea7dcf4546311524fcf523b2a61920b8715a2085d14f8d7",
    "docs/084/CLAUDE/CAPTURAS/03_workspace_projeto_fonte130.webp": "7456552c8bde2b651bcf451d36a229aca4c879d07a47b62a3c2dcbfb044d9d02",
    "docs/084/CLAUDE/CAPTURAS/04_workspace_secao_arquivos_vazia.webp": "23e9e6e5d2ffa99c93bc0eb2336b640baeafecf81c4f63a266b6eec61dcd9c28",
    "docs/084/CLAUDE/CAPTURAS/05_skills.webp": "5c5ddc8a4773527444a1d1aa92c643c98a96fe762951739ba7181b96c2aee5c4",
    "docs/084/CLAUDE/CAPTURAS/06_skills_fonte130.webp": "a7a53ddef0b4b71518d91321a64dfdda43ea97c27fb8fcdc9fe94fd321b8712d",
    "docs/084/CLAUDE/CAPTURAS/07_integracoes.webp": "b24ed5e286d399f9c45351dba5630cfcd4a6549c274c0bbc8607366bf92b2b50",
    "docs/084/CLAUDE/CAPTURAS/08_integracoes_fonte130.webp": "61408850a06e6a8730c6c224b21ecbbef34bc73d385c2ec20e6419ecded998ae",
    "docs/084/CLAUDE/CAPTURAS/09_terminal_autorizacao.webp": "606231f524ee768348d28a33208f33cc757698301a16c7cc234fbf2c8cb89eee",
    "docs/084/CLAUDE/CAPTURAS/10_terminal_saida.webp": "fb72fea25a2d25ee6f32a343261b877b6511a742782719ef798ca4319e9f72df",
    "docs/084/CLAUDE/CAPTURAS/11_terminal_fonte130.webp": "c6cd2eb96c2b6a715944706764f9b86ec4e5c7ba2d3ccd5f66054c00a67cd3b2",
    "docs/084/CLAUDE/CAPTURAS/12_equipe_vazia.webp": "0d2145bace2660cf43f15ed6877cee8902a054c14039efc2d9603e0551440e7c",
    "docs/084/CLAUDE/CAPTURAS/13_equipe.webp": "1c6d62fa1353c9cf9d71664ee05007ed9500d54f9c1ecde8972d4a51b5dc3ba5",
    "docs/084/CLAUDE/CAPTURAS/14_equipe_fonte130.webp": "d67854319f41a502f80b2230a3c532df0d7fea4f19b1051119d4bbfc0f6df0cc",
    "docs/084/CLAUDE/CAPTURAS/15_equipe_pessoa.webp": "158c6bdd8dac1abcfe8c3d34ca715bb8726a085ef89d5b484956bb41c9122c30",
    "docs/084/CLAUDE/CAPTURAS/16_tarefas_vazia.webp": "cfdb644a4bfc45da325648929972e86a7d2e20eda48a18632c177788b688b55f",
    "docs/084/CLAUDE/CAPTURAS/17_tarefas.webp": "f9537d9501613bf45c8ed9c9b0c896874f5cfaa7ce5506a41d7827f6d3260074",
    "docs/084/CLAUDE/CAPTURAS/18_tarefas_fonte130.webp": "06cf7a0ff11baa10fd2e64db50fc9394fbed428ec89939a39ba61c353795cc6a",
    "docs/084/CLAUDE/CAPTURAS/19_tarefa_bloqueada.webp": "2fca0aba684fa8fe5185ff161d8f706b8fa2811bedc10ea8bd0a3054ce514908",
    "docs/084/CLAUDE/CAPTURAS/20_segundo_cerebro_360.webp": "50dbdb6adcf93b3eccecea82e58918307fe3b4ebae71f8dd31357ae936188018",
    "docs/084/CLAUDE/CAPTURAS/21_segundo_cerebro_360_fonte130.webp": "7654884b002d5badd4c0f63d9863f823c92b0823cbab60c42a38ba51a3fc1fff",
    "docs/0841/renders/antes/biblioteca_360.png": "d37b79897c0081c07c3d0c652b472d5654df438b6cf7ba9d5f22643790e87ce2",
    "docs/0841/renders/antes/biblioteca_360_fonte130.png": "b121157fc06cbe35271773d3d33c71147f106b950c62eb28a4aec00c664e0fc3",
    "docs/0841/renders/antes/grafo_360.png": "542949b6e3ccad062e8a64bc98d07fec20c5844ec75256194b28f6e15f85c0f0",
    "docs/0841/renders/depois/biblioteca_360.png": "880160ba74a3735a3ee1c2bced2b9e1ff3e562eda505498faf158cfe0412a64d",
    "docs/0841/renders/depois/biblioteca_360_fonte130.png": "28c173eec8b259e82a535739db718f54c66095d06cd1f8e29592071223513130",
    "docs/0841/renders/depois/grafo_360.png": "653cd1176d9877e56ea55c8cfd053b301bf6cd504e7fca601e54b3d3798ca8ce",
    "docs/renders_0.7.7/01_primeiro_acesso.png": "32b261223c0345bcb132e03496bcc07eec933320a9a8bb1a97f08e26874b4369",
    "docs/renders_0.7.7/02_leitura.png": "1b1497cdd02ba5b005b108e6a919413ae6ae40e6cf2b92edf93d29446d0c2ccc",
    "docs/renders_0.7.7/03_previa_zeric.png": "81cd9ba027ba14242f414053aa3a8e20fa70d9ce907317609569a40d047a2b5d",
    "docs/renders_0.7.7/04_resultado_e_cancelar.png": "cb5ed633e5bc19cc5181d2dfd6d1fd645c415560d4016c1de610c058540a2a3d",
    "docs/renders_0.7.7/05_fonte_130.png": "23cdff99d70fcaf83c9feea48da7c904f7e36cc6b37e5ab52afc2934e8e42d47",
    "docs/renders_0.7.7/06_sem_projeto.png": "a6fcf4ff69d5bd5f3ae9160a4ba0ffa1a6aba20cbda7e3356406eb9992b100d7",
    "docs/renders_0.7.7/07_negado_e_erros.png": "3f297bb0c26c9f8bb2fdb78962430526aec1387a6e77cc2eb6c4d610c6a2ff2d",
    "docs/renders_0.7.8/01_inicio_vazio.png": "746c011c367d8768a45671016700a77c208f2ef787ae7a1ebae7fa18c7cff9ad",
    "docs/renders_0.7.8/02_editor_modelo.png": "14bb7a321ff03e0d1c48ba46b6a9488fbe845adf080904cbf282d928ba008f60",
    "docs/renders_0.7.8/03_inicio_com_fluxo.png": "6ac1d7a5af72b6fb3fded1d2f6202113a93bb6db6cb72de7f9210eb41e11f272",
    "docs/renders_0.7.8/04_previa.png": "66369bf334a409dbb7ff192d4490e870ec44f86b15ff10a37df25ae80ad1d9fb",
    "docs/renders_0.7.8/05_aprovacao_briefing.png": "06e4e980b7be5b788262049441e3165a73233519a6e0a816103ddaaf9b895988",
    "docs/renders_0.7.8/06_aguardando_resposta.png": "ec76e56095ca5d868701d5ed665bbb924fe7ef374c8c148565006421495293c9",
    "docs/renders_0.7.8/07_concluido_resultado.png": "8f1cb84f96db74c94b36511440bad613ea81df256dfe8cff4c72b24d0ef919c5",
    "docs/renders_0.7.8/08_inicio_historico.png": "171b00f27e6b5547392b7009bbd696b366722ee26f1acd0387bcb87b3581e7d0",
    "docs/renders_0.7.8/09_offline_fonte_130.png": "74986784cbc056c584f0822573fdf839597e7a4bfb1d3d15f3e7a3f893971bab",
    "docs/renders_0.7.9/01_integracoes_inicio.png": "263b7d7d9c3022df4c822885787a0ff695c0ea6533124391ed631a23bcf637b2",
    "docs/renders_0.7.9/02_servidor_verificado_ativo.png": "4851566f58a0ebb82906619e7b27f95785d9682310daf79a33dcb810067ba42b",
    "docs/renders_0.7.9/03_cli_proposta_aguardando.png": "befb9254d86f0bc67b2bc13c1f21a59417b2e72692feecbd292f0cac5e622669",
    "docs/renders_0.7.9/04_editor_etapa_mcp.png": "c604d7598cd3b5a3cab5d21bf99aa00a3371b6d8619a026efca4d78c1fc3a24b",
    "docs/renders_0.7.9/05_aprovacao_ferramenta.png": "249dce849f5e4ae5f9d6d6fc0322edebf6ceb9ac6216358b4f6241efb5af7ed3",
    "docs/renders_0.7.9/06_fluxo_concluido_contagem.png": "8245d2f92eeac1833ba6c505f2083d3d739eec7230800bc703ce510b2613b642",
    "docs/renders_0.7.9/07_integracoes_apos_chamada.png": "50949984ea8ac6870512739db732b2b87376dfb9293df5bf0290fafcdfda5d3f",
    "docs/renders_0.8.0/01_hoje_projeto_aurora.png": "02aee2c6efa84cec9c79f8ca7741bfdeb244ac631d790372e89bcb732dea3889",
    "docs/renders_0.8.0/02_hoje_geral_origens.png": "528774234c329460d444e9408445b937b546a37fab8e98ae3a8373d339f66344",
    "docs/renders_0.8.0/03_hoje_vazio.png": "35f390fb2fe5e2ccd078341fe397f747fcde11c69911e94acec10bfdabc0cb7b",
    "docs/renders_0.8.0/04_hoje_fonte_grande.png": "afc9bb0f4dcf749e3bd4f3cfbf5f66aee1da54d2e8b09fc49aba5a77710d9290",
    "docs/renders_0.8.0/05_chat_onde_parei_aurora.png": "b9df34eeb949acae9ecc3dd63e227b5e611d24fe9736323774340b60438db306",
    "docs/renders_0.8.0/06_chat_proximo_passo_ambiguo.png": "a1c3e26dde9ce424cb8468d3ad7d50dd47d8d72bd441dbaf82c16c5b81c0bbf6",
    "docs/renders_0.8.1/antes_01_mais.png": "e37e8177b4f9eddf5e902060741f08e9f170a848c4da508f77cd3b30a22370c0",
    "docs/renders_0.8.1/antes_02_configuracoes.png": "b30f8324ee5ea5e42d5633b18a077fad55d84758372a79e648b3afd15e2e1e11",
    "docs/renders_0.8.1/antes_03_hoje.png": "d88ec26abc7ba5b09d265894ebc283881e0458154cdaf4778dc8b0672089620f",
    "docs/renders_0.8.1/antes_04_gaveta.png": "11c1eebea195fb49fa9bfc3104b316c4db071aa1fd5d899fd1c6f7a00bc39696",
    "docs/renders_0.8.1/depois_01_mais.png": "96279e1a4ec1a8e0e4f9b936f1b688cfbb4b3478da762b6a7960ec82d2add8c2",
    "docs/renders_0.8.1/depois_02_configuracoes.png": "130b74db10ea7bbba5d3ade1dbbe7b1ce94702b2c3778ba843c3f868193b8260",
    "docs/renders_0.8.1/depois_03_hoje.png": "8c9fa6c015484173cc51f8aef59f38e0d4b7536b1c7e4dbaa3186f4a4490f035",
    "docs/renders_0.8.1/depois_04_hoje_vazio.png": "f6e8bdc8720ba2c27a4121219f29e89fcc2dc58dc89cf9f177cd2347b69e5bf0",
    "docs/renders_0.8.1/depois_05_mais_fonte_150.png": "5bbb9adf4b997bd798291c65a5a98c6d302d8c2a91b17625ad9be8a541eb27c5",
    "docs/renders_0.8.1/depois_06_historico.png": "d6776c6118339a3e936a5603a2a7314f0eaec80e2b61fcbc52c0178c68df8d86",
    "docs/renders_0.8.1/depois_07_revisao_vazia.png": "09af901065a47ea615edff2aa24acc869656fde761ac633ab7dbeae6251d3c5a",
    "docs/renders_0.8.1/depois_08_backup.png": "8473c5092f41042448f577813b8b892de697181891c6c280dab55e0bd559cbff",
    "docs/renders_0.8.1/depois_09_atividade_vazia.png": "585090dda0a8cde51964af03d0d9c4935b9765047e9bafe11de603173ac6fab9",
    "docs/renders_0.8.1/depois_10_hoje_fonte_150.png": "33f07a5d600a080cd06775167e317e2dc2df3e9818faa789d72a0029395399b6",
    "docs/renders_0.8.1/grafo_01_vazio.png": "36a27ca23566be0df779a8296aa8cc539b1e50bc362c2ebbc266bdb4914a8eca",
    "docs/renders_0.8.1/grafo_02_um_no.png": "5259eac58ff928490576270af21e6c33c705890ecc515be61d9e39689f94cded",
    "docs/renders_0.8.1/grafo_03_85_nos_geral.png": "c3f8ccad354b018659d3b06e288b5cf59a0eae0af119ad49644341399fb93968",
    "docs/renders_0.8.1/grafo_04_85_nos_zoom.png": "23360c72bb2551d6281bb956347187e5ce34fa2f7272a0b19dcccdc38a0facb6",
    "docs/renders_0.8.1/grafo_05_85_nos_selecionado.png": "e0c86b8355c29d15aba8f16f8d75ada877dd53577276c3b2fa7448faf69e087f",
    "docs/renders_0.8.1/grafo_06_foco_local.png": "e33aa5d30bbf93c193c1097ec9404193f82d6445adfa620391682ef375cdd978",
    "docs/renders_0.8.1/grafo_07_lista_acessivel.png": "3fe21b832b8772c35b30cff791f111e976186d0f8da6bafeaca24358bc51559e",
    "docs/renders_0.8.1/grafo_08_1000_nos.png": "f6e3fbd6aa7f0674b0445c66ec41f87ba09eaccc1dd02aefaec83a462c7bdc30",
    "docs/renders_0.8.2/082_plano_cartao.png": "347e06ddb5cdafbe117383266602477bc34fcfe206e129a78391062a2f57cb93",
    "docs/renders_0.8.2/082_plano_cartao_fonte_grande.png": "3db9679ebcae34eed31284c43567acd8711a1e8eba9c4608f26092a05ad87fef",
}
BLOCK_DIRS = {
    ".gradle", ".kotlin", ".idea", ".cxx", "build", "assinatura", "signing", "secrets", "node_modules",
}
BLOCK_EXTENSIONS = {
    ".apk", ".aab", ".apks", ".gguf", ".ggml", ".safetensors", ".p12", ".pfx", ".jks",
    ".keystore", ".gpg", ".pgp", ".pem", ".key", ".asc", ".kdbx", ".sqlite", ".sqlite3", ".db",
    ".log", ".zip", ".tar", ".gz", ".7z", ".db-wal", ".db-shm",
}
BLOCK_NAMES = {"local.properties", "keystore.properties", "signing.properties", "google-services.json"}
PATTERNS = (
    ("chave privada", r"-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----"),
    ("credencial GitHub", r"\b(?:gh[pousr]_[a-zA-Z0-9]{30,}|github_pat_[a-zA-Z0-9_]{40,})"),
    ("credencial de API", r"\b(?:AIza[a-zA-Z0-9_-]{35}|sk-(?:or-v1-|ant-api\d+-|proj-)?[a-zA-Z0-9_\-]{20,}|xox[baprs]-[A-Za-z0-9-]{18,})"),
    ("credencial AWS", r"\b(?:AKIA|ASIA)[0-9A-Z]{16}\b"),
    ("JWT", r"\beyJ[a-zA-Z0-9_-]{8,}\.[a-zA-Z0-9_-]{8,}\.[a-zA-Z0-9_-]{12,}\b"),
    ("atribuição sensível", r"(?im)^\s*(?:export\s+)?(?:[A-Z0-9_]*(?:PASSWORD|SECRET|TOKEN|API_KEY))\s*=\s*['\x22][a-zA-Z0-9_+=/.-]{16,}['\x22]"),
)


def git(*args):
    return subprocess.check_output(["git", "-C", str(ROOT), *args])


def files(tracked):
    if tracked:
        for entry in git("ls-files", "--stage", "-z").split(b"\0"):
            if not entry:
                continue
            metadata, path = entry.split(b"\t", 1)
            mode, oid, stage = metadata.decode().split()
            name = path.decode()
            if mode not in {"100644", "100755"} or stage != "0":
                yield name, None
            else:
                yield name, git("cat-file", "blob", oid)
    else:
        for path in sorted(ROOT.rglob("*")):
            relative = path.relative_to(ROOT)
            if ".git" in relative.parts:
                continue
            if path.is_symlink():
                yield relative.as_posix(), None
            elif path.is_file():
                yield relative.as_posix(), path.read_bytes()


def violations(name, data):
    path = PurePosixPath(name.lower())
    stem = path.name
    if (
        set(path.parts[:-1]) & BLOCK_DIRS or (path.suffix in BLOCK_EXTENSIONS and name not in ASSET_ZIPS) or stem in BLOCK_NAMES
        or (stem.startswith(".env") and stem != ".env.example")
        or stem.startswith(("cookies", "sessions", "credentials", "lacreme-laboratorio"))
    ):
        yield "caminho bloqueado"
    if data is None:
        yield "link, submódulo ou entrada Git não resolvida"
        return
    if len(data) > 50 * 1024**2:
        yield "arquivo acima de 50 MiB; revise a estratégia de distribuição"
    if name in DOC_IMAGES:
        if hashlib.sha256(data).hexdigest() != DOC_IMAGES[name]:
            yield "Imagem diferente da entrega verificada"
        return
    if name in ASSET_ZIPS:
        if hashlib.sha256(data).hexdigest() != ASSET_ZIPS[name]:
            yield "ZIP diferente da entrega verificada"
            return
        import io
        import zipfile
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            for item in archive.infolist():
                for problem in violations("inside/" + item.filename, archive.read(item)):
                    yield f"{item.filename}: {problem}"
        return
    if name in BINARIES:
        if hashlib.sha256(data).hexdigest() != BINARIES[name]:
            yield "SHA-256 diferente da base verificada"
        return
    try:
        content = data.decode("utf-8")
    except UnicodeDecodeError:
        yield "binário sem origem e checksum autorizados"
        return
    if "\0" in content:
        yield "binário sem origem e checksum autorizados"
        return
    for label, pattern in PATTERNS:
        for match in re.finditer(pattern, content):
            yield f"possível {label}, linha {content.count(chr(10), 0, match.start()) + 1}"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tracked", action="store_true", help="verifica os blobs preparados no índice Git")
    args = parser.parse_args()
    seen = set()
    issues = []
    for name, data in files(args.tracked):
        seen.add(name)
        issues.extend(f"{name}: {reason}" for reason in violations(name, data))
    issues.extend(f"{name}: arquivo indispensável ausente" for name in sorted((REQUIRED | BINARIES.keys() | ASSET_ZIPS.keys()) - seen))
    if issues:
        print("\n".join(issues), file=sys.stderr)
        return 1
    print(f"{len(seen)} arquivos verificados; Gradle Wrapper e JNI ARM64 conferidos por SHA-256.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
