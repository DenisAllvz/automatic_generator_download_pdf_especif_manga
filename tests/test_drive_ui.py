"""Google Drive through the synced folder of Google Drive for desktop (no API, no OAuth)."""
from pathlib import Path
import threading
import pytest
from PIL import Image
from tests.test_ui import window, qt_app, spin
from app.services.export import export_chapter, pdf_target
from app.services.drive_folder import DriveFolderSync, detect_drive_root, drive_names


@pytest.fixture
def configured(window, tmp_path):
    chapter = window.db.query('SELECT * FROM chapters')[0]
    folder = Path(chapter['folder'])
    folder.mkdir(parents=True)
    Image.new('RGB', (40, 80), 'teal').save(folder / 'page.png')
    export_chapter(folder, pdf_target(chapter), 'pdf')
    drive = tmp_path / 'G' / 'Meu Drive'
    drive.mkdir(parents=True)
    window.drive.detector = lambda: drive
    window.drive.owner.settings.drive_local_folder = ''
    window.drive.detect()
    from app.ui.main_window import PAGE_DRIVE
    window.show_page(PAGE_DRIVE)
    return window, drive


def test_detects_drive_and_defaults_to_mangas_folder(configured):
    window, drive = configured
    assert window.drive.panel.root == drive
    assert window.settings.drive_local_folder == str(drive / 'Mangás')
    assert 'drive_local_folder' in (window.data_root / 'settings.json').read_text(encoding='utf-8')


def test_check_and_send_copy_only_missing_once(configured, qt_app):
    window, drive = configured
    panel = window.drive.panel
    panel.check.click()
    spin(qt_app, lambda: not window.jobs)
    assert panel.plan['missing'] == 1 and panel.table.rowCount() == 1
    panel.send.click()
    spin(qt_app, lambda: not window.jobs)
    copied = list((drive / 'Mangás').rglob('*.pdf'))
    assert len(copied) == 1 and copied[0].read_bytes().startswith(b'%PDF')
    assert not list((drive / 'Mangás').rglob('*.part'))
    assert panel.plan['missing'] == 0 and panel.plan['existing'] == 1
    assert not panel.send.isEnabled()
    assert (window.data_root / 'logs/drive/last_sync.json').is_file()
    assert not window.error_messages


def test_existing_renamed_copy_is_recognised_and_conflicts_preserved(window, tmp_path):
    chapter = window.db.query('SELECT * FROM chapters')[0]
    folder = Path(chapter['folder'])
    folder.mkdir(parents=True)
    Image.new('RGB', (40, 80), 'teal').save(folder / 'page.png')
    source = pdf_target(chapter)
    export_chapter(folder, source, 'pdf')
    manga = window.db.query('SELECT * FROM mangas WHERE id=?', (chapter['manga_id'],))[0]
    destination = tmp_path / 'drive'
    sync = DriveFolderSync(window.db, destination)
    name = drive_names(window.db.chapters(manga['id']))[chapter['id']]
    work = destination / Path(sync.plan()['rows'][0]['target']).parent.name
    work.mkdir(parents=True)
    (work / name).write_bytes(b'%PDF-different')
    plan = sync.plan()
    assert plan['conflicts'] == 1 and plan['missing'] == 0
    assert sync.send(plan)['uploaded'] == 0
    assert (work / name).read_bytes() == b'%PDF-different'
    (work / name).unlink()
    (work / 'renomeado pelo usuario.pdf').write_bytes(source.read_bytes())
    assert sync.plan()['existing'] == 1


def test_automatic_sync_copies_new_pdfs(configured, qt_app):
    window, drive = configured
    window.drive.panel.automatic.setChecked(True)
    assert window.settings.drive_auto
    window.drive.auto_sync()
    spin(qt_app, lambda: not window.jobs)
    assert len(list((drive / 'Mangás').rglob('*.pdf'))) == 1


def test_cancel_keeps_destination_clean(window, tmp_path):
    chapter = window.db.query('SELECT * FROM chapters')[0]
    folder = Path(chapter['folder'])
    folder.mkdir(parents=True)
    Image.new('RGB', (40, 80), 'teal').save(folder / 'page.png')
    export_chapter(folder, pdf_target(chapter), 'pdf')
    cancel = threading.Event()
    sync = DriveFolderSync(window.db, tmp_path / 'drive', cancel)
    plan = sync.plan()
    cancel.set()
    result = sync.send(plan)
    assert result['cancelled'] and not list((tmp_path / 'drive').rglob('*.pdf'))


def test_detect_returns_first_existing_candidate(tmp_path):
    assert detect_drive_root([tmp_path / 'nope', tmp_path]) == tmp_path
    assert detect_drive_root([tmp_path / 'nope']) is None
