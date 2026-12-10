"""Drive jobs stay off the GUI thread and never overlap or touch reader state."""
import threading
import time
from pathlib import Path
from PySide6.QtCore import QObject, Signal, QTimer
from PySide6.QtWidgets import QFileDialog
from app.infrastructure.filesystem import atomic_json
from app.services.drive_folder import DriveFolderSync, detect_drive_root
from app.ui.drive import DrivePanel
from app.ui.workers import Job


class DriveController(QObject):
    progress = Signal(object)

    def __init__(self, owner):
        super().__init__(owner)
        self.owner = owner
        self.panel = DrivePanel(owner.settings)
        self.cancel = threading.Event()
        self.busy = False
        self.retry_at = 0
        self.detector = detect_drive_root
        self.progress.connect(self.panel.set_progress)
        self.panel.action.connect(self.action)
        self.panel.optionsChanged.connect(self.save_options)
        self.auto_timer = QTimer(self)
        self.auto_timer.setInterval(60000)
        self.auto_timer.timeout.connect(self.auto_sync)
        self.auto_timer.start()
        self.detect()

    @property
    def connected(self):
        return bool(self.owner.settings.drive_local_folder)

    def detect(self):
        root = self.detector()
        self.panel.set_root(root)
        if root and not self.owner.settings.drive_local_folder:
            # Sensible default: a "Mangás" folder at the top of My Drive.
            self.set_folder(str(Path(root) / 'Mangás'), announce=False)
        return root

    def set_folder(self, path, announce=True):
        settings = self.owner.settings
        settings.drive_local_folder = path
        self.panel.folder.setText(path)
        self.panel.invalidate()
        self.save_options()
        if announce:
            self.panel.summary.setText('Pasta escolhida. Clique em Conferir para ver o que falta enviar.')

    def save_options(self):
        settings = self.owner.settings
        settings.drive_manga_id = self.panel.works.currentData() or ''
        settings.drive_auto = self.panel.automatic.isChecked()
        try:
            settings.save(self.owner.data_root / 'settings.json')
        except (OSError, ValueError) as exc:
            self.panel.summary.setText(str(exc))

    def run(self, function, done=None):
        if self.busy:
            return
        self.busy = True
        self.cancel.clear()
        self.panel.set_busy(True)
        self.panel.summary.setText('Conferindo os PDFs…')
        job = Job(function, self.owner)
        self.owner.jobs.append(job)
        if done:
            job.result.connect(done)
        def error(message):
            self.panel.invalidate()
            self.panel.summary.setText(message)
            self.retry_at = time.monotonic() + 300
        job.error.connect(error)
        def finished():
            self.busy = False
            self.panel.set_busy(False)
            self.owner.jobs.remove(job)
        job.finished.connect(finished)
        job.finished.connect(job.deleteLater)
        job.start()

    def action(self, action):
        if action == 'cancel':
            self.cancel.set()
            self.panel.summary.setText('Cancelando… os PDFs já copiados ficam no Drive.')
            return
        if self.busy:
            return
        if action == 'detect':
            root = self.detect()
            self.panel.summary.setText('Google Drive encontrado.' if root else 'Ainda não encontrei o Google Drive para computador.')
        elif action == 'choose':
            start = self.panel.folder.text() or str(self.panel.root or Path.home())
            path = QFileDialog.getExistingDirectory(self.owner, 'Pasta do Google Drive para os mangás', start)
            if path:
                self.set_folder(str(Path(path)))
        elif action == 'check':
            self.check()
        elif action == 'send' and self.panel.plan:
            self.send(self.panel.plan)

    def service(self):
        return DriveFolderSync(self.owner.db, self.owner.settings.drive_local_folder, self.cancel)

    def check(self, mid=None):
        if not self.connected:
            self.panel.summary.setText('Escolha a pasta do Drive primeiro.')
            return
        self.save_options()
        work = (self.panel.works.currentData() or '') if mid is None else mid
        self.run(lambda: self.service().plan(work), self.panel.set_plan)

    def send_work(self, mid):
        """From the library: select the work, check and copy what is missing in one go."""
        index = self.panel.works.findData(mid)
        if index >= 0:
            self.panel.works.setCurrentIndex(index)
        if not self.connected:
            self.panel.summary.setText('Escolha a pasta do Drive para enviar esta obra.')
            return
        self.sync(mid)

    def send(self, plan):
        def work():
            service = self.service()
            result = service.send(plan, self.emit_progress)
            return result, None if result['cancelled'] else service.plan(plan['mid'])
        self.run(work, self.finished_send)

    def sync(self, mid):
        def work():
            service = self.service()
            result = service.send(service.plan(mid), self.emit_progress)
            return result, None if result['cancelled'] else service.plan(mid)
        self.run(work, self.finished_send)

    def emit_progress(self, value):
        self.progress.emit(value)

    def finished_send(self, outcome):
        result, fresh = outcome
        try:
            atomic_json(self.owner.data_root / 'logs' / 'drive' / 'last_sync.json', result)
        except OSError:
            pass
        if fresh:
            self.panel.set_plan(fresh)
        else:
            self.panel.invalidate()
        prefix = 'Cancelado. ' if result['cancelled'] else ''
        failed = f" · {len(result['failed'])} falhas: {result['failed'][0]['error']}" if result['failed'] else ''
        self.panel.summary.setText(prefix + f"{result['uploaded']} PDFs copiados para o Drive · {result['skipped']} já estavam lá{failed}")

    def auto_sync(self):
        settings = self.owner.settings
        if self.busy or not settings.drive_auto or not self.connected or time.monotonic() < self.retry_at:
            return
        if not Path(settings.drive_local_folder).parent.exists():
            return
        self.sync(settings.drive_manga_id)

    def stop(self):
        self.auto_timer.stop()
        self.cancel.set()
