"""Локальный запуск Codex в отдельном checkout без блокировки Telegram polling."""

import fcntl
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import time
from typing import Optional
import uuid


def write_status(job, state, **fields):
    target = Path(job) / 'status.json'
    temporary = target.with_suffix('.tmp')
    temporary.write_text(json.dumps({'state': state, 'updated_at': time.time(), **fields}))
    temporary.replace(target)


@dataclass(frozen=True)
class ExecutionDetails:
    timed_out: bool = False
    resumable: bool = False
    activity_at: Optional[float] = None
    recorded: bool = False


def valid_id(execution_id):
    return isinstance(execution_id, str) and re.fullmatch(r'[a-f0-9]{32}', execution_id) is not None


def job_directory(spool, execution_id):
    if not valid_id(execution_id):
        return None
    job = spool / execution_id
    return job if not job.is_symlink() and job.is_dir() else None


def read_job_json(job, filename):
    path = job / filename
    try:
        if path.is_symlink():
            return {}
        data = json.loads(path.read_text())
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def timed_out(data):
    return data.get('state') == 'failed' and data.get('reason') == 'TimeoutExpired'


def resumable_workspace(spool, execution_id, repository):
    job = job_directory(spool, execution_id)
    if job is None:
        return None
    data = read_job_json(job, 'status.json')
    if not timed_out(data) or data.get('stage') not in (None, 'codex'):
        return None

    # Старые задания хранят checkout в собственном workspace. У повторных
    # запусков ссылка сразу указывает на первичный каталог и не удлиняет цепочку.
    workspace_job_id = data.get('workspace_job', execution_id)
    workspace_job = job_directory(spool, workspace_job_id)
    if workspace_job is None:
        return None
    if workspace_job != job:
        original = read_job_json(workspace_job, 'status.json')
        if (not timed_out(original) or original.get('stage') not in (None, 'codex')
                or original.get('workspace_job', workspace_job_id) != workspace_job_id):
            return None

    workspace = workspace_job / 'workspace'
    git_dir = workspace / '.git'
    try:
        if git_dir.resolve(strict=True) != git_dir or not git_dir.is_dir():
            return None
        # У checkout, прерванного до окончания clone, index ещё отсутствует.
        markers = (git_dir / 'HEAD', git_dir / 'config', git_dir / 'index',
                   workspace / 'AGENTS.md', workspace / '.agents/workflows/develop-feature.md')
        if not all(path.resolve(strict=True) == path and path.is_file() for path in markers):
            return None
        git_env = {key: value for key, value in os.environ.items() if not key.startswith('GIT_')}
        git_env.update(GIT_CONFIG_NOSYSTEM='1', GIT_CONFIG_GLOBAL=os.devnull)
        git = ['git', '-C', str(workspace)]
        options = dict(stderr=subprocess.DEVNULL, env=git_env, text=True, timeout=5)
        origin = subprocess.check_output(git + ['config', '--file', str(git_dir / 'config'),
                                                '--get', 'remote.origin.url'], **options)
        root, _ = subprocess.check_output(git + ['rev-parse', '--show-toplevel', '--verify', 'HEAD^{commit}'],
                                          **options).splitlines()
        if origin.rstrip('\n') != repository or Path(root) != workspace:
            return None
    except (OSError, RuntimeError, subprocess.SubprocessError, ValueError):
        return None
    return workspace


class CodexExecutor:
    def __init__(self, spool, repository, timeout=6000, binary='codex', phase_six_timeout=10800):
        self.spool = Path(spool).expanduser().resolve()
        self.repository = repository
        self.timeout = int(timeout)
        self.phase_six_timeout = int(phase_six_timeout)
        self.binary = binary
        if self.timeout < 60:
            raise ValueError('CODEX_TIMEOUT_SECONDS должен быть не меньше 60')
        if self.phase_six_timeout < 60:
            raise ValueError('Таймаут Codex для фазы 6 должен быть не меньше 60 секунд')

    def launch(self, text, execution_id=None):
        return self._launch(text, execution_id or uuid.uuid4().hex, self.timeout)

    def launch_phase_six(self, text, execution_id, previous_execution_id=None):
        if previous_execution_id is not None and (
                not valid_id(previous_execution_id) or previous_execution_id == execution_id):
            return 'error', 'некорректный идентификатор предыдущего исполнения', None
        return self._launch(text, execution_id, self.phase_six_timeout, previous_execution_id, phase_six=True)

    def _launch(self, text, execution_id, timeout, previous_execution_id=None, phase_six=False):
        if not valid_id(execution_id):
            return 'error', 'некорректный идентификатор исполнения', None
        if not text.strip() or len(text) > 65536:
            return 'error', 'пустая задача или превышен лимит 65536 символов', None
        if not shutil.which(self.binary):
            return 'error', 'Codex CLI не установлен на воркере', None
        if not self.repository:
            return 'error', 'не задан CODEX_REPOSITORY', None
        self.spool.mkdir(parents=True, exist_ok=True, mode=0o700)
        with (self.spool / 'dispatch.lock').open('a') as lock:
            fcntl.flock(lock, fcntl.LOCK_EX)
            return self._launch_locked(text, execution_id, timeout, previous_execution_id, phase_six)

    def _launch_locked(self, text, execution_id, timeout, previous_execution_id, phase_six):
        job = self.spool / execution_id
        if job.is_symlink():
            return 'error', 'некорректный каталог исполнения', None
        if job.exists():
            # Ключ записан в SQLite до запуска. После сбоя relay принимаем тот же запуск,
            # включая уже завершившийся, а не создаём второй процесс.
            data = read_job_json(job, 'status.json')
            if data.get('previous_execution_id') != previous_execution_id:
                return 'error', 'ключ уже связан с другим исполнением', None
            state = self.status(execution_id)
            if state == 'failed' and not (phase_six and timed_out(data)):
                return 'error', 'предыдущее исполнение завершилось с ошибкой; нужен явный перезапуск', None
            return 'ok', {'execution_id': execution_id, 'session_url': ''}, None
        # Учитываем процессы всех заданий, даже если GitHub уже перевёл карточку в answered/done.
        for previous in self.spool.iterdir():
            if not previous.is_symlink() and previous.is_dir() and valid_id(previous.name):
                if self.status(previous.name) in ('accepted', 'running'):
                    return 'retry', 'предыдущий процесс Codex ещё работает', 5
        workspace_job = execution_id
        if previous_execution_id is not None:
            workspace = resumable_workspace(self.spool, previous_execution_id, self.repository)
            if workspace is None:
                return 'error', 'предыдущий checkout недоступен для возобновления', None
            workspace_job = workspace.parent.name
        fields = {'workspace_job': workspace_job, 'previous_execution_id': previous_execution_id}
        process = None
        try:
            self.spool.mkdir(parents=True, exist_ok=True, mode=0o700)
            job.mkdir(mode=0o700)
            (job / 'prompt.txt').write_text(text)
            write_status(job, 'accepted', deadline=time.time() + timeout + 120, **fields)
            # Не передаём Telegram-токен и shared secret в среду дочернего агента.
            env = worker_environment()
            if phase_six:
                env["PADEL_PHASE_SIX"] = "1"
            command = [sys.executable, str(Path(__file__).with_name('codex_worker.py')),
                       '--job', str(job), '--repository', self.repository,
                       '--timeout', str(timeout), '--binary', self.binary]
            if previous_execution_id is not None:
                command.extend(['--previous-execution-id', previous_execution_id])
            with (job / 'worker.log').open('ab') as log:
                process = subprocess.Popen(command, stdin=subprocess.DEVNULL, stdout=log, stderr=log,
                                           start_new_session=True, env=env)
                (job / 'launcher.json').write_text(json.dumps({'pid': process.pid}))
        except OSError as error:
            if process is not None:
                # Процесс уже запущен: сбой записи launcher.json не означает отказ запуска.
                # Сам worker запишет running/pid; прежний ключ не допускает второго запуска.
                return 'ok', {'execution_id': job.name, 'session_url': ''}, None
            if job.exists():
                write_status(job, 'failed', reason=type(error).__name__, **fields)
            return 'error', f'не удалось запустить воркер ({type(error).__name__})', None
        return 'ok', {'execution_id': job.name, 'session_url': ''}, None

    def status(self, execution_id):
        job = job_directory(self.spool, execution_id)
        if job is None:
            return 'failed'
        data = read_job_json(job, 'status.json')
        state = data.get('state', 'failed')
        if state not in ('accepted', 'running'):
            return state
        pid = data.get('pid') or read_job_json(job, 'launcher.json').get('pid')
        if type(pid) is not int or pid <= 0:
            deadline = data.get('deadline', 0)
            return state if isinstance(deadline, (float, int)) and time.time() < deadline else 'failed'
        try:
            try:
                completed, _ = os.waitpid(pid, os.WNOHANG)
                if completed:
                    return 'failed'
            except ChildProcessError:
                pass  # После рестарта relay этот worker уже не наш непосредственный потомок.
            os.kill(pid, 0)
        except ProcessLookupError:
            return 'failed'
        except PermissionError:
            pass
        # Пока worker жив, сохраняем слот. Терминальный статус пишется после
        # остановки процессов, а повторный запуск разделяет тот же worker.lock.
        return state

    def details(self, execution_id) -> ExecutionDetails:
        job = job_directory(self.spool, execution_id)
        if job is None:
            return ExecutionDetails()
        activity_at = None
        try:
            journal = (job / 'execution.log').lstat()
            if stat.S_ISREG(journal.st_mode):
                activity_at = journal.st_mtime
        except OSError:
            pass
        data = read_job_json(job, 'status.json')
        timeout = timed_out(data)
        resumable = timeout and resumable_workspace(self.spool, execution_id, self.repository) is not None
        recorded = data.get('state') in ('accepted', 'running', 'succeeded', 'failed')
        return ExecutionDetails(timeout, resumable, activity_at, recorded)


def worker_environment():
    names = {
        'PATH', 'HOME', 'USER', 'LANG', 'LC_ALL', 'TMPDIR', 'CODEX_HOME',
        'XDG_CONFIG_HOME', 'XDG_CACHE_HOME', 'JAVA_HOME', 'PNPM_HOME',
        'PLAYWRIGHT_BROWSERS_PATH', 'SSH_AUTH_SOCK', 'GH_TOKEN', 'GITHUB_TOKEN',
        'DB_URL', 'DB_USERNAME', 'DB_PASSWORD', 'CI',
    }
    env = {name: value for name, value in os.environ.items() if name in names}
    env['SPRING_PROFILES_ACTIVE'] = 'cloud'
    # Не направлять тестовые логи в реальные сервисы, даже при ошибке сетевой настройки.
    # Даже тестовый appender Logback может обращаться к URL при отключённой метрике.
    env['LOKI_ENABLED'] = 'false'
    env['LOKI_URL'] = 'http://127.0.0.1:1/loki/api/v1/push'
    env['SERVER_ADDRESS'] = '127.0.0.1'
    env['SERVER_PORT'] = '18080'
    env['PYTHONUNBUFFERED'] = '1'
    return env
