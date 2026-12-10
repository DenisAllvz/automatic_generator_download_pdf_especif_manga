"""Shelf of covers, a 'continue reading' strip and a detail page per work."""
from pathlib import Path
from PySide6.QtCore import Qt, QSize, Signal, QRectF
from PySide6.QtGui import QPixmap, QPainter, QColor, QPen, QIcon, QPainterPath, QFont
from PySide6.QtWidgets import (QWidget, QVBoxLayout, QHBoxLayout, QListWidget, QListWidgetItem,
    QAbstractItemView, QLineEdit, QPushButton, QLabel, QTableWidget, QTableWidgetItem,
    QHeaderView, QStackedWidget, QComboBox, QFrame, QMenu, QInputDialog)

from app.ui.icons import icon

COVER_W, COVER_H = 150, 214
# Deterministic placeholder tints so covers without art are still distinguishable.
PLACEHOLDERS = ['#3b2a4d', '#1f3d47', '#4a2f24', '#27402f', '#46283a', '#2b3150', '#4a3d1f']


def load_cover(manga, width, height):
    path = Path(manga['cover_file']) if manga.get('cover_file') else None
    if path and path.is_file():
        cover = QPixmap(str(path))
        if not cover.isNull():
            return cover.scaled(width, height, Qt.AspectRatioMode.KeepAspectRatioByExpanding,
                                Qt.TransformationMode.SmoothTransformation)
    return None


def cover_pixmap(manga, width=COVER_W, height=COVER_H, radius=10):
    pixmap = QPixmap(width, height)
    pixmap.fill(Qt.GlobalColor.transparent)
    painter = QPainter(pixmap)
    painter.setRenderHint(QPainter.RenderHint.Antialiasing)
    clip = QPainterPath()
    clip.addRoundedRect(QRectF(0, 0, width, height), radius, radius)
    painter.setClipPath(clip)
    cover = load_cover(manga, width, height)
    if cover:
        painter.drawPixmap((width - cover.width()) // 2, (height - cover.height()) // 2, cover)
    else:
        tint = PLACEHOLDERS[sum(map(ord, manga['title'])) % len(PLACEHOLDERS)]
        painter.fillRect(pixmap.rect(), QColor(tint))
        painter.setPen(QColor(255, 255, 255, 210))
        font = QFont(painter.font())
        font.setPixelSize(max(18, width // 3))
        font.setBold(True)
        painter.setFont(font)
        painter.drawText(QRectF(0, 0, width, height * .78), Qt.AlignmentFlag.AlignCenter, manga['title'][:1].upper())
        font.setPixelSize(max(10, width // 13))
        font.setBold(False)
        painter.setFont(font)
        painter.setPen(QColor(255, 255, 255, 150))
        painter.drawText(QRectF(10, height * .62, width - 20, height * .3),
                         Qt.AlignmentFlag.AlignHCenter | Qt.AlignmentFlag.AlignTop | Qt.TextFlag.TextWordWrap, manga['title'][:40])
    chapters = manga.get('chapters') or 0
    read = manga.get('read_count') or 0
    if chapters:
        painter.fillRect(QRectF(0, height - 5, width, 5), QColor(0, 0, 0, 150))
        painter.fillRect(QRectF(0, height - 5, width * min(1, read / chapters), 5), QColor('#3ccf91'))
    if chapters and read >= chapters:
        painter.setClipping(False)
        painter.setBrush(QColor('#20aa75'))
        painter.setPen(Qt.PenStyle.NoPen)
        painter.drawEllipse(QRectF(width - 30, height - 30, 23, 23))
        painter.setPen(QPen(QColor('white'), 2.5))
        painter.drawLine(int(width - 24), int(height - 19), int(width - 20), int(height - 15))
        painter.drawLine(int(width - 20), int(height - 15), int(width - 12), int(height - 24))
    missing = chapters - (manga.get('completed') or 0)
    if missing > 0:
        painter.setClipping(False)
        text = f'{missing} p/ baixar'
        font = QFont(painter.font())
        font.setPixelSize(11)
        font.setBold(True)
        painter.setFont(font)
        w = painter.fontMetrics().horizontalAdvance(text) + 12
        painter.setBrush(QColor(14, 15, 19, 215))
        painter.setPen(Qt.PenStyle.NoPen)
        painter.drawRoundedRect(QRectF(width - w - 6, 6, w, 19), 9, 9)
        painter.setPen(QColor('#ffb09e'))
        painter.drawText(QRectF(width - w - 6, 6, w, 19), Qt.AlignmentFlag.AlignCenter, text)
    painter.end()
    return pixmap


def cover_icon(manga):
    return QIcon(cover_pixmap(manga))


class ContinueCard(QFrame):
    clicked = Signal(str)

    def __init__(self, manga):
        super().__init__()
        self.mid = manga['id']
        self.setObjectName('continueCard')
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setFixedHeight(96)
        self.setMinimumWidth(240)
        row = QHBoxLayout(self)
        row.setContentsMargins(10, 10, 14, 10)
        row.setSpacing(12)
        cover = QLabel()
        cover.setPixmap(cover_pixmap(manga, 54, 76, 6))
        cover.setFixedSize(54, 76)
        row.addWidget(cover)
        text = QVBoxLayout()
        text.setSpacing(2)
        title = QLabel(manga['title'])
        title.setObjectName('sectionTitle')
        title.setTextFormat(Qt.TextFormat.PlainText)
        title.setMaximumWidth(260)
        metrics = title.fontMetrics()
        title.setText(metrics.elidedText(manga['title'], Qt.TextElideMode.ElideRight, 230))
        text.addWidget(title)
        chapters, read = manga['chapters'] or 0, manga['read_count'] or 0
        detail = QLabel(f'{read} de {chapters} capítulos lidos')
        detail.setObjectName('caption')
        text.addWidget(detail)
        go = QLabel('Continuar lendo  ›')
        go.setObjectName('accentText')
        text.addWidget(go)
        row.addLayout(text, 1)

    def mouseReleaseEvent(self, event):
        if event.button() == Qt.MouseButton.LeftButton:
            self.clicked.emit(self.mid)
        super().mouseReleaseEvent(event)


class Books(QWidget):
    openWork = Signal(str)
    openChapter = Signal(str)
    resumeWork = Signal(str)
    markChapters = Signal(object, bool)
    renameWork = Signal(str, str)
    downloadChapters = Signal(object)
    refreshCovers = Signal()
    chooseCover = Signal(str)
    importFolder = Signal()
    checkUpdates = Signal()
    openFolder = Signal(str)
    sendToDrive = Signal(str)

    def __init__(self):
        super().__init__()
        self.setObjectName('page')
        self.mangas, self.chapter_rows = [], []
        self.mid = None
        self.signature = None
        self.continue_signature = None
        layout = QVBoxLayout(self)
        layout.setContentsMargins(0, 0, 0, 0)
        self.stack = QStackedWidget()
        layout.addWidget(self.stack)
        self.stack.addWidget(self.shelf_ui())
        self.stack.addWidget(self.detail_ui())

    # ----- shelf -----
    def shelf_ui(self):
        shelf = QWidget()
        shelf.setObjectName('page')
        body = QVBoxLayout(shelf)
        body.setContentsMargins(28, 22, 28, 12)
        body.setSpacing(14)
        self.continue_title = QLabel('Continuar lendo')
        self.continue_title.setObjectName('sectionTitle')
        body.addWidget(self.continue_title)
        self.continue_row = QHBoxLayout()
        self.continue_row.setSpacing(12)
        body.addLayout(self.continue_row)
        header = QHBoxLayout()
        title = QLabel('Sua estante')
        title.setObjectName('subheading')
        header.addWidget(title)
        self.count_label = QLabel()
        self.count_label.setObjectName('pill')
        header.addWidget(self.count_label)
        header.addStretch()
        self.search = QLineEdit()
        self.search.setPlaceholderText('Buscar obra…')
        self.search.setClearButtonEnabled(True)
        self.search.setFixedWidth(220)
        self.search.textChanged.connect(self.filter_books)
        header.addWidget(self.search)
        self.sort = QComboBox()
        self.sort.addItems(['A–Z', 'Lidas recentemente', 'Mais capítulos'])
        self.sort.currentIndexChanged.connect(lambda: self.update_mangas(self.mangas, force=True))
        header.addWidget(self.sort)
        more = QPushButton('Mais')
        menu = QMenu(more)
        menu.addAction('Procurar capítulos novos', self.checkUpdates.emit)
        menu.addAction('Atualizar capas', self.refreshCovers.emit)
        menu.addAction('Importar pasta de PDFs…', self.importFolder.emit)
        more.setMenu(menu)
        header.addWidget(more)
        body.addLayout(header)
        self.shelf_stack = QStackedWidget()
        self.grid = QListWidget()
        self.grid.setObjectName('coverGrid')
        self.grid.setViewMode(QListWidget.ViewMode.IconMode)
        self.grid.setResizeMode(QListWidget.ResizeMode.Adjust)
        self.grid.setMovement(QListWidget.Movement.Static)
        self.grid.setIconSize(QSize(COVER_W, COVER_H))
        self.grid.setGridSize(QSize(COVER_W + 26, COVER_H + 62))
        self.grid.setSpacing(6)
        self.grid.setWordWrap(True)
        self.grid.setUniformItemSizes(True)
        self.grid.setVerticalScrollMode(QAbstractItemView.ScrollMode.ScrollPerPixel)
        self.grid.setCursor(Qt.CursorShape.PointingHandCursor)
        self.grid.itemClicked.connect(lambda item: self.openWork.emit(item.data(Qt.ItemDataRole.UserRole)))
        self.shelf_stack.addWidget(self.grid)
        empty = QWidget()
        empty_layout = QVBoxLayout(empty)
        empty_layout.addStretch()
        heading = QLabel('Sua estante está vazia')
        heading.setObjectName('emptyTitle')
        heading.setAlignment(Qt.AlignmentFlag.AlignCenter)
        empty_layout.addWidget(heading)
        text = QLabel('Cole o link de um mangá no campo lá em cima e clique em Analisar.\n'
                      'Os capítulos viram PDFs organizados em uma pasta por obra.')
        text.setObjectName('caption')
        text.setAlignment(Qt.AlignmentFlag.AlignCenter)
        empty_layout.addWidget(text)
        empty_layout.addStretch()
        self.shelf_stack.addWidget(empty)
        body.addWidget(self.shelf_stack, 1)
        return shelf

    def update_mangas(self, mangas, force=False):
        signature = [(m['id'], m['title'], m['cover_file'], m['updated'], m['chapters'], m['read_count'],
                      m.get('completed'), m.get('last_read')) for m in mangas]
        self.mangas = mangas
        if signature == self.signature and not force:
            return
        self.signature = signature
        order = self.sort.currentIndex()
        ordered = list(mangas)
        if order == 1:
            ordered.sort(key=lambda m: m.get('last_read') or '', reverse=True)
        elif order == 2:
            ordered.sort(key=lambda m: m['chapters'] or 0, reverse=True)
        self.grid.clear()
        for manga in ordered:
            read = manga['read_count'] or 0
            title = manga['title'] if len(manga['title']) <= 40 else manga['title'][:38] + '…'
            item = QListWidgetItem(cover_icon(manga), f"{title}\n{read}/{manga['chapters']} lidos")
            item.setToolTip(manga['title'])
            item.setData(Qt.ItemDataRole.UserRole, manga['id'])
            self.grid.addItem(item)
        self.count_label.setText(f'{len(mangas)} obra' + ('' if len(mangas) == 1 else 's'))
        self.shelf_stack.setCurrentIndex(0 if mangas else 1)
        self.filter_books()
        self.update_continue(mangas)
        if self.mid:
            self.update_header()

    def update_continue(self, mangas):
        recent = sorted([m for m in mangas if m.get('last_read') and (m['read_count'] or 0) < (m['chapters'] or 0)],
                        key=lambda m: m['last_read'], reverse=True)[:3]
        signature = [(m['id'], m['title'], m['read_count'], m['cover_file']) for m in recent]
        if signature == self.continue_signature:
            return
        self.continue_signature = signature
        while self.continue_row.count():
            child = self.continue_row.takeAt(0).widget()
            if child:
                child.deleteLater()
        for manga in recent:
            card = ContinueCard(manga)
            card.clicked.connect(self.resumeWork.emit)
            self.continue_row.addWidget(card, 1)
        for _ in range(3 - len(recent)):
            self.continue_row.addStretch(1)
        self.continue_title.setVisible(bool(recent))
        for i in range(self.continue_row.count()):
            widget = self.continue_row.itemAt(i).widget()
            if widget:
                widget.setVisible(bool(recent))

    def filter_books(self):
        text = self.search.text().casefold().strip()
        for row in range(self.grid.count()):
            self.grid.item(row).setHidden(text not in self.grid.item(row).text().casefold())

    # ----- detail -----
    def detail_ui(self):
        detail = QWidget()
        detail.setObjectName('page')
        body = QVBoxLayout(detail)
        body.setContentsMargins(28, 18, 28, 12)
        body.setSpacing(12)
        back = QPushButton('←  Estante')
        back.setObjectName('ghost')
        back.clicked.connect(lambda: self.stack.setCurrentIndex(0))
        body.addWidget(back, alignment=Qt.AlignmentFlag.AlignLeft)
        header = QHBoxLayout()
        header.setSpacing(22)
        self.cover = QLabel()
        self.cover.setFixedSize(132, 188)
        self.cover.setObjectName('cover')
        header.addWidget(self.cover, alignment=Qt.AlignmentFlag.AlignTop)
        info = QVBoxLayout()
        info.setSpacing(8)
        self.title = QLabel()
        self.title.setObjectName('heading')
        self.title.setWordWrap(True)
        self.title.setTextFormat(Qt.TextFormat.PlainText)
        info.addWidget(self.title)
        # Kept for compatibility: the rename flow edits this field through a dialog.
        self.name = QLineEdit()
        self.name.hide()
        self.summary = QLabel()
        self.summary.setObjectName('caption')
        info.addWidget(self.summary)
        self.progress_bar = QFrame()
        pills = QHBoxLayout()
        pills.setSpacing(8)
        self.pill_read = QLabel()
        self.pill_read.setObjectName('pill')
        self.pill_pdf = QLabel()
        self.pill_pdf.setObjectName('pill')
        self.pill_missing = QLabel()
        self.pill_missing.setObjectName('pill')
        for pill in (self.pill_read, self.pill_pdf, self.pill_missing):
            pills.addWidget(pill)
        pills.addStretch()
        info.addLayout(pills)
        info.addStretch()
        actions = QHBoxLayout()
        actions.setSpacing(8)
        resume = QPushButton('Continuar lendo')
        resume.setObjectName('primary')
        resume.setIcon(icon('play', '#160a07'))
        resume.clicked.connect(lambda: self.resumeWork.emit(self.mid))
        actions.addWidget(resume)
        self.download_missing = QPushButton('Baixar o que falta')
        self.download_missing.clicked.connect(self.download_all_missing)
        actions.addWidget(self.download_missing)
        folder = QPushButton('Abrir pasta')
        folder.clicked.connect(lambda: self.openFolder.emit(self.mid))
        actions.addWidget(folder)
        more = QPushButton('Mais')
        menu = QMenu(more)
        menu.addAction('Renomear obra…', self.ask_rename)
        menu.addAction('Trocar capa…', lambda: self.chooseCover.emit(self.mid))
        menu.addAction('Enviar esta obra ao Google Drive', lambda: self.sendToDrive.emit(self.mid))
        more.setMenu(menu)
        actions.addWidget(more)
        actions.addStretch()
        info.addLayout(actions)
        header.addLayout(info, 1)
        body.addLayout(header)
        toolbar = QHBoxLayout()
        toolbar.setSpacing(8)
        self.chapter_search = QLineEdit()
        self.chapter_search.setPlaceholderText('Buscar capítulo…')
        self.chapter_search.setClearButtonEnabled(True)
        self.chapter_search.textChanged.connect(self.filter_chapters)
        toolbar.addWidget(self.chapter_search, 1)
        self.chapter_filter = QComboBox()
        self.chapter_filter.addItems(['Todos', 'Não lidos', 'Com PDF', 'Não baixados'])
        self.chapter_filter.currentIndexChanged.connect(self.filter_chapters)
        toolbar.addWidget(self.chapter_filter)
        for text, function in [('Ler', self.read_selected),
                               ('Marcar lido', lambda: self.markChapters.emit(self.selected(), True)),
                               ('Marcar não lido', lambda: self.markChapters.emit(self.selected(), False)),
                               ('Baixar selecionados', lambda: self.downloadChapters.emit(self.selected()))]:
            button = QPushButton(text)
            button.clicked.connect(function)
            toolbar.addWidget(button)
        body.addLayout(toolbar)
        self.chapters = QTableWidget(0, 4)
        self.chapters.setHorizontalHeaderLabels(['Capítulo', 'Leitura', 'Posição', 'PDF'])
        header_view = self.chapters.horizontalHeader()
        header_view.setSectionResizeMode(QHeaderView.ResizeMode.Stretch)
        header_view.setSectionResizeMode(0, QHeaderView.ResizeMode.Stretch)
        for column in (1, 2, 3):
            header_view.setSectionResizeMode(column, QHeaderView.ResizeMode.ResizeToContents)
        header_view.setMinimumSectionSize(110)
        self.chapters.verticalHeader().hide()
        self.chapters.verticalHeader().setDefaultSectionSize(40)
        self.chapters.setShowGrid(False)
        self.chapters.setSelectionBehavior(QAbstractItemView.SelectionBehavior.SelectRows)
        self.chapters.setSelectionMode(QAbstractItemView.SelectionMode.ExtendedSelection)
        self.chapters.setEditTriggers(QAbstractItemView.EditTrigger.NoEditTriggers)
        self.chapters.setVerticalScrollMode(QAbstractItemView.ScrollMode.ScrollPerPixel)
        self.chapters.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.chapters.itemDoubleClicked.connect(lambda item: self.openChapter.emit(self.chapter_rows[item.row()]['id']))
        body.addWidget(self.chapters, 1)
        hint = QLabel('Clique duas vezes para ler · Ctrl/Shift seleciona vários · Ctrl+A seleciona todos')
        hint.setObjectName('faint')
        body.addWidget(hint)
        return detail

    def ask_rename(self):
        manga = next((m for m in self.mangas if m['id'] == self.mid), None)
        name, ok = QInputDialog.getText(self, 'Renomear obra', 'Novo nome:', text=manga['title'] if manga else '')
        if ok and name.strip():
            self.name.setText(name.strip())
            self.renameWork.emit(self.mid, name.strip())

    def download_all_missing(self):
        ids = [c['id'] for c in self.chapter_rows if not c['available']]
        if ids:
            self.downloadChapters.emit(ids)

    def update_header(self):
        manga = next((m for m in self.mangas if m['id'] == self.mid), None)
        if not manga:
            return
        self.title.setText(manga['title'])
        self.name.setText(manga['title'])
        self.cover.setPixmap(cover_pixmap(dict(manga, chapters=0), 132, 188, 10))

    def show_work(self, mid, chapters):
        selected = set(self.selected()) if self.mid == mid else set()
        self.mid = mid
        self.chapter_rows = chapters
        self.update_header()
        read = sum(c['is_read'] for c in chapters)
        available = sum(c['available'] for c in chapters)
        missing = len(chapters) - available
        manga = next((m for m in self.mangas if m['id'] == mid), {})
        source = manga.get('url') or 'Importada do computador'
        self.summary.setText(f"{len(chapters)} capítulos · {source}")
        self.pill_read.setText(f'{read} lidos')
        self.pill_pdf.setText(f'{available} PDFs prontos')
        self.pill_missing.setText(f'{missing} para baixar')
        self.pill_missing.setVisible(bool(missing))
        self.download_missing.setVisible(bool(missing))
        green, muted, accent = QColor('#3ccf91'), QColor('#8e8c99'), QColor('#ff8466')
        self.chapters.setUpdatesEnabled(False)
        self.chapters.setRowCount(len(chapters))
        for i, chapter in enumerate(chapters):
            position = (f"Página {chapter['read_page']+1}/{chapter['read_total']}" if chapter['read_total'] and not chapter['is_read']
                        else ('Concluído' if chapter['is_read'] else '—'))
            values = (chapter['title'], 'Lido' if chapter['is_read'] else 'Não lido', position,
                      'Disponível' if chapter['available'] else 'Não baixado')
            for j, text in enumerate(values):
                item = QTableWidgetItem(text)
                if j == 1:
                    item.setForeground(green if chapter['is_read'] else muted)
                elif j == 3:
                    item.setForeground(green if chapter['available'] else accent)
                elif chapter['is_read']:
                    item.setForeground(muted)
                self.chapters.setItem(i, j, item)
                if chapter['id'] in selected:
                    item.setSelected(True)
        self.chapters.setUpdatesEnabled(True)
        self.filter_chapters()
        self.stack.setCurrentIndex(1)

    def filter_chapters(self, *args):
        text = self.chapter_search.text().casefold().strip()
        mode = self.chapter_filter.currentIndex()
        for row, chapter in enumerate(self.chapter_rows):
            visible = text in chapter['title'].casefold() and (
                mode == 0 or (mode == 1 and not chapter['is_read']) or (mode == 2 and chapter['available'])
                or (mode == 3 and not chapter['available']))
            self.chapters.setRowHidden(row, not visible)

    def selected(self):
        return [self.chapter_rows[i.row()]['id'] for i in self.chapters.selectionModel().selectedRows()
                if i.row() < len(self.chapter_rows) and not self.chapters.isRowHidden(i.row())]

    def read_selected(self):
        ids = self.selected()
        if ids:
            self.openChapter.emit(ids[0])
