# Manga Manager para Android (tablet)

App Android com a mesma ideia do Manga Manager 3.0 de PC: biblioteca de obras,
capítulos baixados **dentro do próprio app** (sem Google Drive), leitor imersivo
e checagem de capítulos novos uma vez por semana (e por um botão).

## Como funciona por dentro

- **Interface e Android:** Kotlin + Jetpack Compose. WorkManager cuida da checagem
  semanal e da fila de downloads (continua em segundo plano, com notificação).
- **Extratores:** os mesmos arquivos Python de `app/extractors` do PC entram no APK
  via [Chaquopy](https://chaquo.com/chaquopy/). O build copia `app/extractors`,
  `app/models`, `app/core/{exceptions,security}.py` e `app/infrastructure/filesystem.py`
  automaticamente (tarefa `syncDesktopExtractors`), então corrigir um extrator no PC
  corrige o Android no próximo build.
- `app/src/main/python/mm_bridge.py` troca o cliente aiohttp do PC por um cliente
  que usa o OkHttp do Android, mantendo as mesmas regras: URL pública validada,
  robots.txt respeitado, ritmo por site e limite de tamanho.
- Dados: `files/library.json` (obras, capítulos, progresso), `files/library/<obra>/<capítulo>/0001.jpg`…

## Funções

- Biblioteca em grade com capas, "Continuar lendo" e busca.
- Adicionar obra colando o link ou pelo **Compartilhar → Manga Manager** do navegador.
- Página da obra: baixar um capítulo, os não lidos ou tudo; filtros; marcar lido;
  favoritar; exportar capítulo como PDF; modo de leitura por obra.
- Leitor: fundo preto, páginas centralizadas, controles que somem, retoma a página,
  vertical contínuo (como no PC) ou página a página (direita→esquerda ou esquerda→direita),
  zoom com pinça/duplo toque, toque nas laterais para avançar, lê online se o capítulo
  ainda não foi baixado.
- Novidades: lista de capítulos encontrados, notificação, "Verificar agora".
- Ajustes: checagem semanal, só no Wi-Fi, baixar novos sozinho, backup/restauração da biblioteca.

Ideias inspiradas em apps open source como Mihon (atualizações da biblioteca, fila de
downloads, modos de leitura) e Kotatsu (feed de novidades, leitura offline).

## Gerar o APK

Requisitos: Android SDK (plataforma 35), JDK 17 (o do Android Studio serve) e Python 3.13 no PC.

```powershell
cd android
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew assembleRelease
```

O APK sai em `android/app/build/outputs/apk/release/app-release.apk`.

A assinatura usa `android/app/debug-sign.keystore` (fora do git). **Guarde esse arquivo:**
o tablet só aceita atualizar o app por cima (sem perder os capítulos) se o APK novo
for assinado com a mesma chave. Sem ela, gere uma nova com `keytool` (veja o build) e
reinstale o app, o que apaga os capítulos baixados (faça o backup da biblioteca antes).

## Instalar no tablet

1. Copie o `.apk` para o tablet (cabo USB, Google Drive, e-mail para você mesmo ou Bluetooth).
2. No tablet, abra o arquivo pelo app **Arquivos/Downloads**.
3. O Android vai pedir para permitir "instalar apps desconhecidos" para o app que abriu
   o arquivo: permita e toque em **Instalar**.
4. Na primeira abertura, permita as notificações (é por elas que chega o aviso semanal).

Requer Android 8.0 ou mais novo, processador 64 bits (arm64; quase todos os tablets desde 2019).
