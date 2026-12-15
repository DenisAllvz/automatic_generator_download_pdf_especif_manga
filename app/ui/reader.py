"""Immersive PDF reader: pages centered on black, controls that fade away, resume where you stopped.

Reading state is saved by the owner worker through the progress signal."""
from pathlib import Path
from PySide6.QtCore import Qt, QTimer, QPointF, Signal, QMargins, QEvent
from PySide6.QtGui import QKeySequence, QShortcut, QGuiApplication, QColor, QPalette
from PySide6.QtWidgets import (QMainWindow, QWidget, QVBoxLayout, QHBoxLayout, QPushButton,
                              QLabel, QSlider, QComboBox, QFrame, QGraphicsOpacityEffect)
from PySide6.QtPdf import QPdfDocument
from PySide6.QtPdfWidgets import QPdfView

READER_STYLE = '''
    QMainWindow, QWidget#readerRoot { background: #000; }
    QPdfView { background: #000; border: none; }
    QFrame#readerBar { background: rgba(10, 10, 12, 228); border: none; }
    QLabel { color: #f2f2f2; background: transparent; font-family: 'Segoe UI Variable Text', 'Segoe UI'; }
    QLabel#readerTitle { font-size: 15px; font-weight: 700; }
    QLabel#readerSub { color: #9b9b9b; font-size: 12px; }
    QLabel#readerPage { color: #d8d8d8; font-size: 13px; font-weight: 600; min-width: 70px; }
    QLabel#toast { background: rgba(20, 20, 24, 235); color: #fff; border-radius: 16px; padding: 8px 18px; font-size: 13px; }
    QPushButton { background: transparent; color: #e8e8e8; border: 1px solid #2c2c31; border-radius: 8px;
                  padding: 7px 14px; font-weight: 600; font-family: 'Segoe UI'; font-size: 13px; }
    QPushButton:hover { background: #1f1f24; border-color: #4a4a52; }
    QPushButton#readerGhost { border: none; }
    QPushButton#readerNext { background: #ff6b4a; border-color: #ff6b4a; color: #160a07; }
    QPushButton#readerNext:hover { background: #ff8466; }
    QComboBox { background: #141418; color: #e8e8e8; border: 1px solid #2c2c31; border-radius: 8px; padding: 6px 10px; font-family: 'Segoe UI'; }
    QComboBox QAbstractItemView { background: #141418; color: #e8e8e8; selection-background-color: #2a2a30; border: 1px solid #2c2c31; }
    QSlider::groove:horizontal { height: 4px; background: #33333a; border-radius: 2px; }
    QSlider::sub-page:horizontal { background: #ff6b4a; border-radius: 2px; }
    QSlider::handle:horizontal { background: #fff; width: 14px; height: 14px; margin: -5px 0; border-radius: 7px; }
    QScrollBar:vertical { background: transparent; width: 8px; margin: 0; }
    QScrollBar::handle:vertical { background: #2e2e34; border-radius: 4px; min-height: 40px; }
    QScrollBar::handle:vertical:hover { background: #55555e; }
    QScrollBar::add-line, QScrollBar::sub-line { height: 0; }
    QScrollBar::add-page, QScrollBar::sub-page { background: transparent; }
    QScrollBar:horizontal { height: 0; }
'''

# Reading widths in CSS-like pixels; 0 means "fit".
WIDTHS = [('Confortável', 760), ('Larga', 1000), ('Ajustar à altura', -1), ('Ajustar à largura', 0)]


class Reader(QMainWindow):
    progress = Signal(object)
    moveChapter = Signal(int)
    failure = Signal(str)
    closed = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.resize(1100, 900)
        self.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose)
        self.setStyleSheet(READER_STYLE)
        self.chapter = None
        self.restoring = False
        self.finished = False
        self.width_mode = 0
        self.manual_zoom = 0.0
        self.cache_origin = 0
        self.doc = QPdfDocument(self)
        root = QWidget()
        root.setObjectName('readerRoot')
        self.setCentralWidget(root)
        layout = QVBoxLayout(root)
        layout.setContentsMargins(0, 0, 0, 0)
        self.view = QPdfView()
        self.view.setDocument(self.doc)
        self.view.setPageMode(QPdfView.PageMode.MultiPage)
        self.view.setPageSpacing(4)
        self.view.setDocumentMargins(QMargins(0, 0, 0, 0))
        self.view.setFrameShape(QFrame.Shape.NoFrame)
        self.view.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
        self.view.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAsNeeded)
        palette = self.view.viewport().palette()
        for role in (QPalette.ColorRole.Window, QPalette.ColorRole.Base, QPalette.ColorRole.Dark, QPalette.ColorRole.Mid):
            palette.setColor(role, QColor('#000'))
        self.view.viewport().setPalette(palette)
        self.view.setPalette(palette)
        self.view.viewport().setAutoFillBackground(True)
        layout.addWidget(self.view)
        self.view.viewport().setMouseTracking(True)
        self.view.viewport().installEventFilter(self)
        self.view.installEventFilter(self)
        self.top_bar = self.build_top()
        self.bottom_bar = self.build_bottom()
        self.toast = QLabel('', self.view)
        self.toast.setObjectName('toast')
        self.toast.hide()
        self.toast_timer = QTimer(self)
        self.toast_timer.setSingleShot(True)
        self.toast_timer.timeout.connect(self.toast.hide)
        self.hide_timer = QTimer(self)
        self.hide_timer.setSingleShot(True)
        self.hide_timer.setInterval(2600)
        self.hide_timer.timeout.connect(lambda: self.set_chrome(False))
        nav = self.view.pageNavigator()
        nav.currentPageChanged.connect(self.changed)
        nav.currentLocationChanged.connect(self.changed)
        self.view.verticalScrollBar().valueChanged.connect(self.changed)
        self.save_timer = QTimer(self)
        self.save_timer.setSingleShot(True)
        self.save_timer.setInterval(450)
        self.save_timer.timeout.connect(self.flush)
        self.end_timer = QTimer(self)
        self.end_timer.setSingleShot(True)
        self.end_timer.setInterval(1200)
        self.end_timer.timeout.connect(self.reached_end)
        for sequence, callback in [('F11', self.toggle_fullscreen), ('F', self.toggle_fullscreen),
                                   ('Escape', self.escape), ('Ctrl++', lambda: self.zoom_by(1.15)),
                                   ('Ctrl+=', lambda: self.zoom_by(1.15)), ('Ctrl+-', lambda: self.zoom_by(1 / 1.15)),
                                   ('Ctrl+0', lambda: self.set_width(self.width_mode)),
                                   ('Right', lambda: self.step_page(1)), ('Left', lambda: self.step_page(-1)),
                                   ('N', lambda: self.moveChapter.emit(1)), ('P', lambda: self.moveChapter.emit(-1)),
                                   ('Home', lambda: self.jump(0)), ('End', lambda: self.jump(self.doc.pageCount() - 1)),
                                   ('Space', lambda: self.scroll_screen(1)), ('Shift+Space', lambda: self.scroll_screen(-1)),
                                   ('PgDown', lambda: self.scroll_screen(1)), ('PgUp', lambda: self.scroll_screen(-1))]:
            shortcut = QShortcut(QKeySequence(sequence), self)
            shortcut.activated.connect(callback)
        self.doc.statusChanged.connect(self.document_ready)

    # ----- chrome -----
    def build_top(self):
        bar = QFrame(self.view)
        bar.setObjectName('readerBar')
        row = QHBoxLayout(bar)
        row.setContentsMargins(14, 8, 14, 8)
        back = QPushButton('←  Biblioteca')
        back.setObjectName('readerGhost')
        back.clicked.connect(self.close)
        row.addWidget(back)
        row.addStretch()
        titles = QVBoxLayout()
        titles.setSpacing(0)
        self.work_title = QLabel('')
        self.work_title.setObjectName('readerSub')
        self.work_title.setAlignment(Qt.AlignmentFlag.AlignCenter)
        titles.addWidget(self.work_title)
        self.title = QLabel('Leitor')
        self.title.setObjectName('readerTitle')
        self.title.setAlignment(Qt.AlignmentFlag.AlignCenter)
        titles.addWidget(self.title)
        row.addLayout(titles)
        row.addStretch()
        self.zoom = QComboBox()
        self.zoom.addItems([name for name, _ in WIDTHS])
        self.zoom.setToolTip('Largura da página (Ctrl + / Ctrl - para ajuste fino, Ctrl+0 volta ao padrão)')
        self.zoom.currentIndexChanged.connect(self.set_width)
        row.addWidget(self.zoom)
        full = QPushButton('⛶')
        full.setObjectName('readerGhost')
        full.setToolTip('Tela cheia (F11)')
        full.clicked.connect(self.toggle_fullscreen)
        row.addWidget(full)
        return bar

    def build_bottom(self):
        bar = QFrame(self.view)
        bar.setObjectName('readerBar')
        row = QHBoxLayout(bar)
        row.setContentsMargins(14, 10, 14, 10)
        row.setSpacing(12)
        previous = QPushButton('‹  Anterior')
        previous.setToolTip('Capítulo anterior (P)')
        previous.clicked.connect(lambda: self.moveChapter.emit(-1))
        row.addWidget(previous)
        self.page_label = QLabel('1 / 1')
        self.page_label.setObjectName('readerPage')
        self.page_label.setAlignment(Qt.AlignmentFlag.AlignCenter)
        row.addWidget(self.page_label)
        self.page_number = QSlider(Qt.Orientation.Horizontal)
        self.page_number.setMinimum(1)
        self.page_number.setMaximum(1)
        self.page_number.setPageStep(1)
        self.page_number.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.page_number.valueChanged.connect(lambda p: self.jump(p - 1))
        row.addWidget(self.page_number, 1)
        self.next_button = QPushButton('Próximo  ›')
        self.next_button.setToolTip('Próximo capítulo (N)')
        self.next_button.clicked.connect(lambda: self.moveChapter.emit(1))
        row.addWidget(self.next_button)
        # Compatibility with code that reads a total label.
        self.total = self.page_label
        self.note = self.page_label
        return bar

    def resizeEvent(self, event):
        super().resizeEvent(event)
        QTimer.singleShot(0, self.place_chrome)
        if self.doc.status() == QPdfDocument.Status.Ready and self.manual_zoom == 0:
            QTimer.singleShot(0, self.apply_width)

    def place_chrome(self):
        width = self.view.width() - (self.view.verticalScrollBar().width() if self.view.verticalScrollBar().isVisible() else 0)
        self.top_bar.setGeometry(0, 0, width, self.top_bar.sizeHint().height())
        height = self.bottom_bar.sizeHint().height()
        self.bottom_bar.setGeometry(0, self.view.height() - height, width, height)
        self.toast.adjustSize()
        self.toast.move((width - self.toast.width()) // 2, self.view.height() - height - self.toast.height() - 18)

    def set_chrome(self, visible):
        if not visible and (self.bottom_bar.underMouse() or self.top_bar.underMouse() or self.zoom.view().isVisible()):
            self.hide_timer.start()
            return
        self.top_bar.setVisible(visible)
        self.bottom_bar.setVisible(visible)
        if visible:
            self.place_chrome()
            self.top_bar.raise_()
            self.bottom_bar.raise_()
            self.hide_timer.start()
        self.view.viewport().setCursor(Qt.CursorShape.ArrowCursor if visible else Qt.CursorShape.BlankCursor)

    def show_toast(self, text, ms=2200):
        self.toast.setText(text)
        self.toast.show()
        self.place_chrome()
        self.toast.raise_()
        self.toast_timer.start(ms)

    def eventFilter(self, watched, event):
        kind = event.type()
        if kind == QEvent.Type.MouseMove:
            if not self.top_bar.isVisible():
                self.set_chrome(True)
            else:
                self.hide_timer.start()
        elif kind == QEvent.Type.MouseButtonRelease and watched is self.view.viewport():
            if event.button() == Qt.MouseButton.LeftButton:
                self.set_chrome(not self.top_bar.isVisible())
        elif kind == QEvent.Type.Wheel and watched is self.view.viewport() and event.modifiers() & Qt.KeyboardModifier.ControlModifier:
            self.zoom_by(1.1 if event.angleDelta().y() > 0 else 1 / 1.1)
            return True
        return super().eventFilter(watched, event)

    # ----- document -----
    def open_chapter(self, chapter):
        self.flush()
        self.end_timer.stop()
        self.restoring = True
        self.chapter = chapter
        self.finished = bool(chapter['is_read'])
        self.cache_origin = chapter['read_page']
        self.doc.close()
        self.view.setDocument(self.doc)
        self.title.setText(chapter['title'])
        self.work_title.setText(chapter.get('manga_title', '') or '')
        self.work_title.setVisible(bool(self.work_title.text()))
        self.next_button.setObjectName('')
        self.next_button.setStyleSheet('')
        self.setWindowTitle(f"{chapter['title']} · Manga Manager")
        self.doc.load(str(Path(chapter['pdf'])))
        if not self.isVisible():
            self.show()
        self.raise_()
        self.activateWindow()
        self.set_chrome(True)

    def document_ready(self, status):
        if status == QPdfDocument.Status.Error:
            self.restoring = False
            self.failure.emit('Não foi possível abrir este PDF. Confira o arquivo ou repita a conversão.')
        elif status == QPdfDocument.Status.Ready and self.chapter:
            self.page_number.blockSignals(True)
            self.page_number.setMaximum(max(1, self.doc.pageCount()))
            self.page_number.blockSignals(False)
            QTimer.singleShot(60, self.restore)

    def base_scale(self):
        screen = self.screen() or QGuiApplication.primaryScreen()
        return (screen.logicalDotsPerInch() if screen else 96) / 72.0

    def width_zoom(self):
        """Zoom factor that gives the page the chosen on-screen width."""
        if not self.doc.pageCount():
            return 1.0
        size = self.doc.pagePointSize(min(max(0, self.view.pageNavigator().currentPage()), self.doc.pageCount() - 1))
        if size.width() <= 0 or size.height() <= 0:
            return 1.0
        available = max(200, self.view.viewport().width() - 4)
        target = WIDTHS[self.width_mode][1]
        if target == -1:
            # Whole page visible (single tall pages are capped so they stay readable).
            width = min(available, (self.view.viewport().height() - 4) * size.width() / size.height())
            width = max(width, min(available, 420))
        elif target == 0:
            width = available
        else:
            width = min(available, target)
        return width / (size.width() * self.base_scale())

    def apply_width(self):
        if self.doc.status() != QPdfDocument.Status.Ready:
            return
        position = self.view.verticalScrollBar().value() / max(1, self.view.verticalScrollBar().maximum())
        page = self.view.pageNavigator().currentPage()
        self.view.setZoomMode(QPdfView.ZoomMode.Custom)
        self.view.setZoomFactor(self.manual_zoom or self.width_zoom())
        if not self.restoring:
            self.restoring = True
            self.view.verticalScrollBar().setValue(round(position * self.view.verticalScrollBar().maximum()))
            if self.view.pageNavigator().currentPage() != page:
                self.view.pageNavigator().jump(page, QPointF())
            self.restoring = False

    def set_width(self, index):
        self.width_mode = max(0, min(index, len(WIDTHS) - 1))
        self.manual_zoom = 0.0
        if self.zoom.currentIndex() != self.width_mode:
            self.zoom.blockSignals(True)
            self.zoom.setCurrentIndex(self.width_mode)
            self.zoom.blockSignals(False)
        self.apply_width()
        self.changed()

    def zoom_by(self, factor):
        self.manual_zoom = max(.15, min(6, (self.manual_zoom or self.view.zoomFactor()) * factor))
        self.apply_width()
        self.show_toast(f'Zoom {round(self.manual_zoom / max(.01, self.width_zoom()) * 100)}%', 900)
        self.changed()

    def restore(self):
        if not self.chapter or not self.doc.pageCount():
            return
        page = min(self.chapter['read_page'], self.doc.pageCount() - 1)
        zoom = self.chapter['read_zoom']
        self.manual_zoom = zoom if zoom > 0 else 0.0
        self.view.setZoomMode(QPdfView.ZoomMode.Custom)
        self.view.setZoomFactor(self.manual_zoom or self.width_zoom())
        self.view.pageNavigator().jump(page, QPointF(self.chapter['read_x'], self.chapter['read_y']))
        if self.chapter.get('read_scroll', 0):
            self.view.verticalScrollBar().setValue(round(self.chapter['read_scroll'] * self.view.verticalScrollBar().maximum()))
        self.restoring = False
        if self.chapter['read_total'] and 0 < page and not self.chapter['is_read']:
            self.show_toast(f'Continuando da página {page + 1}')
        self.changed()

    def jump(self, page):
        if not self.restoring and 0 <= page < self.doc.pageCount():
            self.view.pageNavigator().jump(page, QPointF())

    def step_page(self, delta):
        self.jump(max(0, min(self.doc.pageCount() - 1, self.view.pageNavigator().currentPage() + delta)))

    def scroll_screen(self, direction):
        bar = self.view.verticalScrollBar()
        bar.setValue(bar.value() + direction * int(self.view.viewport().height() * .85))

    def changed(self, *args):
        if self.restoring or not self.chapter or self.doc.status() != QPdfDocument.Status.Ready:
            return
        page = self.view.pageNavigator().currentPage()
        # Qt keeps a render cache by page count, which is expensive for long manhwa pages.
        # Recycle it through public zoom APIs every third page, preserving the view.
        if abs(page - self.cache_origin) >= 3:
            self.cache_origin = page
            position = self.view.verticalScrollBar().value()
            zoom = self.view.zoomFactor()
            self.restoring = True
            self.view.setZoomMode(QPdfView.ZoomMode.FitInView)
            self.view.setZoomMode(QPdfView.ZoomMode.Custom)
            self.view.setZoomFactor(zoom)
            self.view.verticalScrollBar().setValue(position)
            self.restoring = False
        self.page_number.blockSignals(True)
        self.page_number.setValue(page + 1)
        self.page_number.blockSignals(False)
        self.page_label.setText(f'{page + 1} / {self.doc.pageCount()}')
        self.save_timer.start()
        bar = self.view.verticalScrollBar()
        if page == self.doc.pageCount() - 1 and bar.value() >= bar.maximum() - 3:
            if not self.end_timer.isActive():
                self.end_timer.start()
        else:
            self.end_timer.stop()

    def reached_end(self):
        bar = self.view.verticalScrollBar()
        if self.view.pageNavigator().currentPage() == self.doc.pageCount() - 1 and bar.value() >= bar.maximum() - 3:
            self.finished = True
            self.flush()
            self.next_button.setObjectName('readerNext')
            self.next_button.setStyleSheet(READER_STYLE)
            self.set_chrome(True)
            self.show_toast('Capítulo concluído  ·  N para o próximo', 3500)

    def flush(self):
        self.save_timer.stop()
        if self.restoring or not self.chapter or self.doc.status() != QPdfDocument.Status.Ready:
            return
        nav = self.view.pageNavigator()
        location = nav.currentLocation()
        self.progress.emit(dict(cid=self.chapter['id'], page=nav.currentPage(), total=self.doc.pageCount(),
                                x=location.x(), y=location.y(), zoom=self.manual_zoom, finished=self.finished,
                                scroll=self.view.verticalScrollBar().value()/max(1, self.view.verticalScrollBar().maximum())))

    def toggle_fullscreen(self):
        self.showNormal() if self.isFullScreen() else self.showFullScreen()

    def leave_fullscreen(self):
        if self.isFullScreen():
            self.showNormal()

    def escape(self):
        if self.isFullScreen():
            self.showNormal()
        else:
            self.close()

    def closeEvent(self, event):
        self.flush()
        self.end_timer.stop()
        self.hide_timer.stop()
        self.view.setDocument(None)
        self.doc.close()
        self.closed.emit()
        event.accept()
