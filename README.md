# Manga Manager para Android

App Android (celular e tablet) para acompanhar, baixar e ler mangás de sites públicos,
com uma comunidade de amigos para compartilhar obras, notas e comentários.

## O que o app faz

- **Biblioteca:** cole o link de uma obra (ou de um capítulo) e o app guarda a lista de capítulos.
  Começa vazia; cada pessoa monta a sua.
- **Downloads:** os capítulos ficam salvos dentro do app, byte a byte como vêm do site, e abrem sem internet.
  A fila continua em segundo plano.
- **Capítulos novos:** checagem automática semanal (com notificação) e manual pelo botão de atualizar.
- **Leitor:** vertical contínuo ou por páginas, na resolução original. Um toque mostra os controles
  (capítulo anterior, lista de capítulos, próximo, print para o WhatsApp); dois toques rolam a página;
  pinça para zoom. No fim do capítulo: nota e comentários do grupo.
- **Leitura online:** sites que bloqueiam download automático continuam legíveis no leitor do app.
- **Comunidade (Firebase, plano grátis):** login com Google, grupo por código de convite e abas
  Início, Membros, Ranking e Meu perfil. Compartilhar obras com amigos escolhidos, notas de 1 a 5,
  1 estrela por capítulo lido e notificações com controle (comentário abre direto no capítulo).
- **Atualização remota:** o app procura versões novas no GitHub Releases e instala por cima,
  sem perder a biblioteca.

Nenhuma página de mangá passa pelo servidor: a comunidade só troca nome, link, capa, capítulo,
notas e comentários.

## Sites suportados

| Site | Download | Leitura online |
|---|---|---|
| MangaDex (`mangadex.org/title/...`) | sim | sim |
| FlorManga (`flormanga.com`) | sim | sim |
| MangaLivre (`mangalivre.net`, `.com`, `.blog`, `.to`) | sim | sim |
| Boruto Explorer (`leitor.borutoexplorer.com.br`) | não (verificação anti-robô do site) | sim |
| Outros sites WordPress "Madara" (`/manga/nome-da-obra/`) | geralmente | geralmente |

O app respeita o `robots.txt`, baixa com intervalo entre pedidos e **não contorna** bloqueios
ou verificações anti-robô. Use apenas conteúdo que você pode acessar.

## Instalar (amigos)

1. Baixe o `.apk` da [última versão](../../releases) (ou receba pelo WhatsApp como documento).
2. Abra o arquivo e permita "instalar apps desconhecidos" quando o Android pedir.
3. Na aba **Amigos**, entre com o Google e digite o código do grupo.

As próximas versões chegam pelo próprio app (aviso ao abrir ou **Ajustes > Procurar atualização**).

## Publicar uma versão nova

Na pasta do projeto, dê dois cliques em `publicar-versao.bat`. Ele pergunta o número da versão e
o que mudou, gera o APK assinado, salva no Git e publica a release `android-vX.Y.Z` no GitHub
(precisa do GitHub CLI com login: `gh auth login --web`).

Para testar no emulador antes: `testar-app.bat` instala o APK mais novo de `dist/` no AVD `MM_Tablet`.

## Configuração que não vai para o Git

- `android/app/google-services.json`: baixado do console do Firebase (projeto da comunidade).
  Sem ele o app compila, mas a aba Amigos fica desligada.
- `android/app/debug-sign.keystore`: a chave que assina o APK (cópia em `dist/android-assinatura`).
  **Guarde bem:** sem a mesma chave, os aparelhos recusam as atualizações.
- Regras do Firestore: `android/firestore.rules`. Depois de mudar, cole no console do Firebase
  (Firestore Database > Regras) e publique.

## Estrutura

```
android/            app Android (Kotlin + Jetpack Compose)
  app/src/main/java/.../data   biblioteca, downloads, comunidade, atualização
  app/src/main/java/.../ui     telas (biblioteca, obra, leitor, amigos, ajustes)
  app/src/main/python          ponte para os extratores (Chaquopy)
  firestore.rules              regras de segurança da comunidade
app/                extratores de sites em Python, usados pelo Android (e pelo antigo app de PC)
tests/              testes dos extratores e do núcleo (pytest)
tools/              scripts de apoio (versão do APK)
docs/app-pc/        documentação do antigo app de Windows, guardada como histórico
```

## Desenvolvimento

- Android: Android Studio ou `android\gradlew.bat :app:assembleRelease` (JDK 17, SDK 35).
- Extratores: `python -m venv venv`, `venv\Scripts\pip install -r requirements-dev.txt`,
  `venv\Scripts\python -m pytest -q tests`.

O histórico de mudanças está em [CHANGELOG.md](CHANGELOG.md).
