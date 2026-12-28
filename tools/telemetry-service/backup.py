"""Consistent SQLite snapshot or restore-to-new-file. Never overwrites an existing file."""
import os
import sqlite3
import sys
from contextlib import closing
from pathlib import Path


def clear_live_presence(snapshot):
    """Routine snapshots keep statistics, never the short-lived online registry."""
    if snapshot.execute("SELECT 1 FROM sqlite_master WHERE type='table' AND name='presence'").fetchone():
        snapshot.execute('DELETE FROM presence')
        snapshot.commit()


def copy_database(source, target):
    source, target = Path(source).resolve(), Path(target).resolve()
    if not source.is_file():
        raise ValueError('Source database does not exist')
    fd = os.open(target, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    os.close(fd)
    try:
        with closing(sqlite3.connect(source.as_uri() + '?mode=ro', uri=True)) as original, closing(sqlite3.connect(target)) as snapshot:
            original.backup(snapshot)
            if snapshot.execute('PRAGMA integrity_check').fetchone()[0] != 'ok':
                raise ValueError('Database integrity check failed')
    except Exception:
        target.unlink(missing_ok=True)
        raise


if __name__ == '__main__':
    if len(sys.argv) != 3:
        raise SystemExit('Usage: python3 backup.py source.sqlite3 new-file.sqlite3')
    copy_database(sys.argv[1], sys.argv[2])
    print('Consistent database copy created; identity salt and admin credential must be preserved separately')
