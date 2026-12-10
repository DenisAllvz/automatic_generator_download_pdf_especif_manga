"""Google Drive without API: copy PDFs into the folder that Google Drive for desktop syncs.

The official Google Drive app mounts "My Drive" as a local drive (usually G:) or mirrors it to a
folder. Copying a file there is all it takes for Google to upload it, so the app never needs
OAuth, a Google Cloud project or tokens. Files already in the destination are never overwritten
or deleted; comparison uses names and sizes only, so remote files are not downloaded to be read.
"""
import os
import string
from collections import Counter
from pathlib import Path

from app.infrastructure.filesystem import safe_name
from app.services.reading import Reading

DRIVE_NAMES = ('Meu Drive', 'My Drive', 'Mi unidad', 'Mon Drive', 'Mein Ablage', 'Il mio Drive')


class Cancelled(Exception):
    pass


def candidate_roots():
    """Places Google Drive for desktop usually puts "My Drive" on Windows (stream or mirror mode)."""
    roots = []
    if os.name == 'nt':
        for letter in string.ascii_uppercase[3:]:
            roots.extend(Path(f'{letter}:/') / name for name in DRIVE_NAMES)
    home = Path.home()
    roots.extend(home / name for name in DRIVE_NAMES)
    roots.extend(home / 'Google Drive' / name for name in DRIVE_NAMES)
    roots.append(home / 'Google Drive')
    return roots


def detect_drive_root(candidates=None):
    for path in candidates if candidates is not None else candidate_roots():
        try:
            if path.is_dir():
                return path
        except OSError:
            continue
    return None


def drive_names(chapters):
    """Readable PDF names per work: the chapter title, plus the id only when two titles collide."""
    counts = Counter(safe_name(c['title']).casefold() for c in chapters)
    return {c['id']: (f"{safe_name(c['title'])}.pdf" if counts[safe_name(c['title']).casefold()] == 1
                      else f"{safe_name(c['title'])}-{c['id']}.pdf") for c in chapters}


class DriveFolderSync:
    def __init__(self, db, destination, cancel=None):
        self.db = db
        self.destination = Path(destination)
        self.cancel = cancel

    def check_cancel(self):
        if self.cancel is not None and self.cancel.is_set():
            raise Cancelled()

    def plan(self, mid=''):
        """Rows for every local PDF: 'existing', 'missing' or 'conflict' (same name, different size)."""
        mangas = [m for m in self.db.mangas() if not mid or m['id'] == mid]
        reading = Reading(self.db)
        rows = []
        for manga in mangas:
            self.check_cancel()
            chapters = self.db.chapters(manga['id'])
            names = drive_names(chapters)
            folder = self.destination / safe_name(manga['title'], 150)
            try:
                remote = {p.name.casefold(): p.stat().st_size for p in folder.iterdir() if p.suffix.lower() == '.pdf'} if folder.is_dir() else {}
            except OSError:
                remote = {}
            sizes = set(remote.values())
            for chapter in chapters:
                source = reading.pdf(chapter)
                try:
                    if not source.is_file():
                        continue
                    size = source.stat().st_size
                except OSError:
                    continue
                target = folder / names[chapter['id']]
                known = [remote.get(target.name.casefold()), remote.get(source.name.casefold())]
                if size in known or (size in sizes and target.name.casefold() not in remote):
                    status = 'existing'
                elif any(k is not None for k in known):
                    status = 'conflict'
                else:
                    status = 'missing'
                rows.append(dict(cid=chapter['id'], mid=manga['id'], work=manga['title'], chapter=chapter['title'],
                                 path=str(source), target=str(target), size=size, status=status))
        return dict(destination=str(self.destination), mid=mid, rows=rows,
                    existing=sum(r['status'] == 'existing' for r in rows),
                    missing=sum(r['status'] == 'missing' for r in rows),
                    conflicts=sum(r['status'] == 'conflict' for r in rows))

    def send(self, plan, progress=lambda info: None):
        result = dict(uploaded=0, skipped=plan['existing'], conflicts=plan['conflicts'], failed=[], cancelled=False)
        pending = [r for r in plan['rows'] if r['status'] == 'missing']
        for index, row in enumerate(pending, 1):
            try:
                self.check_cancel()
                target = Path(row['target'])
                progress(dict(work=row['work'], chapter=row['chapter'], index=index, count=len(pending)))
                target.parent.mkdir(parents=True, exist_ok=True)
                if target.exists():
                    result['conflicts' if target.stat().st_size != row['size'] else 'skipped'] += 1
                    continue
                temporary = target.with_name(target.name + '.part')
                try:
                    with open(row['path'], 'rb') as source, open(temporary, 'wb') as output:
                        while block := source.read(1024 * 1024):
                            self.check_cancel()
                            output.write(block)
                    if temporary.stat().st_size != row['size']:
                        raise OSError('Cópia incompleta.')
                    os.replace(temporary, target)
                finally:
                    if temporary.exists():
                        temporary.unlink()
                result['uploaded'] += 1
            except Cancelled:
                result['cancelled'] = True
                break
            except OSError as exc:
                result['failed'].append(dict(work=row['work'], chapter=row['chapter'], error=str(exc)))
        return result
