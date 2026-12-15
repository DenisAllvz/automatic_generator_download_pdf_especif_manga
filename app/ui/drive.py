"""Google Drive page: pick the synced Drive folder, preview what is missing and copy it."""
from collections import defaultdict
from PySide6.QtCore import Qt, Signal, QUrl
from PySide6.QtGui import QDesktopServices
from PySide6.QtWidgets import (QWidget, QVBoxLayout, QHBoxLayout, QLabel, QPushButton, QLineEdit,
    QComboBox, QCheckBox, QTableWidget, QTableWidgetItem, QHeaderView, QAbstractItemView,
    QProgressBar, QFrame)

DOWNLOAD_URL = 'https://www.google.com/drive/download/'


def grid(headers):
    table = QTableWidget(0, len(headers))
    table.setHorizontalHeaderLabels(headers)
    table.horizontalHeader().setSectionResizeMode(QHeaderView.ResizeMode.ResizeToContents)
    table.horizontalHeader().setSectionResizeMode(0, QHeaderView.ResizeMode.Stretch)
    table.verticalHeader().hide()
    table.verticalHeader().setDefaultSectionSize(38)
    table.setShowGrid(False)
    table.setEditTriggers(QAbstractItemView.EditTrigger.NoEditTriggers)
    table.setSelectionMode(QAbstractItemView.SelectionMode.NoSelection)
    table.setFocusPolicy(Qt.FocusPolicy.NoFocus)
    table.setVerticalScrollMode(QAbstractItemView.ScrollMode.ScrollPerPixel)
    return table


class DrivePanel(QWidget):
    action = Signal(str)
    optionsChanged = Signal()

    def __init__(self, settings):
        super().__init__()
        self.setObjectName('page')
        self.busy = False
        self.plan = None
        self.root = None
        layout = QVBoxLayout(self)
        layout.setContentsMargins(28, 22, 28, 18)
        layout.setSpacing(14)
        title = QLabel('Google Drive')
        title.setObjectName('heading')
        layout.addWidget(title)
        caption = QLabel('Seus PDFs vão para uma pasta do Google Drive e aparecem no celular ou tablet. '
                         'Usa o app oficial Google Drive para computador: sem senha, sem chave e sem configurar nada no Google Cloud.')
        caption.setObjectName('caption')
        caption.setWordWrap(True)
        layout.addWidget(caption)

        self.status_card = QFrame()
        self.status_card.setObjectName('card')
        status = QHBoxLayout(self.status_card)
        status.setContentsMargins(18, 14, 18, 14)
        status.setSpacing(14)
        texts = QVBoxLayout()
        texts.setSpacing(2)
        self.account = QLabel('Procurando o Google Drive para computador…')
        self.account.setObjectName('sectionTitle')
        self.account.setTextFormat(Qt.TextFormat.PlainText)
        texts.addWidget(self.account)
        self.account_hint = QLabel()
        self.account_hint.setObjectName('caption')
        self.account_hint.setWordWrap(True)
        texts.addWidget(self.account_hint)
        status.addLayout(texts, 1)
        self.install = QPushButton('Baixar o Google Drive')
        self.install.clicked.connect(lambda: QDesktopServices.openUrl(QUrl(DOWNLOAD_URL)))
        status.addWidget(self.install)
        self.detect = QPushButton('Procurar de novo')
        self.detect.clicked.connect(lambda: self.action.emit('detect'))
        status.addWidget(self.detect)
        layout.addWidget(self.status_card)

        destination_card = QFrame()
        destination_card.setObjectName('card')
        body = QVBoxLayout(destination_card)
        body.setContentsMargins(18, 14, 18, 14)
        body.setSpacing(10)
        label = QLabel('Pasta de destino no Drive')
        label.setObjectName('sectionTitle')
        body.addWidget(label)
        row = QHBoxLayout()
        self.folder = QLineEdit(settings.drive_local_folder)
        self.folder.setReadOnly(True)
        self.folder.setPlaceholderText('Escolha uma pasta dentro de "Meu Drive"')
        row.addWidget(self.folder, 1)
        self.choose = QPushButton('Escolher pasta…')
        self.choose.clicked.connect(lambda: self.action.emit('choose'))
        row.addWidget(self.choose)
        self.open_folder = QPushButton('Abrir')
        self.open_folder.clicked.connect(self.open_local)
        row.addWidget(self.open_folder)
        body.addLayout(row)
        options = QHBoxLayout()
        self.works = QComboBox()
        self.works.setSizeAdjustPolicy(QComboBox.SizeAdjustPolicy.AdjustToMinimumContentsLengthWithIcon)
        self.works.setMinimumContentsLength(22)
        self.works.addItem('Todas as obras', '')
        self.wanted_mid = settings.drive_manga_id
        self.works.currentIndexChanged.connect(self.changed)
        options.addWidget(self.works)
        self.automatic = QCheckBox('Copiar PDFs novos automaticamente')
        self.automatic.setChecked(settings.drive_auto)
        self.automatic.toggled.connect(lambda checked: self.optionsChanged.emit())
        options.addWidget(self.automatic)
        options.addStretch()
        body.addLayout(options)
        hint = QLabel('Cada obra ganha uma subpasta com os capítulos. Nada é apagado nem substituído no Drive.')
        hint.setObjectName('faint')
        hint.setWordWrap(True)
        body.addWidget(hint)
        layout.addWidget(destination_card)

        actions = QHBoxLayout()
        self.summary = QLabel('Escolha a pasta e clique em Conferir.')
        self.summary.setTextFormat(Qt.TextFormat.PlainText)
        self.summary.setWordWrap(True)
        actions.addWidget(self.summary, 1)
        self.check = QPushButton('Conferir')
        self.check.clicked.connect(lambda: self.action.emit('check'))
        actions.addWidget(self.check)
        self.send = QPushButton('Enviar ao Drive')
        self.send.setObjectName('primary')
        self.send.clicked.connect(lambda: self.action.emit('send'))
        actions.addWidget(self.send)
        self.cancel = QPushButton('Cancelar')
        self.cancel.setObjectName('ghost')
        self.cancel.clicked.connect(lambda: self.action.emit('cancel'))
        actions.addWidget(self.cancel)
        layout.addLayout(actions)
        self.progress = QProgressBar()
        self.progress.setRange(0, 100)
        self.progress.hide()
        layout.addWidget(self.progress)
        self.table = grid(['Obra', 'PDFs no computador', 'Já no Drive', 'Faltam', 'Diferentes'])
        layout.addWidget(self.table, 1)
        self.update_buttons()

    def set_root(self, root):
        self.root = root
        if root:
            self.account.setText('Google Drive para computador encontrado')
            self.account_hint.setText(f'Seu Drive está em {root}. Tudo que for copiado para lá é enviado pelo próprio Google.')
        else:
            self.account.setText('Google Drive para computador não encontrado')
            self.account_hint.setText('Instale o app oficial, entre com sua conta e clique em Procurar de novo. '
                                      'Se o seu Drive estiver em outro lugar, escolha a pasta manualmente.')
        self.install.setVisible(not root)
        self.update_buttons()

    def set_mangas(self, mangas):
        signature = [(m['id'], m['title']) for m in mangas]
        if getattr(self, 'mangas', None) == signature:
            return
        self.mangas = signature
        selected = self.works.currentData() or self.wanted_mid
        self.works.blockSignals(True)
        self.works.clear()
        self.works.addItem('Todas as obras', '')
        for mid, title in signature:
            self.works.addItem(title, mid)
        self.works.setCurrentIndex(max(0, self.works.findData(selected)))
        self.works.blockSignals(False)

    def changed(self, *args):
        self.wanted_mid = self.works.currentData() or ''
        self.invalidate()
        self.optionsChanged.emit()

    def invalidate(self, *args):
        self.plan = None
        self.table.setRowCount(0)
        self.update_buttons()

    def update_buttons(self):
        ready = bool(self.folder.text()) and not self.busy
        for widget in (self.choose, self.detect, self.works, self.automatic):
            widget.setEnabled(not self.busy)
        self.check.setEnabled(ready)
        self.send.setEnabled(ready and bool(self.plan and self.plan['missing']))
        self.send.setText(f"Enviar {self.plan['missing']} PDFs" if self.plan and self.plan['missing'] else 'Enviar ao Drive')
        self.cancel.setVisible(self.busy)
        self.open_folder.setEnabled(bool(self.folder.text()))

    def set_busy(self, busy):
        self.busy = busy
        self.progress.setVisible(busy)
        self.progress.setRange(0, 0 if busy else 100)
        self.update_buttons()

    def set_progress(self, info):
        if isinstance(info, str):
            self.summary.setText(info)
        else:
            self.summary.setText(f"Copiando {info['index']} de {info['count']}: {info['work']} · {info['chapter']}")
            self.progress.setRange(0, info['count'])
            self.progress.setValue(info['index'] - 1)

    def set_plan(self, plan):
        self.plan = plan
        if not plan['rows']:
            self.summary.setText('Nenhum PDF pronto no computador ainda.')
        elif plan['missing']:
            self.summary.setText(f"{plan['missing']} PDFs ainda não estão no Drive · {plan['existing']} já estão lá"
                                 + (f" · {plan['conflicts']} com mesmo nome e conteúdo diferente (preservados)" if plan['conflicts'] else ''))
        else:
            self.summary.setText(f"Tudo certo: os {plan['existing']} PDFs já estão no Drive.")
        totals = defaultdict(lambda: defaultdict(int))
        for row in plan['rows']:
            totals[row['work']]['local'] += 1
            totals[row['work']][row['status']] += 1
        self.table.setRowCount(len(totals))
        for i, (name, count) in enumerate(totals.items()):
            for j, text in enumerate((name, count['local'], count['existing'], count['missing'], count['conflict'])):
                item = QTableWidgetItem(str(text))
                if j:
                    item.setTextAlignment(Qt.AlignmentFlag.AlignCenter)
                self.table.setItem(i, j, item)
        self.update_buttons()

    def open_local(self):
        if self.folder.text():
            QDesktopServices.openUrl(QUrl.fromLocalFile(self.folder.text()))
