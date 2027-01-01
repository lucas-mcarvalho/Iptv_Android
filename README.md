# StreamHub IPTV — Android TV e celular

Apps Android do StreamHub IPTV que funcionam **sozinhos**, sem servidor nem PC ligado: o aparelho baixa as listas M3U, organiza o catálogo num banco local (SQLite) e toca os vídeos com o player nativo (Media3/ExoPlayer).

- `tv/` — app para **Android TV / Google TV** (abas no alto, navegação pelo controle remoto, aparece no menu de apps da TV).
- `mobile/` — app para **celular** (barra inferior, toque).
- `core/` — tudo o que os dois compartilham: leitura das listas, catálogo, TMDB, salvos, continuar assistindo, telas e player.

## O que tem

- Filmes, séries (temporadas e episódios) e canais ao vivo separados automaticamente, com filtro por grupo.
- **Início** com o que está no ar, **Guia** em grade de horários e **Canais** numerados, com as qualidades do mesmo canal reunidas em um só.
- **Na TV**, início em mosaico e canais em três colunas: categorias, lista e o canal em foco tocando ao lado.
- **Guia de programação** no formato XMLTV (`.xml` ou `.xml.gz`), com lembrete dos programas que você escolher.
- **Busca** em canais, programas, filmes e séries.
- **Personalização**: tema de fundo (Escuro, Preto, Preto AMOLED, Claro ou Automático), cor de destaque, tamanho da legenda e, na TV, cartazes por linha e relógio.
- **Atualização pelo próprio app**: quando sai uma release nova neste repositório, o app avisa, baixa e instala.
- **Uma função para cada lista**: cada lista pode ser usada só para canais, só para filmes e séries, só para séries ou para tudo (o resto da lista é ignorado na carga, que fica mais rápida).
- **Detalhes** de filmes e séries: sinopse, gêneros, duração, nota, direção/criação e elenco pelo [TMDB](https://www.themoviedb.org) (em português).
- **Versões e qualidade**: versões do mesmo título (ex.: `4K [HDR]`, `[L]` legendado, `[DUB]`) aparecem juntas; a resolução, o codec e as faixas de áudio/legenda são lidos do próprio arquivo.
- **Player** com escolha de faixa de áudio e de legenda embutida, próximo episódio automático e troca de canal (cima e baixo, CH+/CH− ou digitando o número). Ao vivo, a seta esquerda abre a lista de canais.
- **Canais ao vivo no formato mais rápido**: começa pelo TS da lista e, se ele demorar mais de 4 s, falhar ou travar, passa para o HLS; o app lembra qual funciona melhor em cada servidor.
- **Qualidade e áudio** do que está tocando aparecem no topo do player.
- **Continuar assistindo** (filmes e séries) e **Salvos**, guardados no aparelho.
- **Perfil**: atualizar/remover listas, escolher o que usar de cada lista, **adicionar nova lista**, chave do TMDB e limpar o histórico.

> Use apenas listas que você tem direito de assistir.

## Listas que vêm no APK

As listas embutidas ficam em `lists.properties` (fora do git). Copie o exemplo e preencha:

```bash
cp lists.properties.example lists.properties
```

```properties
# content: all (tudo), live (só canais), vod (filmes e séries) ou series (só séries)
list.1.name=Filmes e séries
list.1.url=http://...
list.1.content=vod
list.2.name=Canais ao vivo
list.2.url=http://...
list.2.content=live
# opcional: chave do TMDB (v3) ou token de leitura (v4)
tmdb.key=
# opcional: guia de programação (XMLTV)
epg.url=
```

Para um APK com outras listas (por exemplo, o do celular), crie outro arquivo `lists.<nome>.properties` e aponte para ele:

```bash
./gradlew -Plistas=lists.celular.properties :mobile:assembleRelease
```

Na primeira abertura o app baixa e organiza as listas (uma lista de ~300 mil itens levou menos de 20 segundos no emulador; numa TV mais simples, alguns minutos). Depois ele abre direto e atualiza as listas em segundo plano uma vez por dia.

## Gerar os APKs

Precisa do Android SDK (plataforma 35) e de um JDK 17+.

```bash
./gradlew :tv:assembleRelease :mobile:assembleRelease
```

Saem em `tv/build/outputs/apk/release/` e `mobile/build/outputs/apk/release/` (assinados com a chave de debug — para instalar direto, não para a Play Store).

## Publicar uma versão

1. Aumente `versionCode` e `versionName` em `tv/build.gradle.kts` e `mobile/build.gradle.kts`.
2. Rode `./release.sh`: gera os dois APKs **sem** o conteúdo dos `lists*.properties` e confere que nada dele ficou dentro.
3. Rode `./release.sh --publicar`: cria a release `vX.Y` com os APKs.

Para o app reconhecer a atualização, a tag precisa ser `vX.Y`, os arquivos `StreamHubIPTV-TV-X.Y.apk` e `StreamHubIPTV-Celular-X.Y.apk`, e a chave de assinatura a mesma da versão instalada. As listas de quem já usa o app são mantidas.

## Instalar

**Android TV** (pela rede, com o `adb`):

1. Na TV: Configurações → Sistema → Sobre → clique 7 vezes em "Build" para liberar as opções do desenvolvedor; depois ative **Depuração USB/ADB pela rede**.
2. No PC: `adb connect IP-DA-TV:5555` (aceite o pedido que aparece na TV) e `adb install StreamHubIPTV-TV.apk`.

Também dá para copiar o APK num pendrive e instalar com um gerenciador de arquivos na TV.

**Celular**: copie o APK para o celular e abra (permita "instalar apps desconhecidos" quando pedir).

## Testes

```bash
./gradlew :core:testDebugUnitTest
```

Cobrem a separação em filmes/séries/canais, a leitura de episódios (S01E02, T1E2, 1x02), as marcas de versão (`[L]`, `[DUB]`, `4K`, `[DV][HDR]`…) a leitura da lista M3U, os canais e suas qualidades, o guia XMLTV e a escolha da atualização.

## Limitações

- Formatos como áudio AC3/DTS e vídeo HEVC dependem do decodificador do aparelho (a maioria das TVs Android tem; alguns celulares não).
- Legendas externas (`.srt` do aparelho) ainda não são carregadas pelo app; as faixas embutidas no vídeo funcionam.
