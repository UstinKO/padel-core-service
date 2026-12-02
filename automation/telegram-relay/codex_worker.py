"""Один процесс на задачу; результат CLI не заменяет GitHub-гейты конвейера."""

import argparse
import ctypes
import fcntl
import os
from pathlib import Path
import signal
import subprocess
import sys
import time

from codex_executor import resumable_workspace, write_status

_children_path = None
_PR_SET_CHILD_SUBREAPER = 36


def enable_descendant_cleanup():
    if sys.platform != 'linux':
        return
    global _children_path
    children = Path('/proc/self/task') / str(os.getpid()) / 'children'
    children.read_text()
    libc = ctypes.CDLL(None, use_errno=True)
    if libc.prctl(_PR_SET_CHILD_SUBREAPER, 1, 0, 0, 0) != 0:
        errno = ctypes.get_errno()
        raise OSError(errno, os.strerror(errno))
    _children_path = children


def stop_process_group(process):
    try:
        if _children_path is not None and process.poll() is not None:
            return
        os.killpg(process.pid, signal.SIGTERM)
        process.wait(timeout=10)
    except (subprocess.TimeoutExpired, ProcessLookupError):
        pass
    finally:
        # На Linux после завершения лидера оставшиеся дочерние процессы
        # переходят worker, даже если выделили свою сессию.
        if _children_path is None or process.returncode is None:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
        process.wait()


def stop_adopted_children():
    while True:
        try:
            finished, _ = os.waitpid(-1, os.WNOHANG)
        except ChildProcessError:
            return
        if finished:
            continue
        try:
            children = [int(value) for value in _children_path.read_text().split()]
        except OSError:
            # Удерживаем lock тестовой БД, пока ядро не подтвердит завершение.
            os.waitpid(-1, 0)
            continue

        for pid in children:
            try:
                finished, _ = os.waitpid(pid, os.WNOHANG)
                if finished:
                    continue
                # PID сохраняется за собственным дочерним процессом до waitpid.
                try:
                    os.kill(pid, signal.SIGKILL)
                except (PermissionError, ProcessLookupError):
                    pass
                os.waitpid(pid, 0)
            except ChildProcessError:
                continue
        if not children:
            # procfs отдаёт снимок, в этот момент потомки могут менять родителя.
            time.sleep(0.01)


def stop_process_tree(process):
    if _children_path is None:
        stop_process_group(process)
        return
    mask = signal.pthread_sigmask(signal.SIG_BLOCK, {signal.SIGTERM, signal.SIGINT})
    try:
        try:
            stop_process_group(process)
        finally:
            stop_adopted_children()
    finally:
        signal.pthread_sigmask(signal.SIG_SETMASK, mask)


def run_process(command, cwd, output, timeout, prompt=None):
    process = subprocess.Popen(command, cwd=cwd, stdin=subprocess.PIPE if prompt is not None else subprocess.DEVNULL,
                               stdout=output, stderr=subprocess.STDOUT, start_new_session=True)
    try:
        process.communicate(input=prompt, timeout=timeout)
    finally:
        stop_process_tree(process)
    if process.returncode:
        raise subprocess.CalledProcessError(process.returncode, command)


def execute(job, repository, timeout, binary, previous_execution_id=None):
    job = Path(job).resolve()
    # Второй уровень защиты общей тестовой БД, независимо от карточек и рестартов relay.
    with (job.parent / 'worker.lock').open('a') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        return execute_locked(job, repository, timeout, binary, previous_execution_id)


def execute_locked(job, repository, timeout, binary, previous_execution_id=None):
    job = Path(job).resolve()
    deadline = time.time() + timeout
    fields = {'workspace_job': job.name, 'previous_execution_id': previous_execution_id, 'stage': 'clone'}
    write_status(job, 'running', deadline=deadline, pid=os.getpid(), **fields)
    try:
        # Этот экземпляр БД заранее создаётся оператором специально для агента.
        # Не допускаем неявного подключения к дефолтной базе приложения.
        if not os.environ.get('DB_URL', '').endswith('_codex_test'):
            raise ValueError('DB_URL должен указывать на отдельную БД с суффиксом _codex_test')
        if previous_execution_id is not None:
            workspace = resumable_workspace(job.parent, previous_execution_id, repository)
            if workspace is None:
                raise ValueError('Предыдущий checkout недоступен для возобновления')
            fields['workspace_job'] = workspace.parent.name
        else:
            workspace = job / 'workspace'
        with (job / 'execution.log').open('ab') as output:
            if previous_execution_id is None:
                run_process(['git', 'clone', '--no-local', '--', repository, str(workspace)],
                            job, output, min(timeout, 300))
            if not (workspace / 'AGENTS.md').is_file() or not (workspace / '.agents/workflows/develop-feature.md').is_file():
                raise ValueError('В рабочей ветке отсутствуют правила Codex')
            if previous_execution_id is None:
                flow = workspace / '.github/bin/release_flow.py'
                base = subprocess.check_output([sys.executable, str(flow), 'active'], cwd=workspace,
                                               text=True, timeout=60).strip()
                run_process(['git', 'switch', '--detach', 'origin/' + base], workspace, output, min(timeout, 60))
            fields['stage'] = 'codex'
            write_status(job, 'running', deadline=deadline, pid=os.getpid(), **fields)
            request = (job / 'prompt.txt').read_text()
            if previous_execution_id is not None:
                request = (
                    'Предыдущий запуск этой же карточки завершился по таймауту. '
                    'Текущий checkout содержит его рабочие изменения. Проверь git status, сохрани правки, '
                    'сверь активную релизную ветку и GitHub-следы этой карточки и продолжи обязательные проверки.\n\n'
                    + request
                )
            prompt = (
                'Ты — доверенный автономный Codex-воркер padel-core-service, режим cloud. '
                'Пользователь поручил полный SDD-конвейер. Прочитай AGENTS.md и '
                '.agents/skills/develop-feature/SKILL.md, выполни протокол '
                '.agents/workflows/develop-feature.md. Восстанавливай контекст из GitHub. '
                'Не отправляй сообщения в Telegram. Не публикуй временные ссылки и секреты. '
                'Для каждого прогона без своей реализации оставь новый pipeline-reply.\n\n'
                + request
            ).encode()
            remaining = max(1, int(deadline - time.time()))
            run_process([binary, 'exec', '--sandbox', 'workspace-write',
                         '--add-dir', str(workspace / '.git'),
                         '-c', 'sandbox_workspace_write.network_access=true', '--json',
                         '--output-last-message', str(job / 'last-message.txt'), '-'],
                        workspace, output, remaining, prompt)
        write_status(job, 'succeeded', **fields)
        return 0
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        # Текст исключения может включать URL с токеном; в статус пишем только тип.
        write_status(job, 'failed', reason=type(error).__name__, **fields)
        return 1


if __name__ == '__main__':
    def interrupted(signum, frame):
        raise InterruptedError('Worker stopped')

    signal.signal(signal.SIGTERM, interrupted)
    signal.signal(signal.SIGINT, interrupted)
    parser = argparse.ArgumentParser()
    parser.add_argument('--job', required=True)
    parser.add_argument('--repository', required=True)
    parser.add_argument('--timeout', type=int, default=6000)
    parser.add_argument('--binary', default='codex')
    parser.add_argument('--previous-execution-id')
    args = parser.parse_args()
    try:
        enable_descendant_cleanup()
    except OSError:
        write_status(args.job, 'failed', reason='DescendantCleanupUnavailable',
                     previous_execution_id=args.previous_execution_id)
        raise SystemExit(1)
    raise SystemExit(execute(args.job, args.repository, args.timeout, args.binary, args.previous_execution_id))
