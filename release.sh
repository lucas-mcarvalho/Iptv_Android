#!/usr/bin/env bash
# Gera os APKs para uma release no GitHub, sem listas, guia nem chaves pessoais, e mostra o comando para publicar.
#   ./release.sh              gera e confere (não publica nada)
#   ./release.sh --publicar   depois de conferir, cria a release com os dois APKs (precisa do gh autenticado)
set -euo pipefail
cd "$(dirname "$0")"

repo=$(sed -n 's/.*"UPDATE_REPO", "\\"\(.*\)\\"".*/\1/p' core/build.gradle.kts)
v=$(sed -n 's/.*versionName = "\(.*\)"/\1/p' tv/build.gradle.kts)
[ "$v" = "$(sed -n 's/.*versionName = "\(.*\)"/\1/p' mobile/build.gradle.kts)" ] || { echo "tv e mobile estão com versões diferentes"; exit 1; }

# a chave precisa ser sempre a mesma, senão o Android recusa a atualização
export ANDROID_USER_HOME="$HOME/.android"
./gradlew --no-daemon -Ppublica :tv:assembleRelease :mobile:assembleRelease

out=dist/release; mkdir -p "$out"
cp tv/build/outputs/apk/release/tv-release.apk "$out/StreamHubIPTV-TV-$v.apk"
cp mobile/build/outputs/apk/release/mobile-release.apk "$out/StreamHubIPTV-Celular-$v.apk"

# nada dos arquivos de listas (lists*.properties) pode ter ido para dentro do APK
if compgen -G "lists*.properties" > /dev/null; then
  python3 - "$out"/*-"$v".apk <<'P'
import glob, sys, zipfile
secrets = [l.split('=', 1)[1].strip() for f in glob.glob('lists*.properties') for l in open(f, encoding='utf-8') if '=' in l and not l.lstrip().startswith('#') and l.split('=', 1)[0].strip().endswith(('.url', '.key'))]
for apk in sys.argv[1:]:
    with zipfile.ZipFile(apk) as z:
        data = b''.join(z.read(n) for n in z.namelist() if n.endswith(('.dex', '.arsc', '.xml')) or n.startswith('assets/'))
    if any(s and s.encode() in data for s in secrets):
        sys.exit(f'{apk}: tem endereço ou chave pessoal dentro. Não publique.')
print('Conferido: nenhuma lista, guia ou chave pessoal nos APKs.')
P
fi

if [ "${1:-}" = "--publicar" ]; then
  gh release create "v$v" --target develop "$out/StreamHubIPTV-TV-$v.apk" "$out/StreamHubIPTV-Celular-$v.apk" --repo "$repo" --title "v$v" --generate-notes
else
  echo "Pronto em $out. Para publicar: ./release.sh --publicar"
fi
