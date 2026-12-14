import itertools
import os
from pathlib import Path
import re
import subprocess
import tempfile
import textwrap
import unittest


WORKFLOW = (Path(__file__).resolve().parents[1] / 'workflows/verify-candidate.yml').read_text()


def job(name):
    return re.search(rf'^  {name}:\n(.*?)(?=^  [a-z][a-z-]*:|\Z)', WORKFLOW, re.M | re.S).group(1)


def script(name):
    return textwrap.dedent(job(name).split('        run: |\n', 1)[1])


class CandidateWorkflowTest(unittest.TestCase):
    def select(self, paths, revision=None):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'README').write_text('fixture')
            for path in paths:
                target = root / path
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text('fixture')
            subprocess.run(['git', 'init', '-q'], cwd=root, check=True)
            subprocess.run(['git', 'add', '.'], cwd=root, check=True)
            subprocess.run(['git', '-c', 'user.name=Test', '-c', 'user.email=test@example.invalid',
                            'commit', '-qm', 'fixture'], cwd=root, check=True)
            sha = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=root, text=True).strip()
            output = root / 'outputs'
            result = subprocess.run(['bash', '-eo', 'pipefail', '-c', script('version')], cwd=root,
                                    env={**os.environ, 'REF': sha if revision is None else revision,
                                         'GITHUB_OUTPUT': str(output)}, capture_output=True, text=True)
            return result.returncode, output.read_text() if output.exists() else ''

    def test_old_hotfix_selects_full_split_ci(self):
        self.assertEqual(self.select(['.github/bin/ci-build-files.sh']), (0, 'layout=split\n'))
        self.assertIn('@edfd44095400f801fb08b448aceb675fb0b434d3', job('split'))

    def test_web_candidate_selects_current_ci(self):
        self.assertEqual(self.select(['.github/bin/ci-build-files.sh', '.github/bin/check-web-artifact.py',
                                      'padel-web/pom.xml']), (0, 'layout=web\n'))
        self.assertIn('uses: ./.github/workflows/pr-check.yml', job('current'))

    def test_legacy_candidate_keeps_original_full_ci(self):
        self.assertEqual(self.select([]), (0, 'layout=legacy\n'))
        self.assertIn('@19595037c82359cea0fc41999234736709c1293b', job('previous'))

    def test_missing_required_web_checker_never_downgrades_ci(self):
        for paths in [['padel-web/pom.xml'], ['padel-web/pom.xml', '.github/bin/ci-build-files.sh'],
                      ['.github/bin/check-web-artifact.py'],
                      ['.github/bin/check-web-artifact.py', '.github/bin/ci-build-files.sh']]:
            with self.subTest(paths=paths):
                self.assertNotEqual(self.select(paths)[0], 0)

    def test_wrong_or_non_sha_ref_is_rejected(self):
        for revision in ['master', 'a' * 40, '', 'short']:
            with self.subTest(revision=revision):
                self.assertNotEqual(self.select(['.github/bin/ci-build-files.sh'], revision)[0], 0)

    def test_barrier_requires_selected_ci_and_version_success_only(self):
        cases = {'web': ('success', 'skipped', 'skipped'),
                 'split': ('skipped', 'success', 'skipped'),
                 'legacy': ('skipped', 'skipped', 'success')}
        for layout, expected in cases.items():
            for values in itertools.product(['success', 'failure', 'skipped', 'cancelled'], repeat=3):
                result = subprocess.run(['bash', '-eo', 'pipefail', '-c', script('result')],
                                        env={**os.environ, 'VERSION': 'success', 'LAYOUT': layout,
                                             **dict(zip(['CURRENT', 'SPLIT', 'PREVIOUS'], values))},
                                        capture_output=True)
                self.assertEqual(result.returncode == 0, values == expected, (layout, values))
            for version in ['failure', 'skipped', 'cancelled']:
                result = subprocess.run(['bash', '-eo', 'pipefail', '-c', script('result')],
                                        env={**os.environ, 'VERSION': version, 'LAYOUT': layout,
                                             **dict(zip(['CURRENT', 'SPLIT', 'PREVIOUS'], expected))},
                                        capture_output=True)
                self.assertNotEqual(result.returncode, 0)
        result = subprocess.run(['bash', '-eo', 'pipefail', '-c', script('result')],
                                env={**os.environ, 'VERSION': 'success', 'LAYOUT': 'unknown',
                                     'CURRENT': 'skipped', 'SPLIT': 'skipped', 'PREVIOUS': 'success'},
                                capture_output=True)
        self.assertNotEqual(result.returncode, 0)

    def test_package_and_requested_revision_are_forwarded(self):
        for name in ['current', 'split', 'previous']:
            for key in ['ref', 'release_package']:
                self.assertIn(f'{key}: ${{{{ inputs.{key} }}}}', job(name))
        for key in ['merge_pr', 'release_pr']:
            self.assertIn(f'{key}: ${{{{ inputs.{key} }}}}', job('split'))
        for key in ['package_id', 'bundle_sha256', 'runner_sha256']:
            self.assertIn(f'jobs.split.outputs.{key}', WORKFLOW)
        self.assertIn('needs: [version, current, split, previous]', job('result'))
        self.assertIn('if: always()', job('result'))


if __name__ == '__main__':
    unittest.main()
