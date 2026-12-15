# Android 1.0 (3.0.0-android) — 10/12/2026 — App para tablet

- Novo app Android em `android/`: biblioteca, capítulos salvos dentro do app, leitor imersivo
  (vertical ou página a página, retoma a página), fila de downloads em segundo plano,
  checagem semanal de capítulos novos com notificação e botão "Verificar agora".
- Reaproveita os extratores Python do PC (MangaLivre, FlorManga, MangaDex, HTML) via Chaquopy.
- Extras: compartilhar link do navegador para o app, exportar capítulo em PDF, backup da biblioteca.
- `app/core/security.py` não exige mais aiohttp só para importar `validate_url`.

# 3.0.0 — 09/12/2026 — Novo visual, leitor imersivo e Drive sem configuração

- Interface redesenhada: 4 seções (Biblioteca, Downloads, Google Drive, Ajustes), campo de link sempre visível no topo,
  progresso do download na barra lateral e tema escuro/claro com destaque vermelhão.
- Biblioteca com "Continuar lendo", estante de capas com barra de leitura e selo de capítulos para baixar,
  página da obra com capa, filtros (não lidos, com PDF, não baixados) e "Baixar o que falta".
- Leitor no estilo MangaPlus: páginas centralizadas em fundo preto, controles que somem sozinhos,
  barra de páginas, larguras de leitura, atalhos (setas, espaço, N/P, F11) e aviso ao retomar de onde parou.
- Google Drive sem API: copia os PDFs para a pasta do app oficial Google Drive para computador (detectada
  automaticamente), uma subpasta por obra, sem OAuth, sem Google Cloud e sem login que expira.
- Correção: PDFs já existentes sem recibo no catálogo eram recusados ("PDF existente sem confirmação de
  integridade"). Agora são reconhecidos quando batem com as imagens, ou guardados como ".anterior" e refeitos.

# 2.5.0 — 19/11/2026 — Google Drive integrado

- Conexão OAuth Desktop com PKCE e retorno local; credenciais protegidas com DPAPI.
- Seleção de pasta existente por link ou navegação nativa, por obra ou coleção.
- Prévia compacta e envio apenas dos PDFs ausentes, comparando tamanho e MD5.
- Preserva PDFs diferentes, pastas existentes e arquivos somente na nuvem.
- Upload em blocos, retomada após interrupção e envio automático opcional.
- Operações em segundo plano, cancelamento e mensagens sem poluir a lista de downloads.
- Requer credencial OAuth Desktop do usuário; conta real ainda não autorizada nesta entrega.

# 2.4.0 — 12/11/2026 — Biblioteca, leitura e downloads paralelos

- Dois capítulos simultâneos por padrão, de 1 a 3 configuráveis; PDF continua serializado.
- Agendador consulta apenas tarefas enfileiradas e reduz a espera entre capítulos.
- Biblioteca de capas, lista completa de capítulos, busca, importação e renomeação persistente.
- Marcação em massa, selo verde e progresso de leitura com retomada dentro da página.
- Leitor Qt PDF nativo com rolagem contínua, zoom, tela cheia, pesquisa e capítulos adjacentes.
- Reciclagem do cache de renderização e liberação do leitor ao fechar.
- Capas pequenas locais; primeira página do PDF como fallback de capa indisponível.
- Arquivos de páginas removidos após PDF validado; falhas preservam cache de retomada.
- Downloads sem concluídos, sem tentativas repetidas e com falhas antigas resumidas.
- Barras de rolagem mais largas e visíveis; leitura persistida em schema SQLite 2.

# 2.3.0 — 12/11/2026 — Memória, lotes e fila leve

- Gerador PDF incremental: uma imagem por vez, compressão em faixas, originais preservados.
- JPEG embutido sem recodificação; rotação EXIF, transparência e perfis ICC suportados.
- Integridade por leitura em blocos; deixa de carregar PDFs inteiros na RAM.
- Pular PDFs com recibo válido e estatísticas de arquivo inalteradas.
- Lotes de URLs deduplicados, preferência PT-BR, cancelamento e relatório de erros.
- Busca na fila; ações em lote respeitam as linhas filtradas.
- Uma instância por diretório de dados, evitando várias janelas do mesmo aplicativo.
- Inclui todas as correções de desempenho abaixo. Referências em REFERENCIAS.md.

# 2.2.1 — 12/11/2026 — Desempenho e travamentos

- Consultas periódicas da fila feitas em segundo plano, sem esperar o banco na interface.
- Eventos de progresso agrupados; no máximo uma leitura periódica pendente.
- Removida a recriação de controles por capítulo: porcentagens leves e itens reaproveitados.
- Telas inalteradas não são reconstruídas; seleção e posição de rolagem preservadas.
- Cadastro por link protegido contra cliques repetidos, com consulta de registros no worker.
- Comandos da fila em lote e fora da interface; uma notificação por operação.
- Correção de títulos na inicialização trabalha em segundo plano e grava apenas mudanças.
- Agendador evita consultar e ordenar a fila inteira enquanto um capítulo está ativo.
- Testes de fila com 1.000 capítulos e de interface durante bloqueio do banco/cadastro por link.

# 2.2.0 — Interface e pastas mais limpas

- Visual renovado com navegação lateral, cartões, barras de progresso e temas claro/escuro.
- Um catálogo SQLite oculto por obra substitui JSONs de capítulos e recibos dos PDFs.
- Migração verificada dos arquivos antigos; preserva arquivos inválidos ou desconhecidos.
- Execução de um capítulo por vez em ordem natural, ignorando prioridades antigas.
- Downloads com Pausar, Retomar e Tentar novamente; sem seleção, atua nos elegíveis.
- Cancelar/remover disponíveis no botão direito; opções técnicas recolhidas.
- Corrigida a montagem de botões utilitários; recuperação antecede início da fila.
- PDFs automáticos, relatórios finais e limpeza da fila preservados.

# 2.1.1 — Relatórios e fila limpa

- Ao finalizar os downloads de uma obra, grava TXT/JSON e mostra o resultado.
- Tarefas concluídas/canceladas saem da fila depois de salvar o relatório.
- Falhas ficam visíveis para repetir; tarefas pausadas impedem conclusão prematura.
- Histórico persistido separadamente, sem apagar PDFs, imagens ou capítulos.
- Botão Abrir relatórios de downloads; aviso não bloqueia o restante da fila.

# 2.1.0 — 10/10/2026

- PDF automático depois do download; conclusão depende do PDF validado.
- Biblioteca e Detalhes removidos; Downloads com quatro colunas essenciais.
- Correção de nomes MangaLivre e nome da obra editável antes de baixar.
- Recuperação de pastas movidas e conversão offline de imagens completas.
- Normalização sem perda para formatos incompatíveis; páginas longas com limites PDF.
- Recibos de integridade evitam reconversão e protegem PDFs existentes.
- Tentativas limitadas para bloqueio temporário de arquivos pelo Windows.

# Changelog

## Android 1.4.0 (3.4.0-android) — 10/12/2026

- Sincronização entre aparelhos da mesma conta Google: obras, lista de capítulos, capítulos lidos, onde parou e estrelas (users/{uid}/library no Firestore). Capítulos baixados continuam só no aparelho.
- Conflitos: aparelho sem mudanças recebe o estado da nuvem; se os dois mudaram, junta (lido em qualquer um conta como lido, vale o progresso mais recente).
- Obra removida num aparelho sai dos outros (a não ser que tenha capítulos baixados lá).
- mangalivre.to e listagem genérica: capítulos de outras obras da barra lateral não entram mais; limite por página 60 MB.

## Android 1.3.0 (3.3.0-android) — 10/12/2026

- Comunidade reorganizada em abas: Início (obras compartilhadas com você, comentários e conquistas), Membros, Ranking (geral e 7 dias) e Meu perfil.
- Perfil de cada pessoa: foto, estrelas, posição no ranking, o que está lendo e a biblioteca com capas; qualquer obra pode ser adicionada com um toque.
- Compartilhar obra com amigos escolhidos (ou todos); só quem recebe é avisado.
- Leitura de capítulo e notas não geram mais aviso nem notificação.
- Notificação de comentário abre direto no capítulo comentado (adiciona a obra se preciso).
- Leitor decodifica as páginas na resolução original (zoom mais nítido); PDF exportado não reduz mais páginas normais.

## Android 1.2.1 (3.2.1-android) — 10/12/2026

- Corrige a leitura dos amigos que não aparecia: cada membro é lido pelo próprio perfil e a leitura é publicada ao abrir o app e sempre que a biblioteca muda.
- Botão de compartilhar obra com o grupo no topo da tela da obra.
- Aba Avisos na comunidade: leu capítulos (somados em 6 h), deu estrelas, adicionou obra, recomendou, comentou, terminou a obra e marcos de estrelas. Obras de avisos podem ser adicionadas com um toque.
- Notificações do grupo numa notificação só, no máximo de hora em hora, com escolha entre tudo, só o importante ou nenhuma; contador na aba Amigos.
- Regras do Firestore com a coleção de avisos (é preciso publicar de novo no console).

## Android 1.2.0 (3.2.0-android) — 10/12/2026

- Atualização remota: ao abrir (no máximo a cada 12 h) ou em Ajustes > Procurar atualização, o app consulta o GitHub Releases (tag `android-vX.Y.Z`), baixa o APK novo e abre o instalador do Android, que instala por cima sem perder a biblioteca.
- `publicar-versao.bat` gera o APK, sobe a versão e publica a release com um clique.

## Android 1.1.0 (3.1.0-android) — 10/12/2026

- Comunidade (Firebase, plano grátis): aba Amigos com login Google, grupo por código de convite, o que cada um está lendo e onde parou, estrelas (1 por capítulo lido) e opção de esconder a própria leitura.
- Recomendar obra para o grupo: o amigo vê a capa e adiciona à biblioteca com um toque.
- Notas de 1 a 5 para obras e capítulos, com a média do grupo.
- Fim do capítulo com anterior, próximo, lista de capítulos, nota e comentários do grupo.
- Botão de print no leitor: manda a página atual com obra, capítulo e página para o WhatsApp.
- Regras de segurança em `android/firestore.rules`. Nenhuma página de mangá é enviada ao servidor.

## Android 1.0.3 (3.0.3-android) — 10/12/2026

- Obras de sites que bloqueiam o download voltam a ser lidas online no leitor do próprio app (toque, setas, lista de capítulos, zoom). A página do site fica como plano B, no botão de globo do leitor.

## Android 1.0.2 (3.0.2-android) — 10/12/2026

- Obras de sites com verificação anti-robô ficam marcadas como "só leitura online": a página da obra explica o motivo, esconde os botões de baixar e oferece "Tentar baixar de novo".
- Leitura online pelo próprio site dentro do app (navegador embutido), com capítulo anterior, lista de capítulos, próximo e progresso marcado. O app não contorna a proteção do site.
- `testar-app.bat`: liga o emulador, instala o APK mais novo de `dist` e abre o app.

## Android 1.0.1 (3.0.1-android) — 10/12/2026

- Leitor: um toque mostra os controles suavemente (capítulo anterior, lista de capítulos, próximo); só dois toques rolam ou viram a página.
- Leitor: lista de todos os capítulos da obra, aberta no capítulo atual, com marcação de lidos e baixados.
- Leitor vertical: zoom de pinça (até 3x), arrastar para os lados com zoom e botão para tirar o zoom.
- Downloads: quando o site responde com verificação anti-robô (ex.: HTTP 403 do leitor.borutoexplorer.com.br), o erro diz isso com clareza. O app não contorna esse bloqueio.

## 2.0.2 — 2026-10-10

* Adaptador FlorManga: título pelo caminho de navegação da obra e capítulo direto isolado.
* Lista da obra usa links/seletores Madara; nunca percorre o botão de próximo capítulo.
* robots.txt indisponível com 4xx segue RFC 9309; 429, erros de servidor/rede,
  regras Disallow e acesso negado às imagens continuam respeitados.
* Verificação real: obra com 158 capítulos e capítulo 1 com 8 imagens e PDF de 8 páginas.

## 2.0.1 — 2026-10-10

* Exportação PDF/CBZ de todos os selecionados em uma ação e pasta única.
* Botão PDF de todos os baixados da obra, progresso e relatório de falhas.
* Lotes continuam após falhas e preservam arquivos existentes.
* Remoção do leitor interno e da coluna de posição de leitura.
* Extração prioriza título da obra e corrige nomes de site já salvos sem mover downloads.
* MangaDex pela API pública, listagem paginada, filtro de idiomas e créditos de grupos.
* Cache por identidade de página MangaDex, preservado quando o servidor temporário muda.

## 2.0.0 — 2026-10-10
* Auditoria e snapshots preservados; wrappers para as entradas originais.
* Migração CustomTkinter para PySide6 com oito telas e workers/sinais.
* Biblioteca SQLite, preferências, recuperação de tarefas e histórico de erros.
* Extratores modulares, domínios exatos, paginação, lazy loading, srcset e JSON-LD.
* Transporte com DNS/redirect protegidos, robots.txt, limites, retries e Retry-After.
* Fila com prioridade, pausa, retomada, cancelamento e reparação por página.
* Imagens originais e manifestos com hash; sem apagar PDF por tamanho.
* Leitor local, posição salva, exportação CBZ e PDF explícita.
* Importação legada não destrutiva, favoritos, tags, pesquisa, filtros e backup.
* Testes isolados e scripts para gerar/verificar executável Windows portátil.
* Chromium opcional na instalação Python, com HTTP intermediado e bloqueio de rede
  privada inclusive em requisições iniciadas por JavaScript.

Limites e evidências efetivos estão em VALIDACAO.md e RELATORIO_FINAL.md.
