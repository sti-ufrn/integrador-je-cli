#!/usr/bin/env python3
"""Coordena comandos que usam os diretórios de build deste checkout."""
from contextlib import contextmanager
import fcntl
import os
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
LOCK = ROOT / '.quality/state/build.lock'
FD_ENV = 'INTEGRADOR_JE_BUILD_LOCK_FD'
PID_ENV = 'INTEGRADOR_JE_MAVEN_GUARD_PID'


class BuildBusy(Exception):
    """Outra execução já está usando os artefatos locais."""


def inherited_fds():
    """Retorna o descritor herdado quando ele corresponde ao lock deste checkout."""
    try:
        fd = int(os.environ.get(FD_ENV, ''))
        if fd <= 2 or os.fstat(fd).st_ino != LOCK.stat().st_ino:
            return ()
        if os.fstat(fd).st_dev != LOCK.stat().st_dev:
            return ()
        fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        return (fd,)
    except (ValueError, OSError):
        return ()


@contextmanager
def acquire():
    """Mantém a posse até o processo e seus filhos terminarem de usar o build."""
    inherited = inherited_fds()
    if inherited:
        yield inherited[0]
        return
    LOCK.parent.mkdir(parents=True, exist_ok=True)
    fd = os.open(LOCK, os.O_CREAT | os.O_RDWR | getattr(os, 'O_NOFOLLOW', 0), 0o600)
    try:
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError as error:
            raise BuildBusy from error
        previous = os.environ.get(FD_ENV)
        os.set_inheritable(fd, True)
        os.environ[FD_ENV] = str(fd)
        try:
            yield fd
        finally:
            if previous is None:
                os.environ.pop(FD_ENV, None)
            else:
                os.environ[FD_ENV] = previous
    finally:
        os.close(fd)


def main():
    if len(sys.argv) < 3 or sys.argv[1] != '--':
        print('Uso: build_lock.py -- comando [argumentos...]', file=sys.stderr)
        return 2
    try:
        with acquire():
            os.environ[PID_ENV] = str(os.getpid())
            os.execvp(sys.argv[2], sys.argv[2:])
    except BuildBusy:
        print('Outro build ou gate está em execução neste projeto. Aguarde e tente novamente.', file=sys.stderr)
        return 75


if __name__ == '__main__':
    sys.exit(main())
