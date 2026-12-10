import asyncio
import json
import platform
import sys
from dataclasses import asdict
from pathlib import Path

from PySide6.QtCore import Qt, QTimer, QSize, QUrl, Signal, QItemSelectionModel
from PySide6.QtGui import QDesktopServices, QPixmap, QIcon, QColor
from PySide6.QtWidgets import (QMainWindow, QWidget, QVBoxLayout, QHBoxLayout, QListWidget,
    QListWidgetItem, QStackedWidget, QLabel, QLineEdit, QPushButton, QTableWidget,
    QTableWidgetItem, QHeaderView, QAbstractItemView, QProgressBar, QTextEdit,
    QFileDialog, QMessageBox, QComboBox, QSpinBox, QFormLayout, QCheckBox, QStyle, QScrollArea, QFrame, QMenu)

from app import __version__
from app.core.config import Settings
from app.core.exceptions import ExtractionError
from app.core.security import safe_url
from app.extractors.registry import Registry
from app.infrastructure.filesystem import atomic_json, atomic_bytes
from app.infrastructure.http_client import HttpClient
from app.infrastructure.database import timestamp
from app.services.download_manager import DownloadManager
from app.services.recovery import recover_downloads
from app.services.download_reports import DownloadReports
from app.services.integrity import inspect_image
from app.services.library import Library
from app.ui.workers import Job, QueueWorker
from app.ui.icons import icon
from app.ui.theme import stylesheet


STATUS = {"queued": "Na fila", "running": "Baixando", "paused": "Pausado", "cancelled": "Cancelado",
          "failed": "Falhou", "complete": "Concluído", "pending": "Pendente", "downloading": "Baixando",
          "downloaded": "Páginas locais íntegras", "verified": "Verificado pela fonte",
          "unverifiable": "Completude não comprovada", "incomplete": "Incompleto", "legacy": "PDF legado"}


PAGE_LIBRARY, PAGE_ADD, PAGE_DOWNLOADS, PAGE_DRIVE, PAGE_SETTINGS = range(5)
NAV_ITEMS = [("Biblioteca", "book"), ("Downloads", "download"), ("Google Drive", "cloud"), ("Ajustes", "settings")]
NAV_TO_PAGE = [PAGE_LIBRARY, PAGE_DOWNLOADS, PAGE_DRIVE, PAGE_SETTINGS]
PAGE_TO_NAV = {page: row for row, page in enumerate(NAV_TO_PAGE)}


class Navigation(QWidget):
    """Sidebar buttons with a small row-based API (currentRow/setCurrentRow) and count badges."""
    currentRowChanged = Signal(int)

    def __init__(self):
        super().__init__()
        self.layout_ = QVBoxLayout(self)
        self.layout_.setContentsMargins(0, 0, 0, 0)
        self.layout_.setSpacing(2)
        self.items, self.glyphs, self.badges = [], [], {}
        self.row = -1

    def add(self, text, glyph):
        button = QPushButton(text)
        button.setObjectName("nav")
        button.setCheckable(True)
        button.setIcon(icon(glyph))
        button.setIconSize(QSize(20, 20))
        button.setCursor(Qt.CursorShape.PointingHandCursor)
        row = len(self.items)
        button.clicked.connect(lambda checked=False, value=row: self.setCurrentRow(value))
        self.items.append(button)
        self.glyphs.append(glyph)
        self.layout_.addWidget(button)

    def badge(self, row):
        label = QLabel("", self.items[row])
        label.setObjectName("navBadge")
        label.setAlignment(Qt.AlignmentFlag.AlignCenter)
        label.hide()
        self.badges[row] = label
        return label

    def set_badge(self, row, count):
        label = self.badges.get(row)
        if label is None:
            return
        label.setText(str(count) if count < 1000 else "999+")
        label.setVisible(count > 0)
        label.adjustSize()
        label.setFixedHeight(18)
        label.setMinimumWidth(18)
        button = self.items[row]
        label.move(button.width() - label.width() - 10, (button.height() - 18) // 2)

    def resizeEvent(self, event):
        super().resizeEvent(event)
        for row, label in self.badges.items():
            button = self.items[row]
            label.move(button.width() - label.width() - 10, (button.height() - 18) // 2)

    def recolor(self, normal, active):
        self.colors = (normal, active)
        for row, button in enumerate(self.items):
            button.setIcon(icon(self.glyphs[row], active if row == self.row else normal))

    def count(self):
        return len(self.items)

    def item(self, row):
        return self.items[row]

    def currentRow(self):
        return self.row

    def setCurrentRow(self, row):
        for index, button in enumerate(self.items):
            button.setChecked(index == row)
        changed = row != self.row
        self.row = row
        if hasattr(self, "colors"):
            self.recolor(*self.colors)
        if changed or row >= 0:
            if not self.signalsBlocked():
                self.currentRowChanged.emit(row)


def table(headers):
    widget = QTableWidget(0, len(headers))
    widget.setHorizontalHeaderLabels(headers)
    widget.setSelectionBehavior(QAbstractItemView.SelectionBehavior.SelectRows)
    widget.setEditTriggers(QAbstractItemView.EditTrigger.NoEditTriggers)
    widget.horizontalHeader().setSectionResizeMode(QHeaderView.ResizeMode.Stretch)
    widget.verticalHeader().hide()
    widget.setShowGrid(False)
    widget.setVerticalScrollMode(QAbstractItemView.ScrollMode.ScrollPerPixel)
    widget.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOn)
    widget.setFocusPolicy(Qt.FocusPolicy.NoFocus)
    return widget


def fill(widget, rows):
    widget.setUpdatesEnabled(False)
    try:
        widget.setRowCount(len(rows))
        for r, row in enumerate(rows):
            for c, value in enumerate(row):
                text = str(value)
                item = widget.item(r, c)
                if item is None:
                    widget.setItem(r, c, QTableWidgetItem(text))
                elif item.text() != text:
                    item.setText(text)
    finally:
        widget.setUpdatesEnabled(True)


class MainWindow(QMainWindow):

    def __init__(self, db, settings: Settings, data_root: Path, start_queue: bool = True):
        super().__init__()
        self.db, self.settings, self.data_root = db, settings, data_root
        self.library = Library(db, Path(settings.library), settings.chapter_pattern)
        self.refresh_busy = False
        self.closing = False
        self.last_queue_snapshot = None
        self.session_started = timestamp()
        self.failed_tasks = []
        self.jobs = []
        self.reports = DownloadReports(db, data_root / 'logs' / 'downloads')
        self.finish_enabled, self.completion_busy = False, False
        self.completion_notices = []
        self.preview = None
        self.preview_chapters = []
        self.selected_manga = None
        self.task_rows, self.chapter_rows, self.manga_rows, self.diagnostic_rows = [], [], [], []
        self.setWindowTitle("Manga Manager")
        self.resize(1280, 840)
        self.setMinimumSize(960, 650)
        asset_root = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parents[2]))
        self.setWindowIcon(QIcon(str(asset_root / "assets" / "app.ico")))
        shell = QWidget()
        shell.setObjectName("main")
        self.setCentralWidget(shell)
        root = QHBoxLayout(shell)
        root.setContentsMargins(0, 0, 0, 0)
        root.setSpacing(0)
        root.addWidget(self.sidebar_ui())
        right = QVBoxLayout()
        right.setContentsMargins(0, 0, 0, 0)
        right.setSpacing(0)
        right.addWidget(self.topbar_ui())
        self.stack = QStackedWidget()
        right.addWidget(self.stack, 1)
        root.addLayout(right, 1)
        self.library_ui()
        self.add_ui()
        self.queue_ui()
        from app.ui.drive_controller import DriveController
        self.drive = DriveController(self)
        self.stack.addWidget(self.drive.panel)
        self.settings_ui()
        self.books.sendToDrive.connect(lambda mid: (self.drive.send_work(mid), self.show_page(PAGE_DRIVE)))
        self.nav.currentRowChanged.connect(self.navigate)
        self.show_page(PAGE_LIBRARY)
        self.manager = DownloadManager(db, settings)
        self.worker = QueueWorker(self.manager, self)
        self.worker.error.connect(self.error)
        # Network/page events can arrive much faster than the screen needs to paint.
        self.refresh_timer = QTimer(self)
        self.refresh_timer.setSingleShot(True)
        self.refresh_timer.setInterval(200)
        self.refresh_timer.timeout.connect(self.request_refresh)
        self.worker.changed.connect(self.schedule_refresh)
        if start_queue:
            def recover():
                self.library.repair_site_titles()
                result = recover_downloads(self.library, Path(self.settings.library))
                if not self.settings.keep_images:
                    from app.services.cleanup import cleanup_library
                    cleanup_library(self.db)
                return result
            self.job(recover, self.recovery_finished,
                     cleanup=self.start_downloads)
        self.timer = QTimer(self)
        self.timer.timeout.connect(self.request_refresh)
        self.timer.start(1000)
        self.apply_theme()
        if start_queue:
            self.request_refresh()
        else:
            self.refresh_queue()

    def show_page(self, index):
        self.stack.setCurrentIndex(index)
        row = PAGE_TO_NAV.get(index, -1)
        self.nav.blockSignals(True)
        self.nav.setCurrentRow(row)
        self.nav.blockSignals(False)

    def navigate(self, row):
        index = NAV_TO_PAGE[row]
        if index == PAGE_LIBRARY:
            self.books.stack.setCurrentIndex(0)
        self.stack.setCurrentIndex(index)
        page = self.stack.widget(index)
        if page and hasattr(page, 'verticalScrollBar'):
            QTimer.singleShot(0, lambda: page.verticalScrollBar().setValue(0))

    def page(self, title, subtitle, scroll=True):
        page = QWidget()
        page.setObjectName("pageBody")
        layout = QVBoxLayout(page)
        layout.setContentsMargins(28, 22, 28, 22)
        layout.setSpacing(14)
        heading = QLabel(title)
        heading.setObjectName("heading")
        layout.addWidget(heading)
        if subtitle:
            caption = QLabel(subtitle)
            caption.setWordWrap(True)
            caption.setObjectName("caption")
            layout.addWidget(caption)
        if scroll:
            container = QScrollArea()
            container.setWidgetResizable(True)
            container.setFrameShape(QFrame.Shape.NoFrame)
            container.setWidget(page)
            container.setObjectName("page")
            self.stack.addWidget(container)
        else:
            page.setObjectName("page")
            self.stack.addWidget(page)
        return layout

    def library_ui(self):
        from app.ui.books import Books
        from app.services.reading import Reading
        self.reading = Reading(self.db)
        self.books = Books()
        self.stack.addWidget(self.books)
        self.reader = None
        self.pending_read = {}
        self.latest_read = {}
        self.read_busy = False
        self.covers_busy = False
        import threading
        self.covers_cancelled = threading.Event()
        self.read_timer = QTimer(self)
        self.read_timer.setSingleShot(True)
        self.read_timer.setInterval(300)
        self.read_timer.timeout.connect(self.persist_reading)
        self.books.openWork.connect(self.open_work)
        self.books.openChapter.connect(self.open_reader)
        self.books.resumeWork.connect(self.resume_work)
        self.books.markChapters.connect(self.mark_read)
        self.books.renameWork.connect(self.rename_work)
        self.books.downloadChapters.connect(self.download_from_books)
        self.books.refreshCovers.connect(self.update_covers)
        self.books.chooseCover.connect(self.choose_cover)
        self.books.importFolder.connect(self.import_folder)
        self.books.checkUpdates.connect(self.update_all)
        self.books.openFolder.connect(self.open_work_folder)

    def choose_cover(self, mid):
        path, _ = QFileDialog.getOpenFileName(self, 'Capa da obra', '', 'Imagens (*.jpg *.jpeg *.png *.webp)')
        if path:
            from app.services.covers import save_cover
            self.job(lambda: save_cover(self.db, mid, Path(path).read_bytes(), self.data_root), lambda _: self.request_refresh())

    def open_work(self, mid):
        self.requested_work = mid
        def show(chapters):
            if self.requested_work == mid:
                self.books.show_work(mid, chapters)
                self.show_page(PAGE_LIBRARY)
        self.job(lambda: self.reading.chapters(mid), show)

    def mark_read(self, ids, read):
        if ids:
            for cid in ids:
                self.latest_read.pop(cid, None)
                self.pending_read.pop(cid, None)
            if self.reader and self.reader.chapter and self.reader.chapter['id'] in ids:
                self.reader.finished = read
            updated = timestamp()
            self.job(lambda: self.reading.mark(ids, read, updated), lambda _: self.refresh_books())

    def refresh_books(self):
        self.request_refresh()
        if self.books.mid:
            self.open_work(self.books.mid)

    def rename_work(self, mid, name):
        self.job(lambda: self.reading.rename(mid, name), lambda _: self.refresh_books())

    def download_from_books(self, ids):
        if ids:
            self.job(lambda: self.library.enqueue(ids, skip_complete=True),
                     lambda _: (self.request_refresh(), self.show_page(PAGE_DOWNLOADS)))

    def update_covers(self):
        if self.covers_busy:
            return
        from app.services.covers import refresh_covers
        self.covers_busy = True
        self.covers_cancelled.clear()
        def done(report):
            self.request_refresh()
            self.statusBar().showMessage(f"{report['saved']} capas atualizadas · {len(report['failed'])} indisponíveis.", 10000)
        self.job(lambda: asyncio.run(refresh_covers(self.db, self.data_root, self.settings, self.covers_cancelled)), done,
                 lambda: setattr(self, 'covers_busy', False))

    def resume_work(self, mid):
        def done(chapter):
            if chapter:
                self.display_reader(chapter)
            else:
                self.open_work(mid)
                self.statusBar().showMessage('Baixe um capítulo para começar a ler.', 10000)
        self.job(lambda: self.reading.resume(mid), done)

    def open_reader(self, cid):
        def load():
            rows = self.db.query('SELECT * FROM chapters WHERE id=?', (cid,))
            return dict(rows[0], pdf=str(self.reading.pdf(rows[0]))) if rows else None
        self.job(load, self.display_reader)

    def display_reader(self, chapter):
        if not chapter or not Path(chapter['pdf']).is_file():
            self.statusBar().showMessage('Este capítulo ainda não tem PDF. Selecione-o e clique em Baixar selecionados.', 15000)
            return
        if self.reader is None:
            from app.ui.reader import Reader
            self.reader = Reader(self)
            self.reader.progress.connect(self.queue_read_progress)
            self.reader.failure.connect(self.error)
            self.reader.moveChapter.connect(self.move_reader)
            self.reader.closed.connect(lambda: setattr(self, 'reader', None))
        saved = self.latest_read.get(chapter['id'])
        if saved:
            chapter = dict(chapter, read_page=saved['page'], read_total=saved['total'], read_x=saved['x'],
                           read_y=saved['y'], read_zoom=saved['zoom'], read_scroll=saved['scroll'], is_read=chapter['is_read'] or saved['finished'])
        manga = next((m for m in self.books.mangas if m['id'] == chapter.get('manga_id')), None)
        chapter = dict(chapter, manga_title=manga['title'] if manga else '')
        self.reader.open_chapter(chapter)

    def move_reader(self, delta):
        if not self.reader or not self.reader.chapter:
            return
        chapter = self.reader.chapter
        def adjacent():
            chapters = self.reading.chapters(chapter['manga_id'])
            position = next(i for i, c in enumerate(chapters) if c['id'] == chapter['id']) + delta
            return chapters[position] if 0 <= position < len(chapters) else None
        def done(target):
            if target and Path(target['pdf']).is_file():
                self.display_reader(target)
            elif target and self.reader:
                self.reader.show_toast(f"{target['title']} ainda não foi baixado.", 3000)
            elif self.reader:
                self.reader.show_toast('Você chegou ao fim da lista de capítulos.' if delta > 0 else 'Este é o primeiro capítulo.', 3000)
        self.job(adjacent, done)

    def queue_read_progress(self, progress):
        progress = dict(progress, updated=timestamp())
        self.latest_read[progress['cid']] = progress
        self.pending_read[progress['cid']] = progress
        self.read_timer.start()

    def persist_reading(self):
        if self.read_busy or not self.pending_read:
            return
        progress = list(self.pending_read.values())
        self.pending_read.clear()
        self.read_busy = True
        def save():
            for position in progress:
                self.reading.progress(**position)
        def done(_):
            self.request_refresh()
            if self.books.mid and (self.reader is None or not self.reader.isVisible()):
                self.open_work(self.books.mid)
        def finished():
            self.read_busy = False
            if self.pending_read:
                self.read_timer.start()
        self.job(save, done, finished)

    def buttons(self, layout, actions, primary=()):
        row = QHBoxLayout()
        row.setSpacing(8)
        for label, function in actions:
            button = QPushButton(label)
            button.clicked.connect(function)
            if label in primary:
                button.setObjectName("primary")
            row.addWidget(button)
        row.addStretch()
        layout.addLayout(row)
        return row

    def error(self, message):
        self.statusBar().showMessage(message, 15000)
        QMessageBox.warning(self, "Não foi possível concluir", message)

    def job(self, function, result, cleanup=None):
        job = Job(function, self)
        self.jobs.append(job)
        job.result.connect(result)
        job.error.connect(self.error)
        if cleanup:
            job.finished.connect(cleanup)
        job.finished.connect(lambda: self.jobs.remove(job))
        job.finished.connect(job.deleteLater)
        job.start()
        return job

    def add_ui(self):
        layout = self.page("Adicionar obra", "Confira a obra, escolha os capítulos e o app gera um PDF para cada um.", scroll=False)
        self.batch_panel = QFrame()
        self.batch_panel.setObjectName("card")
        batch_layout = QVBoxLayout(self.batch_panel)
        batch_layout.setContentsMargins(18, 14, 18, 14)
        title = QLabel("Vários links de uma vez")
        title.setObjectName("sectionTitle")
        batch_layout.addWidget(title)
        self.batch_urls = QTextEdit()
        self.batch_urls.setMaximumHeight(100)
        self.batch_urls.setPlaceholderText('Um link por linha. Prioriza português e pula capítulos que já têm PDF.')
        batch_layout.addWidget(self.batch_urls)
        import threading
        self.batch_cancelled = threading.Event()
        row = QHBoxLayout()
        self.batch_button = QPushButton('Baixar todos os links')
        self.batch_button.setObjectName('primary')
        self.batch_button.clicked.connect(self.download_links)
        row.addWidget(self.batch_button)
        self.batch_cancel = QPushButton('Parar')
        self.batch_cancel.setEnabled(False)
        self.batch_cancel.clicked.connect(self.batch_cancelled.set)
        row.addWidget(self.batch_cancel)
        row.addStretch()
        close = QPushButton('Fechar')
        close.setObjectName('ghost')
        close.clicked.connect(self.batch_panel.hide)
        row.addWidget(close)
        batch_layout.addLayout(row)
        self.batch_panel.hide()
        layout.addWidget(self.batch_panel)
        self.add_empty = QLabel("Cole o link de uma obra no campo lá em cima e clique em Analisar.\n"
                                "Também dá para colar o link de um capítulo só.")
        self.add_empty.setObjectName("caption")
        self.add_empty.setAlignment(Qt.AlignmentFlag.AlignCenter)
        layout.addWidget(self.add_empty, 1)
        self.add_body = QWidget()
        body = QVBoxLayout(self.add_body)
        body.setContentsMargins(0, 0, 0, 0)
        body.setSpacing(12)
        header = QHBoxLayout()
        header.setSpacing(20)
        self.preview_cover = QLabel("Capa")
        self.preview_cover.setObjectName("cover")
        self.preview_cover.setFixedSize(120, 172)
        self.preview_cover.setAlignment(Qt.AlignmentFlag.AlignCenter)
        header.addWidget(self.preview_cover, alignment=Qt.AlignmentFlag.AlignTop)
        info = QVBoxLayout()
        info.setSpacing(8)
        name_label = QLabel("Nome da obra")
        name_label.setObjectName("faint")
        info.addWidget(name_label)
        self.work_name = QLineEdit()
        self.work_name.setPlaceholderText("Nome da obra (você pode corrigir antes de baixar)")
        self.work_name.setStyleSheet("font-size: 18px; font-weight: 700;")
        info.addWidget(self.work_name)
        self.preview_meta = QLabel()
        self.preview_meta.setObjectName("accentText")
        info.addWidget(self.preview_meta)
        self.preview_text = QLabel("Sua prévia aparecerá aqui.")
        self.preview_text.setObjectName("caption")
        self.preview_text.setTextFormat(Qt.TextFormat.PlainText)
        self.preview_text.setWordWrap(True)
        self.preview_text.setMaximumHeight(80)
        info.addWidget(self.preview_text)
        info.addStretch()
        header.addLayout(info, 1)
        body.addLayout(header)
        toolbar = QHBoxLayout()
        toolbar.setSpacing(8)
        self.chapter_language = QComboBox()
        self.chapter_language.addItem("Todos os idiomas", "")
        self.chapter_language.currentIndexChanged.connect(self.filter_preview_chapters)
        self.chapter_language.hide()
        toolbar.addWidget(self.chapter_language)
        for title, state in (("Marcar todos", Qt.CheckState.Checked), ("Desmarcar todos", Qt.CheckState.Unchecked)):
            button = QPushButton(title)
            button.clicked.connect(lambda checked=False, value=state: self.select_all(value))
            toolbar.addWidget(button)
        self.range = QLineEdit()
        self.range.setPlaceholderText("Intervalo: 1-20, 35, 50-60")
        self.range.returnPressed.connect(self.select_range)
        toolbar.addWidget(self.range, 1)
        button = QPushButton("Aplicar intervalo")
        button.clicked.connect(self.select_range)
        toolbar.addWidget(button)
        body.addLayout(toolbar)
        self.chapter_selection = QListWidget()
        self.chapter_selection.itemChanged.connect(lambda _: self.update_selection_count())
        body.addWidget(self.chapter_selection, 1)
        footer = QHBoxLayout()
        self.skip_existing = QCheckBox('Pular capítulos que já têm PDF')
        self.skip_existing.setChecked(True)
        footer.addWidget(self.skip_existing)
        footer.addStretch()
        self.confirm_button = QPushButton("Baixar e gerar PDFs")
        self.confirm_button.setObjectName("primary")
        self.confirm_button.setMinimumWidth(220)
        self.confirm_button.clicked.connect(lambda: self.confirm_preview(True))
        footer.addWidget(self.confirm_button)
        body.addLayout(footer)
        self.add_body.hide()
        layout.addWidget(self.add_body, 1)

    def analyze(self):
        if not self.analyze_button.isEnabled():
            return
        url = self.url.text().strip()
        if not url:
            return
        self.analyze_button.setEnabled(False)
        self.analyze_button.setText("Analisando…")
        self.statusBar().showMessage("Consultando metadados e páginas de listagem…")
        def analyze_work():
            try:
                result = asyncio.run(self.fetch(url))
                old = self.db.query('''SELECT c.title,c.url,c.status FROM chapters c
                    JOIN mangas m ON c.manga_id=m.id WHERE m.url=?''', (result[0].url,))
                return (*result, old)
            except Exception as exc:
                from app.core.security import scrub
                self.db.execute('''INSERT INTO errors(url,category,message,attempts,created,action)
                    VALUES(?,?,?,?,?,?)''', (safe_url(url), 'AnalysisError', scrub(str(exc)), 1, timestamp(),
                    'Confira URL, permissão e adaptador da fonte.'))
                raise
        self.job(analyze_work, self.show_preview, self.analysis_finished)

    def download_links(self):
        if not self.batch_button.isEnabled():
            return
        text = self.batch_urls.toPlainText().strip()
        if not text:
            self.statusBar().showMessage('Cole os links, um por linha.', 5000)
            return
        from app.services.batch import add_links
        self.batch_button.setEnabled(False)
        self.batch_cancelled.clear()
        self.batch_cancel.setEnabled(True)
        self.batch_button.setText('Preparando a lista…')
        def done(results):
            self.request_refresh()
            self.show_page(PAGE_DOWNLOADS)
            self.statusBar().showMessage(f"{sum('error' not in r for r in results)} obras processadas · "
                f"{sum(r.get('skipped', 0) for r in results)} PDFs já prontos · "
                f"{sum('error' in r for r in results)} falhas. Relatório em logs.", 30000)
        def work():
            results = asyncio.run(add_links(text, self.library, self.fetch, self.batch_cancelled))
            atomic_json(self.data_root / 'logs' / 'ultimo-lote-de-links.json', results)
            return results
        def finished():
            self.batch_button.setEnabled(True)
            self.batch_cancel.setEnabled(False)
            self.batch_button.setText('Baixar lista de links')
        self.job(work, done, finished)

    def analysis_finished(self):
        self.analyze_button.setEnabled(True)
        self.analyze_button.setText("Analisar URL")

    def show_preview(self, result):
        manga, cover, adapter = result[:3]
        self.preview = (manga, cover)
        old = result[3] if len(result) > 3 else self.db.query("SELECT c.title,c.url,c.status FROM chapters c JOIN mangas m ON c.manga_id=m.id WHERE m.url=?", (manga.url,))
        self.preview_states = {c['url']: c['status'] for c in old}
        incoming = {c.url: c.title for c in manga.chapters}
        absent = sum(c["url"] not in incoming for c in old)
        changed = sum(c["url"] in incoming and incoming[c["url"]] != c["title"] for c in old)
        ready = sum(state in ("verified", "downloaded", "legacy") for state in self.preview_states.values())
        self.work_name.setText(manga.title)
        self.preview_meta.setText(f"{len(manga.chapters)} capítulos  ·  fonte: {adapter}" + (f"  ·  {ready} já baixados" if ready else ""))
        notes = []
        if old and (changed or absent):
            notes.append(f"{changed} títulos alterados · {absent} capítulos antigos fora da listagem (preservados).")
        if manga.description:
            notes.append(manga.description[:300])
        if not manga.listing_complete:
            notes.append("Listagem lida pelo HTML do site; capítulos ocultos podem não aparecer.")
        self.preview_text.setText("\n".join(notes))
        self.preview_cover.clear()
        self.preview_cover.setText("Sem capa")
        if cover:
            pixmap = QPixmap()
            pixmap.loadFromData(cover)
            self.preview_cover.setPixmap(pixmap.scaled(120, 172, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation))
        self.chapter_language.blockSignals(True)
        self.chapter_language.clear()
        self.chapter_language.addItem("Todos os idiomas", "")
        languages = sorted({c.language for c in manga.chapters if c.language})
        for language in languages:
            self.chapter_language.addItem(f"Idioma: {language.upper()}", language)
        self.chapter_language.setVisible(bool(languages))
        preferred = next((lang for lang in ("pt-br", "pt", "en") if lang in languages), "")
        self.chapter_language.setCurrentIndex(max(0, self.chapter_language.findData(preferred)))
        self.chapter_language.blockSignals(False)
        self.filter_preview_chapters()
        self.add_empty.hide()
        self.add_body.show()
        self.show_page(PAGE_ADD)
        self.statusBar().showMessage("Prévia pronta. Escolha os capítulos e clique em Baixar.", 15000)

    def filter_preview_chapters(self, *args):
        if not self.preview:
            return
        manga = self.preview[0]
        language = self.chapter_language.currentData()
        self.preview_chapters = [c for c in manga.chapters if not language or c.language == language]
        self.chapter_selection.blockSignals(True)
        self.chapter_selection.clear()
        existing = self.preview_states
        for position, chapter in enumerate(self.preview_chapters, 1):
            state = existing.get(chapter.url, "pending")
            label = "já baixado" if state in ("verified", "downloaded", "legacy") else ("" if state == "pending" else STATUS.get(state, state))
            item = QListWidgetItem(f"{position:>4}.   {chapter.title}" + (f"   ·   {label}" if label else ""))
            item.setFlags(item.flags() | Qt.ItemFlag.ItemIsUserCheckable)
            item.setCheckState(Qt.CheckState.Unchecked if state in ("verified", "downloaded") else Qt.CheckState.Checked)
            if label == "já baixado":
                item.setForeground(QColor('#3ccf91'))
            self.chapter_selection.addItem(item)
        self.chapter_selection.blockSignals(False)
        self.update_selection_count()

    def select_all(self, state):
        self.chapter_selection.blockSignals(True)
        for i in range(self.chapter_selection.count()):
            self.chapter_selection.item(i).setCheckState(state)
        self.chapter_selection.blockSignals(False)
        self.update_selection_count()

    def select_range(self):
        try:
            indexes = set()
            for part in self.range.text().split(","):
                bounds = [int(p.strip()) for p in part.split("-")]
                first, last = bounds if len(bounds) == 2 else (bounds[0], bounds[0])
                if not 1 <= first <= last <= self.chapter_selection.count():
                    raise ValueError
                indexes.update(range(first-1, last))
            self.select_all(Qt.CheckState.Unchecked)
            for index in indexes:
                self.chapter_selection.item(index).setCheckState(Qt.CheckState.Checked)
        except ValueError:
            self.error("Use posições válidas, por exemplo 1-20, 35. A posição é a ordem exibida, não a numeração da fonte.")

    def confirm_preview(self, enqueue):
        if getattr(self, 'persist_busy', False):
            return
        if not self.preview:
            self.error("Analise uma URL antes de confirmar.")
            return
        manga, cover = self.preview
        from dataclasses import replace
        name = self.work_name.text().strip()
        if not name:
            self.error("Informe o nome da obra antes de baixar.")
            return
        manga = replace(manga, title=name)
        # Capture selections on GUI thread before worker access.
        from app.infrastructure.filesystem import identity
        selected = [identity(c.url) for i, c in enumerate(self.preview_chapters) if self.chapter_selection.item(i).checkState() == Qt.CheckState.Checked]
        skip_existing = self.skip_existing.isChecked()
        def persist():
            mid, new = self.library.add(manga)
            if cover:
                folder = Path(self.db.query("SELECT folder FROM mangas WHERE id=?", (mid,))[0]["folder"])
                from app.services.covers import save_cover
                save_cover(self.db, mid, cover, self.data_root)
            if enqueue:
                self.library.enqueue(selected, skip_complete=skip_existing)
            return mid, len(new)
        def complete(result):
            self.request_refresh()
            self.statusBar().showMessage(f"Obra salva · {result[1]} capítulos novos.", 15000)
            self.show_page(PAGE_DOWNLOADS)
        self.persist_busy = True
        self.statusBar().showMessage('Preparando os capítulos para download…')
        def finished():
            self.persist_busy = False
        self.job(persist, complete, finished)

    def queue_ui(self):
        layout = self.page('Downloads', '', scroll=False)
        hero = QFrame()
        hero.setObjectName('card')
        content = QVBoxLayout(hero)
        content.setContentsMargins(20, 16, 20, 16)
        content.setSpacing(8)
        self.queue_hint = QLabel('Nenhum download em andamento.')
        self.queue_hint.setObjectName('sectionTitle')
        self.queue_hint.setWordWrap(True)
        content.addWidget(self.queue_hint)
        self.queue_detail = QLabel('')
        self.queue_detail.setObjectName('caption')
        content.addWidget(self.queue_detail)
        self.queue_progress = QProgressBar()
        self.queue_progress.setTextVisible(False)
        content.addWidget(self.queue_progress)
        layout.addWidget(hero)
        row = QHBoxLayout()
        row.setSpacing(8)
        self.queue_buttons = {}
        for label, action in [('Pausar', 'pause'), ('Retomar', 'resume'), ('Tentar de novo', 'retry')]:
            button = QPushButton(label)
            button.setToolTip('Aplica aos capítulos selecionados. Sem seleção, aplica à fila inteira.')
            button.clicked.connect(lambda checked=False, value=action: self.queue_action(value))
            self.queue_buttons[action] = button
            row.addWidget(button)
        self.queue_search = QLineEdit()
        self.queue_search.setPlaceholderText('Filtrar por obra, capítulo ou erro…')
        self.queue_search.setClearButtonEnabled(True)
        self.queue_search.textChanged.connect(self.filter_queue)
        row.addWidget(self.queue_search, 1)
        for label, callback in [('Abrir PDFs', self.open_output), ('Relatórios', self.open_download_reports)]:
            button = QPushButton(label)
            button.setObjectName('ghost')
            button.clicked.connect(callback)
            row.addWidget(button)
        layout.addLayout(row)
        self.queue_table = table(['Obra / capítulo', 'Status', 'Progresso', 'Erro'])
        header = self.queue_table.horizontalHeader()
        header.setSectionResizeMode(0, QHeaderView.ResizeMode.Stretch)
        header.setSectionResizeMode(1, QHeaderView.ResizeMode.ResizeToContents)
        header.setSectionResizeMode(2, QHeaderView.ResizeMode.ResizeToContents)
        header.setSectionResizeMode(3, QHeaderView.ResizeMode.Stretch)
        self.queue_table.verticalHeader().setDefaultSectionSize(54)
        self.queue_table.setSelectionMode(QAbstractItemView.SelectionMode.ExtendedSelection)
        self.queue_table.itemDoubleClicked.connect(self.show_task_error)
        self.queue_table.setContextMenuPolicy(Qt.ContextMenuPolicy.CustomContextMenu)
        self.queue_table.customContextMenuRequested.connect(self.queue_menu)
        self.queue_table.itemSelectionChanged.connect(self.update_queue_buttons)
        layout.addWidget(self.queue_table, 1)
        self.empty_queue = QLabel('Tudo em dia.\n\nCole o link de uma obra lá em cima para baixar mais capítulos.')
        self.empty_queue.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.empty_queue.setWordWrap(True)
        self.empty_queue.setObjectName('caption')
        layout.addWidget(self.empty_queue, 1)
        hint = QLabel('Clique duas vezes numa falha para ver detalhes · botão direito cancela ou remove da lista.')
        hint.setObjectName('faint')
        hint.setWordWrap(True)
        layout.addWidget(hint)

    def update_queue_buttons(self):
        if not hasattr(self, 'queue_buttons'):
            return
        selected = {i.row() for i in self.queue_table.selectionModel().selectedRows()}
        candidates = [t for i, t in enumerate(self.task_rows) if not self.queue_table.isRowHidden(i) and (not selected or i in selected)]
        states = {'pause': ('queued', 'running'), 'resume': ('paused',), 'retry': ('failed', 'cancelled')}
        for action, button in self.queue_buttons.items():
            eligible = self.retry_candidates() if action == 'retry' and not selected else candidates
            button.setEnabled(any(t['status'] in states[action] for t in eligible))

    def retry_candidates(self):
        text = self.queue_search.text().strip().casefold()
        return [t for t in self.failed_tasks if text in f"{t['manga']} {t['chapter']} {t['error']} falhou".casefold()]

    def queue_menu(self, point):
        item = self.queue_table.itemAt(point)
        if not item:
            return
        self.queue_table.selectRow(item.row())
        menu = QMenu(self)
        for label, command in [('Cancelar capítulo', 'cancel'), ('Remover da lista', 'remove')]:
            action = menu.addAction(label)
            action.triggered.connect(lambda checked=False, value=command: self.queue_action(value))
        self.queue_contextmenu = menu
        menu.popup(self.queue_table.viewport().mapToGlobal(point))

    def filter_queue(self):
        text = self.queue_search.text().strip().casefold()
        self.queue_table.selectionModel().blockSignals(True)
        for row, task in enumerate(self.task_rows):
            match = text in f"{task['manga']} {task['chapter']} {STATUS.get(task['status'], task['status'])} {task['error']}".casefold()
            self.queue_table.setRowHidden(row, not match)
            if not match:
                for column in range(self.queue_table.columnCount()):
                    self.queue_table.item(row, column).setSelected(False)
        self.queue_table.selectionModel().blockSignals(False)
        self.update_queue_buttons()

    def open_download_reports(self):
        self.reports.destination.mkdir(parents=True, exist_ok=True)
        QDesktopServices.openUrl(QUrl.fromLocalFile(str(self.reports.destination.resolve())))

    def enable_completion(self):
        self.finish_enabled = True
        self.request_refresh()

    def start_downloads(self):
        self.enable_completion()
        self.worker.start()
        self.update_covers()

    def completion_finished(self, reports):
        if not reports:
            return
        self.request_refresh()
        if self.settings.drive_auto:
            QTimer.singleShot(1500, self.drive.auto_sync)
        message = '\n'.join(f"{r['work']}: {r['completed']} capítulos concluídos" +
                            (f", {r['failed']} falhas para repetir" if r['failed'] else '') +
                            (f", {r['cancelled']} cancelados" if r['cancelled'] else '') +
                            (f", {r['missing_pdf']} registros anteriores sem PDF localizado" if r['missing_pdf'] else '') for r in reports)
        success = all(not r['failed'] and not r['cancelled'] and not r['missing_pdf'] for r in reports)
        box = QMessageBox(self)
        box.setWindowTitle('Downloads concluídos' if success else 'Downloads finalizados com pendências')
        box.setIcon(QMessageBox.Icon.Information if success else QMessageBox.Icon.Warning)
        box.setText(('Todos os capítulos destas obras foram finalizados!\n\n' if success else '') + message +
                    '\n\nRelatório salvo. As tarefas finalizadas foram removidas da lista.')
        box.setDetailedText('\n'.join(r['file'] for r in reports))
        show = box.addButton('Ver relatório', QMessageBox.ButtonRole.ActionRole)
        box.addButton(QMessageBox.StandardButton.Ok)
        box.buttonClicked.connect(lambda button: QDesktopServices.openUrl(QUrl.fromLocalFile(reports[-1]['file'])) if button is show else None)
        self.completion_notices.append(box)
        box.finished.connect(lambda _: self.completion_notices.remove(box))
        box.open()
        self.statusBar().showMessage(message + ' · Relatório salvo em logs/downloads', 30000)

    def queue_action(self, action):
        indexes = {index.row() for index in self.queue_table.selectionModel().selectedRows()}
        states = {'pause': ('queued', 'running'), 'resume': ('paused',), 'retry': ('failed','cancelled'),
                  'cancel': ('queued','running','paused','failed'), 'remove': tuple(STATUS)}
        candidates = [task for i, task in enumerate(self.task_rows) if not self.queue_table.isRowHidden(i) and (not indexes or i in indexes)]
        if action == 'retry' and not indexes:
            candidates = self.retry_candidates()
        ids = [task['id'] for task in candidates if task['status'] in states[action]]
        def complete(count):
            self.statusBar().showMessage(f'{count} capítulos atualizados.', 5000)
            self.request_refresh()
        self.job(lambda: self.manager.commands(ids, action), complete)

    def resume_all(self):
        for task in self.db.tasks():
            if task["status"] == "paused":
                self.manager.command(task["id"], "resume")

    def show_task_error(self, item):
        row = item.row()
        if row >= len(self.task_rows):
            return
        task = self.task_rows[row]
        errors = self.db.query("SELECT * FROM errors WHERE task_id=? ORDER BY id DESC LIMIT 1", (task["id"],))
        if errors:
            error = errors[0]
            QMessageBox.information(self, "Detalhes da falha", f"Obra: {task['manga']}\nCapítulo: {task['chapter']}\n"
                f"Página: {error['page'] or 'desconhecida'}\nURL: {error['url']}\nCategoria: {error['category']}\n"
                f"Data UTC: {error['created']}\nTentativas: {error['attempts']}\nHTTP: {error['http_status'] or 'indisponível'}\n"
                f"Causa: {error['message']}\nAção: {error['action']}")

    def retry_all(self):
        for task in self.db.tasks():
            if task["status"] == "failed":
                self.manager.command(task["id"], "retry")

    def schedule_refresh(self):
        if not self.refresh_timer.isActive() and not self.closing:
            self.refresh_timer.start()

    def queue_snapshot(self):
        return (self.db.tasks(), self.db.mangas(),
                self.db.query('SELECT message,created FROM errors ORDER BY id DESC LIMIT 4'),
                self.db.query('SELECT title FROM mangas ORDER BY updated DESC LIMIT 4'))

    def request_refresh(self):
        if self.refresh_busy or self.closing:
            return
        self.refresh_busy = True
        def finished():
            self.refresh_busy = False
        self.job(self.queue_snapshot, self.apply_queue_snapshot, finished)

    def refresh_queue(self):
        """Immediate refresh for explicit actions/tests; background polling uses request_refresh."""
        if not hasattr(self, "manager"):
            return
        self.apply_queue_snapshot(self.queue_snapshot())

    def apply_queue_snapshot(self, snapshot):
        all_tasks, mangas, errors, recent = snapshot
        latest = {}
        for task in all_tasks:
            if task['chapter_id'] not in latest or task['id'] > latest[task['chapter_id']]['id']:
                latest[task['chapter_id']] = task
        self.failed_tasks = [t for t in latest.values() if t['status'] == 'failed']
        tasks = [t for t in all_tasks if latest[t['chapter_id']]['id'] == t['id'] and t['status'] not in ('complete', 'cancelled')
                 and (t['status'] != 'failed' or (t['updated'] or '') >= self.session_started)]
        selected = {self.task_rows[i.row()]["id"] for i in self.queue_table.selectionModel().selectedRows() if i.row() < len(self.task_rows)}
        changed_order = [t['id'] for t in tasks] != [t['id'] for t in self.task_rows]
        self.task_rows = tasks
        if self.finish_enabled and not self.completion_busy and any(t['status'] in ('complete','cancelled') for t in all_tasks):
            self.completion_busy = True
            report_job = self.job(self.reports.finish_ready, self.completion_finished,
                                  cleanup=lambda: setattr(self, 'completion_busy', False))
            # Avoid repeating a disk/permission error dialog every timer tick.
            report_job.error.connect(lambda _: setattr(self, 'finish_enabled', False))
        if snapshot == self.last_queue_snapshot:
            return
        self.last_queue_snapshot = snapshot
        rows = []
        for task in self.task_rows:
            percent = f"{task['done']/task['total']:.0%}" if task['total'] else "0%"
            status = "Gerando PDF" if task['status'] == 'running' and task['error'] == 'Gerando PDF…' else STATUS.get(task['status'], task['status'])
            rows.append([f"{task['manga']}\n{task['chapter']}", status, percent,
                         task['error'] if task['status'] == 'failed' else ""])
        self.queue_table.selectionModel().blockSignals(True)
        fill(self.queue_table, rows)
        if changed_order:
            self.queue_table.clearSelection()
        colors = {'complete': '#3ccf91', 'failed': '#ff6b7a', 'running': '#ff8466', 'paused': '#f0b44c'}
        for i, task in enumerate(self.task_rows):
            self.queue_table.item(i, 1).setForeground(QColor(colors.get(task['status'], '#8e8c99')))
        self.queue_table.setVisible(bool(rows))
        self.empty_queue.setVisible(not rows)
        for i, task in enumerate(self.task_rows):
            if changed_order and task["id"] in selected:
                self.queue_table.selectionModel().select(self.queue_table.model().index(i, 0), QItemSelectionModel.SelectionFlag.Select | QItemSelectionModel.SelectionFlag.Rows)
        self.queue_table.selectionModel().blockSignals(False)
        self.filter_queue()
        active = [t for t in self.task_rows if t["status"] == "running"]
        failed = self.failed_tasks
        pending = sum(t["status"] in ("queued", "paused", "running") for t in self.task_rows)
        self.books.update_mangas(mangas)
        self.drive.panel.set_mangas(mangas)
        self.update_queue_buttons()
        self.nav.set_badge(1, pending)
        current = next(iter(active), None)
        paused = any(t['status'] == 'paused' for t in self.task_rows)
        self.queue_hint.setText(f"Baixando {current['manga']} · {current['chapter']}" if current else
                                ('Downloads pausados. Clique em Retomar quando quiser.' if paused else
                                 (f'{pending} capítulos aguardando download.' if pending else
                                  (f'{len(failed)} capítulos falharam. Use Tentar de novo.' if failed else 'Nenhum download em andamento.'))))
        self.queue_detail.setText(f"{len(active)} em andamento · {pending} na fila · {len(failed)} com falha")
        self.queue_progress.setRange(0, current['total'] if current and current['total'] else 1)
        self.queue_progress.setValue(current['done'] if current else 0)
        self.queue_progress.setVisible(bool(current))
        if current:
            self.activity_title.setText(f"Baixando · {pending} na fila")
            self.activity_text.setText(f"{current['manga']}\n{current['chapter']}")
            self.activity_bar.setRange(0, current['total'] or 1)
            self.activity_bar.setValue(current['done'])
            self.activity_bar.show()
        else:
            self.activity_title.setText('Downloads pausados' if paused else (f'{len(failed)} falhas' if failed else 'Nada baixando'))
            self.activity_text.setText(f'{pending} na fila' if pending else ('Abra Downloads para tentar de novo' if failed else 'Cole um link para começar'))
            self.activity_bar.hide()

    def import_folder(self):
        path = QFileDialog.getExistingDirectory(self, "Importar biblioteca (sem alterar arquivos)")
        if path:
            self.job(lambda: self.library.import_folder(Path(path)),
                     lambda count: (self.request_refresh(), self.statusBar().showMessage(f"{count} capítulos importados.", 15000)))

    def backup(self):
        path, _ = QFileDialog.getSaveFileName(self, "Backup de metadados (não inclui imagens)", "biblioteca-backup.sqlite3", "SQLite (*.sqlite3)")
        if path:
            self.job(lambda: self.db.backup(Path(path)), lambda _: self.statusBar().showMessage("Backup salvo.", 10000))

    def update_all(self):
        urls = [m["url"] for m in self.db.mangas() if m["url"]]
        if not urls:
            self.statusBar().showMessage("Não há fontes registradas.", 10000)
            return
        async def update():
            results = []
            async with HttpClient(self.settings) as client:
                for url in urls:
                    from app.core.exceptions import MangaError
                    try:
                        try:
                            manga = await Registry(client).select(url).get_manga_info(url)
                        except ExtractionError:
                            if not self.settings.render_javascript:
                                raise
                            from app.infrastructure.browser_renderer import BrowserRenderer
                            manga = await Registry(BrowserRenderer(client)).select(url).get_manga_info(url)
                        mid, new = self.library.add(manga)
                        results.append((manga.title, new, ""))
                    except (MangaError, OSError) as exc:
                        results.append((safe_url(url), [], str(exc)))
            return results
        def display(results):
            total = sum(len(r[1]) for r in results)
            report = "\n".join(f"{title}: {len(new)} novos" + (f" · {error}" if error else "") for title, new, error in results)
            box = QMessageBox(self)
            box.setWindowTitle("Atualizações da biblioteca")
            box.setText(report + f"\n\nBaixar os {total} capítulos novos?")
            box.setStandardButtons(QMessageBox.StandardButton.Yes | QMessageBox.StandardButton.No)
            if box.exec() == QMessageBox.StandardButton.Yes:
                self.library.enqueue([cid for _, ids, _ in results for cid in ids])
                self.show_page(PAGE_DOWNLOADS)
        self.job(lambda: asyncio.run(update()), display)

    def open_output(self):
        rows = self.queue_table.selectionModel().selectedRows()
        path = Path(self.settings.library)
        if rows:
            task = self.task_rows[rows[0].row()]
            chapter = self.db.query('SELECT folder FROM chapters WHERE id=?', (task['chapter_id'],))[0]
            path = Path(chapter['folder']).parent / 'PDF'
        path.mkdir(parents=True, exist_ok=True)
        QDesktopServices.openUrl(QUrl.fromLocalFile(str(path)))

    def recovery_finished(self, report):
        self.request_refresh()
        if report['queued'] or report['relocated']:
            self.statusBar().showMessage(f"{report['queued']} capítulos prontos para gerar PDF · {report['relocated']} pastas reencontradas.", 20000)

    def recover_folder(self):
        path = QFileDialog.getExistingDirectory(self, 'Localizar pasta de imagens já baixadas', self.settings.library)
        if path:
            self.job(lambda: recover_downloads(self.library, Path(path)), self.recovery_finished)

    def diagnostic_ui(self, layout):
        body = self.card(layout, "Manutenção", "Verifica imagens ausentes ou corrompidas e repara capítulos com falha.")
        self.diagnostic_table = table(["Obra", "Capítulo", "Integridade", "Problemas"])
        self.diagnostic_table.setSelectionMode(QAbstractItemView.SelectionMode.ExtendedSelection)
        self.diagnostic_table.setMinimumHeight(180)
        body.addWidget(self.diagnostic_table)
        self.buttons(body, [("Verificar biblioteca", self.diagnose), ("Reparar selecionados", self.repair),
                            ("Recuperar pasta movida", self.recover_folder), ("Exportar erros", self.export_errors),
                            ("Info do sistema", self.system_diagnostic)])
        self.diagnostic_text = QTextEdit()
        self.diagnostic_text.setReadOnly(True)
        self.diagnostic_text.setMaximumHeight(110)
        body.addWidget(self.diagnostic_text)

    def diagnose(self):
        self.show_page(PAGE_SETTINGS)
        self.statusBar().showMessage("Verificando arquivos locais…")
        def display(results):
            self.diagnostic_rows = results
            fill(self.diagnostic_table, [[r["manga"], r["chapter"], STATUS.get(r["status"], r["status"]),
                                          "; ".join(r["issues"]) or "Imagens e hashes correspondem ao manifesto"] for r in results])
            self.statusBar().showMessage(f"{len(results)} capítulos examinados.", 15000)
        self.job(self.library.diagnostic, display)

    def repair(self):
        ids = [self.diagnostic_rows[i.row()]["id"] for i in self.diagnostic_table.selectionModel().selectedRows()]
        valid = [c["id"] for cid in ids for c in self.db.query("SELECT id FROM chapters WHERE id=? AND url IS NOT NULL", (cid,))]
        self.library.enqueue(valid)
        self.show_page(PAGE_DOWNLOADS)
        self.request_refresh()

    def export_errors(self):
        path, _ = QFileDialog.getSaveFileName(self, "Relatório de erros", "erros.json", "JSON (*.json)")
        if path:
            errors = self.db.query("""SELECT e.*,c.title chapter,m.title manga FROM errors e
                LEFT JOIN chapters c ON c.id=e.chapter_id LEFT JOIN mangas m ON m.id=c.manga_id""")
            atomic_json(Path(path), errors)
            self.statusBar().showMessage("Relatório salvo.", 10000)

    def system_diagnostic(self):
        import shutil
        def inspect():
            root = Path(self.settings.library)
            while not root.exists():
                root = root.parent
            return f"Manga Manager {__version__}\n{platform.platform()} · Python {platform.python_version()}\n" + \
                f"Banco: SQLite v2 · Qt {__import__('PySide6').__version__}\n" + \
                f"Disco livre: {shutil.disk_usage(root).free/1024**3:.2f} GB\nBiblioteca: {self.library.storage()/1024**3:.2f} GB\n" + \
                "Modo: HTML público; Chromium opcional na instalação Python, ausente do pacote portátil."
        self.job(inspect, self.diagnostic_text.setPlainText)

    def settings_ui(self):
        layout = self.page("Ajustes", "")
        body = self.card(layout, "Biblioteca e aparência")
        form = QFormLayout()
        form.setRowWrapPolicy(QFormLayout.RowWrapPolicy.WrapLongRows)
        form.setHorizontalSpacing(18)
        form.setVerticalSpacing(10)
        self.destination = QLineEdit(self.settings.library)
        folder_row = QHBoxLayout()
        folder_row.addWidget(self.destination)
        choose = QPushButton("Escolher…")
        choose.clicked.connect(self.choose_folder)
        folder_row.addWidget(choose)
        form.addRow("Pasta dos PDFs", folder_row)
        self.theme = QComboBox()
        self.theme.addItems(["Escuro", "Claro"])
        self.theme.setCurrentIndex(self.settings.theme == "light")
        form.addRow("Tema", self.theme)
        self.download_workers = QSpinBox()
        self.download_workers.setRange(1, 3)
        self.download_workers.setValue(self.settings.download_workers)
        form.addRow("Capítulos ao mesmo tempo", self.download_workers)
        body.addLayout(form)
        note = QLabel("Mudar a pasta vale para obras novas; as obras já baixadas continuam onde estão.")
        note.setObjectName("faint")
        note.setWordWrap(True)
        body.addWidget(note)
        toggle = QPushButton('Opções avançadas')
        toggle.setObjectName('link')
        toggle.setCheckable(True)
        body.addWidget(toggle, alignment=Qt.AlignmentFlag.AlignLeft)
        self.advanced_settings = QWidget()
        advanced = QVBoxLayout(self.advanced_settings)
        advanced.setContentsMargins(0, 0, 0, 0)
        form = QFormLayout()
        form.setRowWrapPolicy(QFormLayout.RowWrapPolicy.WrapLongRows)
        form.setHorizontalSpacing(18)
        advanced.addLayout(form)
        toggle.toggled.connect(self.advanced_settings.setVisible)
        self.advanced_settings.hide()
        self.javascript = QCheckBox("Usar Chromium quando o site precisar de JavaScript")
        self.javascript.setChecked(self.settings.render_javascript)
        form.addRow("JavaScript", self.javascript)
        self.setting_spins = {}
        for key, label, low, high in (("per_domain", "Conexões por site", 1, 4),
                                      ("timeout", "Tempo limite (s)", 5, 120), ("retries", "Tentativas", 1, 5),
                                      ("max_image_mb", "Tamanho máximo por imagem (MB)", 1, 200),
                                      ("max_listing_pages", "Limite de páginas de listagem", 1, 1000)):
            spin = QSpinBox()
            spin.setRange(low, high)
            spin.setValue(getattr(self.settings, key))
            self.setting_spins[key] = spin
            form.addRow(label, spin)
        self.naming = QComboBox()
        self.naming.addItems(["{title}", "Capítulo {number} - {title}"])
        self.naming.setCurrentText(self.settings.chapter_pattern)
        form.addRow("Nome do capítulo", self.naming)
        body.addWidget(self.advanced_settings)
        self.buttons(body, [("Salvar ajustes", self.save_settings)], primary=("Salvar ajustes",))
        self.diagnostic_ui(layout)
        body = self.card(layout, "Seus dados", "Backup dos registros (não inclui imagens), configurações e registros técnicos.")
        self.buttons(body, [("Backup dos registros", self.backup), ("Exportar ajustes", self.export_settings),
                            ("Importar ajustes", self.import_settings), ("Abrir logs", self.open_logs)])
        info = QLabel("Use somente fontes que você tem permissão para acessar. Conteúdo com login, CAPTCHA ou acesso restrito é informado e não é baixado.")
        info.setObjectName("faint")
        info.setWordWrap(True)
        layout.addWidget(info)
        layout.addStretch()

    def choose_folder(self):
        path = QFileDialog.getExistingDirectory(self, "Pasta da biblioteca")
        if path:
            self.destination.setText(path)

    def save_settings(self):
        candidate = Settings(**asdict(self.settings))
        candidate.library = self.destination.text()
        candidate.theme = "light" if self.theme.currentIndex() else "dark"
        candidate.chapter_pattern = self.naming.currentText()
        candidate.export_format = "pdf"
        candidate.concurrent_tasks = 1
        candidate.download_workers = self.download_workers.value()
        candidate.render_javascript = self.javascript.isChecked()
        for key, spin in self.setting_spins.items():
            setattr(candidate, key, spin.value())
        try:
            candidate.save(self.data_root / "settings.json")
        except (OSError, ValueError) as exc:
            self.error(str(exc))
            return
        self.settings = candidate
        self.manager.settings.download_workers = candidate.download_workers
        self.library = Library(self.db, Path(candidate.library), candidate.chapter_pattern)
        self.apply_theme()
        self.statusBar().showMessage("Configurações salvas. Reinicie para aplicar limites de rede.", 15000)

    def export_settings(self):
        path, _ = QFileDialog.getSaveFileName(self, "Exportar configurações", "configuracoes.json", "JSON (*.json)")
        if path:
            self.settings.save(Path(path))

    def import_settings(self):
        path, _ = QFileDialog.getOpenFileName(self, "Importar configurações", "", "JSON (*.json)")
        if path:
            try:
                candidate = Settings.load(Path(path))
                candidate.save(self.data_root / "settings.json")
                self.statusBar().showMessage("Configurações importadas. Reinicie para aplicar.", 15000)
            except (OSError, ValueError, TypeError) as exc:
                self.error(str(exc))

    def open_logs(self):
        QDesktopServices.openUrl(QUrl.fromLocalFile(str(self.data_root / "logs")))

    def apply_theme(self):
        dark = self.settings.theme == 'dark'
        self.setStyleSheet(stylesheet(dark))
        from app.ui.theme import colors
        palette = colors(dark)
        self.nav.recolor(palette['muted'], palette['accent'])

    def closeEvent(self, event):
        self.drive.stop()
        self.covers_cancelled.set()
        if self.reader and self.reader.isVisible():
            self.reader.close()
        if self.pending_read or self.read_busy:
            self.persist_reading()
            QTimer.singleShot(350, self.close)
            event.ignore()
            return
        if any(job.isRunning() for job in self.jobs):
            if self.covers_busy or self.drive.busy:
                QTimer.singleShot(350, self.close)
            self.statusBar().showMessage("Aguarde a análise, diagnóstico ou exportação terminar antes de fechar.", 15000)
            event.ignore()
            return
        self.timer.stop()
        self.refresh_timer.stop()
        self.closing = True
        self.manager.stop()
        if self.worker.isRunning() and not self.worker.wait(5000):
            self.statusBar().showMessage("Encerrando a conexão. Tente fechar novamente em alguns segundos.")
            self.timer.start(1000)
            self.closing = False
            event.ignore()
            return
        event.accept()

    def sidebar_ui(self):
        side = QWidget()
        side.setObjectName("sidebar")
        side.setFixedWidth(220)
        layout = QVBoxLayout(side)
        layout.setContentsMargins(14, 18, 14, 14)
        layout.setSpacing(4)
        brand_row = QHBoxLayout()
        mark = QLabel("M")
        mark.setObjectName("brandMark")
        mark.setFixedSize(32, 32)
        mark.setAlignment(Qt.AlignmentFlag.AlignCenter)
        brand_row.addWidget(mark)
        brand = QLabel("Manga Manager")
        brand.setObjectName("brand")
        brand_row.addWidget(brand, 1)
        layout.addLayout(brand_row)
        sub = QLabel("Seus mangás em PDF")
        sub.setObjectName("brandSub")
        layout.addWidget(sub)
        layout.addSpacing(18)
        self.nav = Navigation()
        for name, glyph in NAV_ITEMS:
            self.nav.add(name, glyph)
        self.download_badge = self.nav.badge(1)
        layout.addWidget(self.nav)
        layout.addStretch()
        self.activity = QFrame()
        self.activity.setObjectName("activity")
        self.activity.setCursor(Qt.CursorShape.PointingHandCursor)
        self.activity.mouseReleaseEvent = lambda event: self.show_page(PAGE_DOWNLOADS)
        box = QVBoxLayout(self.activity)
        box.setContentsMargins(12, 10, 12, 12)
        box.setSpacing(4)
        self.activity_title = QLabel("Nada baixando")
        self.activity_title.setObjectName("activityTitle")
        box.addWidget(self.activity_title)
        self.activity_text = QLabel("Cole um link para começar")
        self.activity_text.setObjectName("activityText")
        self.activity_text.setWordWrap(True)
        box.addWidget(self.activity_text)
        self.activity_bar = QProgressBar()
        self.activity_bar.setObjectName("thin")
        self.activity_bar.setTextVisible(False)
        self.activity_bar.hide()
        box.addWidget(self.activity_bar)
        layout.addWidget(self.activity)
        version = QLabel(f"v{__version__}")
        version.setObjectName("faint")
        layout.addWidget(version)
        return side

    def topbar_ui(self):
        bar = QFrame()
        bar.setObjectName("topbar")
        row = QHBoxLayout(bar)
        row.setContentsMargins(28, 14, 28, 14)
        row.setSpacing(10)
        self.url = QLineEdit()
        self.url.setObjectName("linkInput")
        self.url.setPlaceholderText("Cole aqui o link de um mangá ou capítulo  (MangaDex, MangaLivre, FlorManga…)")
        self.url.setAccessibleName("URL da obra ou capítulo")
        self.url.setClearButtonEnabled(True)
        self.url.returnPressed.connect(self.analyze)
        row.addWidget(self.url, 1)
        self.analyze_button = QPushButton("Analisar")
        self.analyze_button.setObjectName("primary")
        self.analyze_button.setMinimumWidth(110)
        self.analyze_button.clicked.connect(self.analyze)
        row.addWidget(self.analyze_button)
        batch = QPushButton("Vários links")
        batch.setObjectName("ghost")
        batch.clicked.connect(self.open_batch)
        row.addWidget(batch)
        return bar

    def open_batch(self):
        self.batch_panel.show()
        self.show_page(PAGE_ADD)
        self.batch_urls.setFocus()

    def card(self, layout, title=None, caption=None):
        frame = QFrame()
        frame.setObjectName("card")
        body = QVBoxLayout(frame)
        body.setContentsMargins(20, 16, 20, 18)
        body.setSpacing(10)
        if title:
            label = QLabel(title)
            label.setObjectName("sectionTitle")
            body.addWidget(label)
        if caption:
            text = QLabel(caption)
            text.setObjectName("caption")
            text.setWordWrap(True)
            body.addWidget(text)
        layout.addWidget(frame)
        return body

    def open_work_folder(self, mid):
        rows = self.db.query("SELECT folder FROM mangas WHERE id=?", (mid,))
        if rows and rows[0]['folder']:
            path = Path(rows[0]['folder'])
            target = path / 'PDF' if (path / 'PDF').is_dir() else path
            if target.exists():
                QDesktopServices.openUrl(QUrl.fromLocalFile(str(target)))
                return
        self.statusBar().showMessage('A pasta desta obra ainda não existe. Baixe um capítulo primeiro.', 8000)

    def update_selection_count(self):
        if not hasattr(self, 'confirm_button'):
            return
        count = sum(self.chapter_selection.item(i).checkState() == Qt.CheckState.Checked for i in range(self.chapter_selection.count()))
        self.confirm_button.setText(f"Baixar {count} capítulos" if count else "Baixar e gerar PDFs")
