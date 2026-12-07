import json
import os
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile
import time
import unittest
from unittest.mock import patch

from codex_executor import CodexExecutor, ExecutionDetails, worker_environment, write_status
from codex_worker import execute, run_process
import engine as E
from test_engine import FakeTelegram


class CodexExecutorTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.spool = Path(self.temp.name).resolve()
        self.executor = CodexExecutor(self.spool, 'https://github.com/example/project.git')

    def test_launch_keeps_prompt_out_of_process_arguments_and_secrets_out_of_environment(self):
        with patch.dict(os.environ, {'TELEGRAM_BOT_TOKEN': 'private-bot-token',
                                     'PIPELINE_SHARED_SECRET': 'private-secret', 'GH_TOKEN': 'writer'}), \
             patch('codex_executor.shutil.which', return_value='/bin/codex'), \
             patch('codex_executor.subprocess.Popen') as spawn:
            spawn.return_value.pid = os.getpid()
            outcome, payload, _ = self.executor.launch('задача с временной приватной ссылкой')
        self.assertEqual(outcome, 'ok')
        job = self.spool / payload['execution_id']
        self.assertEqual((job / 'prompt.txt').read_text(), 'задача с временной приватной ссылкой')
        self.assertEqual(job.stat().st_mode & 0o777, 0o700)
        self.assertNotIn('задача', ' '.join(spawn.call_args.args[0]))
        env = spawn.call_args.kwargs['env']
        self.assertNotIn('TELEGRAM_BOT_TOKEN', env)
        self.assertNotIn('PIPELINE_SHARED_SECRET', env)
        self.assertEqual(env['GH_TOKEN'], 'writer')
        self.assertEqual(env['LOKI_ENABLED'], 'false')
        self.assertEqual(env['LOKI_URL'], 'http://127.0.0.1:1/loki/api/v1/push')
        self.assertEqual(env['SERVER_ADDRESS'], '127.0.0.1')
        self.assertEqual(env['SERVER_PORT'], '18080')
        self.assertEqual(self.executor.status(payload['execution_id']), 'accepted')

    def test_missing_cli_and_oversized_prompt_fail_without_starting_a_process(self):
        with patch('codex_executor.shutil.which', return_value=None), patch('codex_executor.subprocess.Popen') as spawn:
            self.assertEqual(self.executor.launch('task')[0], 'error')
            self.assertEqual(self.executor.launch('x' * 65537)[0], 'error')
        spawn.assert_not_called()

    def test_deadline_and_path_traversal_are_failures(self):
        job = self.spool / ('a' * 32)
        job.mkdir()
        write_status(job, 'running', deadline=time.time() - 1)
        self.assertEqual(self.executor.status(job.name), 'failed')
        self.assertEqual(self.executor.status('../secret'), 'failed')

    def test_live_worker_keeps_slot_after_deadline(self):
        job = self.spool / ('b' * 32)
        job.mkdir()
        write_status(job, 'running', deadline=time.time() - 1, pid=os.getpid())
        self.assertEqual(self.executor.status(job.name), 'running')
        with patch('codex_executor.shutil.which', return_value='/bin/codex'), \
             patch('codex_executor.subprocess.Popen') as spawn:
            self.assertEqual(self.executor.launch('next task')[0], 'retry')
        spawn.assert_not_called()

    def test_unexpected_worker_exit_is_reaped_and_releases_slot(self):
        job = self.spool / ('d' * 32)
        job.mkdir()
        process = subprocess.Popen(['/bin/sh', '-c', 'exit 1'])
        write_status(job, 'running', deadline=time.time() + 60, pid=process.pid)
        deadline = time.time() + 2
        while time.time() < deadline and self.executor.status(job.name) != 'failed':
            time.sleep(0.01)
        self.assertEqual(self.executor.status(job.name), 'failed')
        process.poll()

    def test_same_execution_key_never_spawns_twice_even_after_success(self):
        key = 'c' * 32
        with patch('codex_executor.shutil.which', return_value='/bin/codex'), \
             patch('codex_executor.subprocess.Popen') as spawn:
            spawn.return_value.pid = os.getpid()
            self.assertEqual(self.executor.launch('task', key)[0], 'ok')
            self.assertEqual(self.executor.launch('task', key)[0], 'ok')
            write_status(self.spool / key, 'succeeded')
            self.assertEqual(self.executor.launch('task', key)[0], 'ok')
        self.assertEqual(spawn.call_count, 1)

    def create_saved_workspace(self, key):
        job = self.spool / key
        workspace = job / 'workspace'
        (workspace / '.agents/workflows').mkdir(parents=True)
        (workspace / 'AGENTS.md').write_text('rules')
        (workspace / '.agents/workflows/develop-feature.md').write_text('protocol')
        env = {name: value for name, value in os.environ.items() if not name.startswith('GIT_')}
        env.update(GIT_CONFIG_NOSYSTEM='1', GIT_CONFIG_GLOBAL=os.devnull)
        git = ['git', '-C', str(workspace)]
        for args in (['init', '-q'], ['add', '.'],
                     ['-c', 'user.name=Test', '-c', 'user.email=test@example.com', 'commit', '-qm', 'initial'],
                     ['remote', 'add', 'origin', self.executor.repository]):
            subprocess.run(git + args, check=True, stdout=subprocess.DEVNULL, env=env)
        return job, workspace

    def test_phase_budget_and_idempotent_recovery_of_timed_out_launch(self):
        key = 'a' * 32
        executor = CodexExecutor(self.spool, 'repository', timeout=60, phase_six_timeout=10800)
        with patch('codex_executor.shutil.which', return_value='/bin/codex'), \
             patch('codex_executor.subprocess.Popen') as spawn:
            spawn.return_value.pid = os.getpid()
            self.assertEqual(executor.launch_phase_six('task', key)[0], 'ok')
            command = spawn.call_args.args[0]
            self.assertEqual(command[command.index('--timeout') + 1], '10800')
            job = self.spool / key
            (job / 'launcher.json').unlink()
            write_status(job, 'failed', reason='TimeoutExpired', stage='clone')
            self.assertEqual(executor.launch_phase_six('task', key), (
                'ok', {'execution_id': key, 'session_url': ''}, None
            ))
            self.assertEqual(executor.launch('task', key)[0], 'error')
        self.assertEqual(spawn.call_args.kwargs['env']['PADEL_PHASE_SIX'], '1')
        spawn.assert_called_once()

    def test_legacy_timeout_exposes_only_activity_number_and_valid_checkout(self):
        job, workspace = self.create_saved_workspace('a' * 32)
        write_status(job, 'failed', reason='TimeoutExpired')
        # PID мог перейти к другому процессу после завершения рабочего.
        (job / 'launcher.json').write_text(json.dumps({'pid': os.getpid()}))
        journal = job / 'execution.log'
        journal.write_text('private prompt and output')
        os.utime(journal, (100, 100))
        self.assertEqual(self.executor.details(job.name), ExecutionDetails(True, True, 100.0, recorded=True))
        write_status(job, 'failed', reason='TimeoutExpired', stage='clone')
        self.assertEqual(self.executor.details(job.name), ExecutionDetails(True, False, 100.0, recorded=True))
        write_status(job, 'failed', reason='TimeoutExpired', stage='codex')
        (workspace / '.git' / 'index').unlink()
        self.assertEqual(self.executor.details(job.name), ExecutionDetails(True, False, 100.0, recorded=True))
        self.assertEqual(self.executor.details('../secret'), ExecutionDetails())

    def test_retry_rejects_live_job_and_foreign_workspace(self):
        original, _ = self.create_saved_workspace('a' * 32)
        write_status(original, 'running', pid=os.getpid(), deadline=time.time() - 1)
        self.assertEqual(self.executor.details(original.name), ExecutionDetails(recorded=True))
        with patch('codex_executor.shutil.which', return_value='/bin/codex'):
            self.assertEqual(self.executor.launch_phase_six('task', 'b' * 32, original.name)[0], 'retry')
            write_status(original, 'failed', reason='TimeoutExpired')
            other, _ = self.create_saved_workspace('c' * 32)
            write_status(other, 'failed', reason='TimeoutExpired', workspace_job='../foreign')
            self.assertEqual(self.executor.launch_phase_six('task', 'b' * 32, other.name)[0], 'error')
            self.assertEqual(self.executor.launch_phase_six('task', 'b' * 32, '../foreign')[0], 'error')
            wrong_repository = CodexExecutor(self.spool, 'other-repository')
            self.assertEqual(wrong_repository.launch_phase_six('task', 'b' * 32, original.name)[0], 'error')
        self.assertFalse((self.spool / ('b' * 32)).exists())

    def test_retry_launch_passes_previous_id_and_deduplicates_same_key(self):
        original, workspace = self.create_saved_workspace('a' * 32)
        write_status(original, 'failed', reason='TimeoutExpired')
        key = 'b' * 32
        with patch('codex_executor.shutil.which', return_value='/bin/codex'), \
             patch('codex_executor.resumable_workspace', return_value=workspace), \
             patch('codex_executor.subprocess.Popen') as spawn:
            spawn.return_value.pid = os.getpid()
            self.assertEqual(self.executor.launch_phase_six('resume', key, original.name)[0], 'ok')
            self.assertEqual(self.executor.launch_phase_six('resume', key, original.name)[0], 'ok')
            self.assertEqual(self.executor.launch_phase_six('resume', key, 'c' * 32)[0], 'error')
        spawn.assert_called_once()
        command = spawn.call_args.args[0]
        self.assertEqual(command[command.index('--previous-execution-id') + 1], original.name)
        accepted = json.loads((self.spool / key / 'status.json').read_text())
        self.assertEqual(accepted['workspace_job'], original.name)
        self.assertEqual(accepted['previous_execution_id'], original.name)

    def test_worker_resumes_same_checkout_and_new_logs_after_each_timeout(self):
        original, workspace = self.create_saved_workspace('a' * 32)
        write_status(original, 'failed', reason='TimeoutExpired')
        (workspace / 'draft').write_text('unfinished changes')
        (original / 'execution.log').write_text('old log')
        last = original
        for prefix in ('b', 'c'):
            job = self.spool / (prefix * 32)
            job.mkdir()
            (job / 'prompt.txt').write_text('resume')
            with patch.dict(os.environ, {'DB_URL': 'jdbc:postgresql://localhost/worker_codex_test'}), \
                 patch('codex_worker.run_process', side_effect=subprocess.TimeoutExpired('codex', 60)) as run:
                self.assertEqual(execute(job, self.executor.repository, 60, 'codex', last.name), 1)
            run.assert_called_once()
            command, cwd, _, _, prompt = run.call_args.args
            self.assertEqual(command[:2], ['codex', 'exec'])
            self.assertEqual(cwd, workspace)
            self.assertIn(str(workspace / '.git'), command)
            self.assertIn(str(job / 'last-message.txt'), command)
            self.assertIn(b'resume', prompt)
            outcome = json.loads((job / 'status.json').read_text())
            self.assertEqual(outcome['stage'], 'codex')
            self.assertEqual(outcome['workspace_job'], original.name)
            self.assertEqual(outcome['previous_execution_id'], last.name)
            self.assertTrue(self.executor.details(job.name).resumable)
            self.assertTrue((job / 'execution.log').exists())
            self.assertFalse((job / 'workspace').exists())
            last = job
        self.assertEqual((workspace / 'draft').read_text(), 'unfinished changes')
        self.assertEqual((original / 'execution.log').read_text(), 'old log')

    def test_worker_reports_clone_timeout_without_reusable_workspace(self):
        job = self.spool / ('a' * 32)
        job.mkdir()
        with patch.dict(os.environ, {'DB_URL': 'jdbc:postgresql://localhost/worker_codex_test'}), \
             patch('codex_worker.run_process', side_effect=subprocess.TimeoutExpired('git', 60)) as run:
            self.assertEqual(execute(job, self.executor.repository, 60, 'codex'), 1)
        run.assert_called_once()
        details = self.executor.details(job.name)
        self.assertTrue(details.timed_out)
        self.assertFalse(details.resumable)

    @unittest.skipUnless(sys.platform == 'linux', 'усыновление процессов доступно на Linux')
    def test_worker_reaps_escaped_session_before_reporting_timeout(self):
        original, workspace = self.create_saved_workspace('a' * 32)
        write_status(original, 'failed', reason='TimeoutExpired')
        job = self.spool / ('b' * 32)
        job.mkdir()
        (job / 'prompt.txt').write_text('resume')
        binary = self.spool / 'fake-codex'
        binary.write_text(
            f'#!{sys.executable}\n'
            'from pathlib import Path\n'
            'import subprocess, sys, time\n'
            'subprocess.Popen([sys.executable, "-c", '
            '"from pathlib import Path; import os, time; '
            'Path(\\"detached.pid\\").write_text(str(os.getpid())); time.sleep(20)"], start_new_session=True)\n'
            'time.sleep(20)\n'
        )
        binary.chmod(0o700)
        worker = Path(__file__).with_name('codex_worker.py')
        env = dict(os.environ, DB_URL='jdbc:postgresql://localhost/worker_codex_test')
        unrelated = subprocess.Popen([sys.executable, '-c', 'import time; time.sleep(20)'], start_new_session=True)
        try:
            result = subprocess.run(
                [sys.executable, str(worker), '--job', str(job), '--repository', self.executor.repository,
                 '--binary', str(binary), '--timeout', '2', '--previous-execution-id', original.name],
                env=env, timeout=15, capture_output=True, text=True,
            )
            self.assertEqual(result.returncode, 1, result.stderr)
            pid = int((workspace / 'detached.pid').read_text())
            self.assertFalse(Path(f'/proc/{pid}').exists())
            self.assertIsNone(unrelated.poll())
            self.assertTrue(self.executor.details(job.name).resumable)
        finally:
            unrelated.terminate()
            unrelated.wait(timeout=5)

    def test_worker_refuses_implicit_application_database(self):
        with patch.dict(os.environ, {'DB_URL': 'jdbc:postgresql://localhost/player_padel_db'}), \
             patch('codex_worker.run_process') as run:
            self.assertEqual(execute(self.spool, 'repository', 60, 'codex'), 1)
        run.assert_not_called()
        self.assertEqual(json.loads((self.spool / 'status.json').read_text())['state'], 'failed')

    def test_worker_uses_clean_checkout_and_real_codex_exit_code(self):
        (self.spool / 'prompt.txt').write_text('request')
        commands = []

        def run(command, cwd, output, timeout, prompt=None):
            commands.append((command, prompt))
            if command[:2] == ['git', 'clone']:
                workspace = Path(command[-1])
                (workspace / '.agents/workflows').mkdir(parents=True)
                (workspace / 'AGENTS.md').write_text('rules')
                (workspace / '.agents/workflows/develop-feature.md').write_text('protocol')
            elif command[0] != 'git':
                raise subprocess.CalledProcessError(1, command)

        with patch.dict(os.environ, {'DB_URL': 'jdbc:postgresql://localhost/worker_codex_test'}), \
             patch('codex_worker.subprocess.check_output', return_value='realese-2026.12.7'), \
             patch('codex_worker.run_process', side_effect=run):
            self.assertEqual(execute(self.spool, 'repository', 60, 'codex'), 1)
        self.assertEqual(commands[0][0][:3], ['git', 'clone', '--no-local'])
        self.assertEqual(commands[1][0], ['git', 'switch', '--detach', 'origin/realese-2026.12.7'])
        self.assertIn('--sandbox', commands[2][0])
        self.assertIn('workspace-write', commands[2][0])
        self.assertEqual(commands[2][0][commands[2][0].index('--add-dir') + 1],
                         str(self.spool.resolve() / 'workspace' / '.git'))
        self.assertIn(b'request', commands[2][1])
        self.assertEqual(json.loads((self.spool / 'status.json').read_text())['state'], 'failed')

    def test_process_timeout_stops_own_child(self):
        with (self.spool / 'process.log').open('wb') as output:
            with self.assertRaises(subprocess.TimeoutExpired):
                run_process(['/bin/sh', '-c', 'sleep 30'], self.spool, output, 0.05)

    def test_process_timeout_kills_descendant_ignoring_sigterm(self):
        pid_file = self.spool / 'descendant.pid'
        command = ['/bin/sh', '-c', 'sh -c \'trap "" TERM; sleep 30\' & echo $! > "$1"; wait',
                   'test', str(pid_file)]
        with (self.spool / 'tree.log').open('wb') as output:
            with self.assertRaises(subprocess.TimeoutExpired):
                run_process(command, self.spool, output, 0.15)
        pid = int(pid_file.read_text())
        result = subprocess.run(['ps', '-p', str(pid), '-o', 'stat='], capture_output=True, text=True)
        self.assertTrue(not result.stdout.strip() or result.stdout.strip().startswith('Z'), result.stdout)


class WorkerEngineTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.store = E.Store(str(Path(self.temp.name) / 'engine.db'))
        self.addCleanup(self.store.db.close)
        self.tg = FakeTelegram()
        self.state = 'running'
        self.launches = []

        def fire(text):
            self.launches.append(text)
            return 'ok', {'execution_id': 'job', 'session_url': ''}, None

        self.engine = E.Engine(E.EngineConfig(repo='example/repo', max_parallel=1), self.store,
                               E.Telegram(self.tg.send, self.tg.edit), None, fire, lambda: False,
                               execution_status=lambda _: self.state)

    def test_worker_failure_reaches_card_and_releases_slot_without_github(self):
        first = self.engine.submit('architect', 'User', 'first')
        second = self.engine.submit('architect', 'User', 'second')
        self.assertEqual(self.store.get(second)['status'], E.QUEUED)
        self.state = 'failed'
        self.engine.tick()
        self.assertEqual(self.store.get(first)['status'], E.FAILED)
        self.assertEqual(self.store.get(second)['status'], E.RUNNING)
        self.assertIn('ошибкой', self.tg.edits[first][0])

    def test_successful_cli_exit_is_not_successful_deployment(self):
        task = self.engine.submit('architect', 'User', 'task')
        self.state = 'succeeded'
        self.engine.tick()
        self.assertEqual(self.store.get(task)['status'], E.RUNNING)

    def test_repair_waits_for_previous_execution_to_exit(self):
        task = self.engine.submit('architect', 'User', 'task')
        self.store.update(task, status=E.QUEUED)
        self.engine.tick()
        self.assertEqual(len(self.launches), 1)
        self.state = 'succeeded'
        self.engine.tick()
        self.assertEqual(len(self.launches), 2)

    def test_old_database_migrates_without_losing_task(self):
        path = str(Path(self.temp.name) / 'legacy.db')
        old = sqlite3.connect(path)
        old.executescript(E.SCHEMA.replace('    execution_id TEXT,\n', '').replace('    launch_key TEXT,\n', ''))
        old.execute("INSERT INTO tasks (id,role,orig_text,next_text,status,created_at,updated_at) VALUES (1,'architect','request','request','queued',1,1)")
        old.commit()
        old.close()
        migrated = E.Store(path)
        self.addCleanup(migrated.db.close)
        self.assertEqual(migrated.get(1)['orig_text'], 'request')
        self.assertIsNone(migrated.get(1)['execution_id'])
        self.assertIsNone(migrated.get(1)['launch_key'])

    def test_crash_after_spawn_resumes_same_execution_key(self):
        executor = CodexExecutor(Path(self.temp.name) / 'jobs', 'repository')
        self.engine.launch_execution = executor.launch
        original_update = self.store.update

        def update(task_id, **fields):
            if fields.get('status') == E.RUNNING:
                raise RuntimeError('simulated relay crash after spawn')
            original_update(task_id, **fields)

        with patch('codex_executor.shutil.which', return_value='/bin/codex'), \
             patch('codex_executor.subprocess.Popen') as spawn:
            spawn.return_value.pid = os.getpid()
            with patch.object(self.store, 'update', side_effect=update):
                with self.assertRaises(RuntimeError):
                    self.engine.submit('architect', 'User', 'task')
            task = self.store.active()[0]
            self.assertEqual(task['status'], E.QUEUED)
            self.assertIsNotNone(task['launch_key'])
            self.engine.tick()
        self.assertEqual(spawn.call_count, 1)
        self.assertEqual(self.store.get(task['id'])['status'], E.RUNNING)

    def test_answered_card_does_not_allow_overlapping_processes(self):
        executor = CodexExecutor(Path(self.temp.name) / 'jobs', 'repository')
        self.engine.launch_execution = executor.launch
        with patch('codex_executor.shutil.which', return_value='/bin/codex'), \
             patch('codex_executor.subprocess.Popen') as spawn:
            spawn.return_value.pid = os.getpid()
            first = self.engine.submit('architect', 'User', 'first')
            self.store.update(first, status=E.ANSWERED)
            second = self.engine.submit('architect', 'User', 'second')
        self.assertEqual(spawn.call_count, 1)
        self.assertEqual(self.store.get(second)['status'], E.QUEUED)


if __name__ == '__main__':
    unittest.main()
