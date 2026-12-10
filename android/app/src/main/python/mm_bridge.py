"""Ponte entre o app Android (Kotlin) e os extratores do Manga Manager desktop.

Os extratores em ``app/extractors`` são copiados sem alterações para dentro do
APK durante o build. Este módulo só troca o cliente HTTP (aiohttp no desktop)
por um cliente urllib síncrono com as mesmas regras: URL pública validada,
robots.txt respeitado, intervalo educado por domínio e limites de tamanho.
Todas as funções públicas devolvem JSON (str) para o Kotlin.
"""
import asyncio
import http.client
import ipaddress
import json
import socket
import ssl
import time
import urllib.error
import urllib.request
from urllib.parse import urljoin, urlsplit
from urllib.robotparser import RobotFileParser

from app.core.exceptions import DownloadError, MangaError, SecurityError
from app.core.security import validate_url
from app.extractors.registry import Registry

USER_AGENT = "MangaManager/3.0 Android (biblioteca pessoal autorizada)"
MAX_HTML = 8 * 1024 ** 2
API_HOST = "api.mangadex.org"


try:  # Dentro do APK (Chaquopy): OkHttp do app, com o TLS e certificados do Android.
    from java import jclass
    _java_http = jclass("com.denisallvz.mangamanager.data.HttpBridge")
except Exception:  # No PC/testes: urllib.
    _java_http = None


class Settings:
    timeout = 30
    retries = 3
    per_domain = 2
    max_listing_pages = 60
    max_html_mb = 8
    max_image_mb = 25


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def _context():
    try:
        import certifi  # opcional
        return ssl.create_default_context(cafile=certifi.where())
    except Exception:
        return ssl.create_default_context()


class UrllibClient:
    """Mesma interface usada pelos extratores: text(), api_json(), register_api_images()."""

    def __init__(self):
        self.settings = Settings()
        self.robots = {}
        self.last_access = {}
        self.api_images = set()
        self.opener = urllib.request.build_opener(
            _NoRedirect, urllib.request.HTTPSHandler(context=_context()))

    # -- rede -----------------------------------------------------------
    @staticmethod
    def _check_host(host):
        try:
            records = socket.getaddrinfo(host, None, type=socket.SOCK_STREAM)
        except OSError as exc:
            raise DownloadError("Sem conexão ou endereço da fonte não encontrado.") from exc
        for record in records:
            if not ipaddress.ip_address(record[4][0].split("%")[0]).is_global:
                raise SecurityError("A fonte resolveu para um endereço local ou privado.")

    def _pace(self, host, delay):
        if delay:
            wait = self.last_access.get(host, 0) + delay - time.monotonic()
            if wait > 0:
                time.sleep(min(wait, 30))
        self.last_access[host] = time.monotonic()

    def _robots_delay(self, url):
        parts = urlsplit(url)
        origin = f"{parts.scheme}://{parts.netloc}"
        if origin not in self.robots:
            try:
                data, _ = self._request(origin + "/robots.txt", MAX_HTML, robots=False)
            except DownloadError as exc:
                if exc.status is None or not 400 <= exc.status < 500 or exc.status == 429:
                    raise DownloadError("Não foi possível consultar as permissões em robots.txt.", exc.status) from exc
                self.robots[origin] = None
            else:
                robot = RobotFileParser()
                robot.parse(data.decode("utf-8", errors="replace").splitlines())
                self.robots[origin] = robot
        robot = self.robots[origin]
        if not robot:
            return 0
        if not robot.can_fetch("MangaManager", url):
            raise SecurityError("A fonte não permite este acesso em robots.txt.")
        return robot.crawl_delay("MangaManager") or robot.crawl_delay("*") or 0

    def _request(self, url, limit, robots=True, referer=""):
        current = validate_url(url)
        for _ in range(6):
            host = urlsplit(current).hostname
            delay = self._robots_delay(current) if robots else 0
            if host == API_HOST:
                delay = max(delay, .25)
            self._check_host(host)
            status = None
            for attempt in range(1, self.settings.retries + 1):
                self._pace(host, delay)
                headers = {"User-Agent": USER_AGENT, "Accept-Language": "pt-BR,pt;q=0.9,en;q=0.6"}
                if referer:
                    headers["Referer"] = referer
                try:
                    status, mime, location, data = self._fetch(current, headers, limit)
                except (OSError, http.client.HTTPException) as exc:
                    # Inclui SSLError, conexão resetada e respostas cortadas (redes móveis/Wi-Fi instável).
                    if attempt == self.settings.retries:
                        raise DownloadError("Conexão interrompida ou tempo esgotado; tente novamente.", status) from exc
                    time.sleep(1.5 * attempt)
                    continue
                if status in (301, 302, 303, 307, 308):
                    current = validate_url(urljoin(current, location))
                    break
                if status in (429, 500, 502, 503, 504) and attempt < self.settings.retries:
                    time.sleep(min(30, 2 ** attempt))
                    continue
                if status != 200:
                    raise DownloadError("Acesso negado ou recurso indisponível; confira o link.", status)
                if data is None or len(data) > limit:
                    raise DownloadError("Recurso excede o limite de tamanho.")
                return data, mime
            else:
                raise DownloadError("Tentativas esgotadas.", status)
        raise DownloadError("Excesso de redirecionamentos.")

    def _fetch(self, url, headers, limit):
        """(status, content-type, location, corpo). No Android usa a pilha HTTP/TLS do sistema."""
        if _java_http is not None:
            result = _java_http.fetch(url, headers.get("Referer", ""), int(limit))
            if result.error:
                raise ConnectionError(str(result.error))
            body = bytes(result.body) if result.body is not None else None
            return int(result.status), str(result.contentType).split(";")[0].lower(), str(result.location), body
        try:
            with self.opener.open(urllib.request.Request(url, headers=headers), timeout=self.settings.timeout) as response:
                size = response.headers.get("Content-Length")
                if size and size.isdigit() and int(size) > limit:
                    return response.status, "", "", None
                return (response.status, (response.headers.get("Content-Type") or "").split(";")[0].lower(),
                        "", response.read(limit + 1))
        except urllib.error.HTTPError as exc:
            return exc.code, "", exc.headers.get("Location", ""), b""

    # -- interface dos extratores ---------------------------------------
    async def text(self, url):
        data, mime = self._request(url, MAX_HTML)
        if mime not in ("text/html", "application/xhtml+xml", "text/plain", ""):
            raise DownloadError("O link não retornou uma página HTML.")
        return data.decode("utf-8", errors="replace")

    async def api_json(self, url):
        url = validate_url(url)
        if urlsplit(url).netloc != API_HOST:
            raise SecurityError("Endpoint de API não autorizado.")
        data, _ = self._request(url, MAX_HTML, robots=False)
        result = json.loads(data)
        if not isinstance(result, dict):
            raise DownloadError("Resposta de API inválida.")
        return result

    def register_api_images(self, urls):
        self.api_images.update(validate_url(u) for u in urls)

    def image_allowed(self, url):
        """Imagens de HTML seguem o robots.txt do host da imagem, como no desktop."""
        url = validate_url(url)
        if url not in self.api_images:
            self._robots_delay(url)


_client = None


def _registry():
    global _client
    if _client is None:
        _client = UrllibClient()
    return Registry(_client)


def _run(coro):
    return asyncio.run(coro)


def _ok(data):
    return json.dumps({"ok": True, "data": data}, ensure_ascii=False)


def _fail(exc):
    message = str(exc) if isinstance(exc, MangaError) else f"Falha inesperada: {type(exc).__name__}: {exc}"
    return json.dumps({"ok": False, "error": message}, ensure_ascii=False)


def _chapters(items):
    return [{"title": c.title, "url": c.url} for c in items]


def manga_info(url):
    """Obra + capítulos a partir do link de uma obra (ou de um capítulo)."""
    try:
        registry = _registry()
        extractor = registry.select(url)
        manga = _run(extractor.get_manga_info(url))
        return _ok({"title": manga.title, "url": manga.url, "description": manga.description,
                    "cover": manga.cover, "source": getattr(extractor, "name", ""),
                    "chapters": _chapters(manga.chapters)})
    except Exception as exc:  # noqa: BLE001 - devolvido ao Kotlin como mensagem
        return _fail(exc)


def chapter_list(url):
    """Só a lista de capítulos (usada na checagem semanal)."""
    try:
        extractor = _registry().select(url)
        return _ok(_chapters(_run(extractor.get_chapters(url))))
    except Exception as exc:  # noqa: BLE001
        return _fail(exc)


def chapter_pages(url):
    """URLs das páginas de um capítulo; o Kotlin baixa as imagens."""
    try:
        extractor = _registry().select(url)
        pages = _run(extractor.get_chapter_pages(url))
        checked = set()
        for page in pages.urls:
            host = urlsplit(page).netloc
            if host not in checked:
                _client.image_allowed(page)
                checked.add(host)
        return _ok({"urls": list(pages.urls), "referer": url})
    except Exception as exc:  # noqa: BLE001
        return _fail(exc)
