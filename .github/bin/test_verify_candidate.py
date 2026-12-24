import itertools
import os
from pathlib import Path
import re
import subprocess
import textwrap
import unittest


WORKFLOW = (Path(__file__).resolve().parents[1] / 'workflows/verify-candidate.yml').read_text()


def job(name):
    return re.search(rf'^  {name}:\n(.*?)(?=^  [a-z][a-z-]*:|\Z)', WORKFLOW, re.M | re.S).group(1)


def script(name):
    return textwrap.dedent(job(name).split('        run: |\n', 1)[1])


class CandidateWorkflowTest(unittest.TestCase):
    def test_selects_layout_with_trusted_workflow_checkout(self):
        version = job('version')
        self.assertIn('ref: ${{ github.workflow_sha }}', version)
        self.assertIn('path: ci-control', version)
        self.assertIn('path: candidate', version)
        self.assertIn('fetch-depth: 0', version)
        self.assertIn('ci-control/.github/bin/candidate_layout.py --source candidate --revision "$REF"', version)

    def test_preserves_current_and_historical_full_ci(self):
        self.assertIn('uses: ./.github/workflows/pr-check.yml', job('current'))
        for name, revision in {
            'integrations': '22ccdd78fc5aa48d7886220255243690f31fa584',
            'web': '2c8a50231e0b928e00cc9da41e6b407e3de9017e',
            'split': 'edfd44095400f801fb08b448aceb675fb0b434d3',
            'previous': '19595037c82359cea0fc41999234736709c1293b',
        }.items():
            self.assertIn(f'@{revision}', job(name))

    def test_barrier_requires_selected_ci_and_version_success_only(self):
        stages = ['CURRENT', 'INTEGRATIONS', 'WEB', 'SPLIT', 'PREVIOUS']
        layouts = ['current', 'integrations', 'web', 'split', 'legacy']
        cases = {
            layout: tuple('success' if index == selected else 'skipped' for index in range(len(stages)))
            for selected, layout in enumerate(layouts)
        }
        for layout, expected in cases.items():
            for values in itertools.product(['success', 'failure', 'skipped', 'cancelled'], repeat=len(stages)):
                result = subprocess.run(['bash', '-eo', 'pipefail', '-c', script('result')],
                                        env={**os.environ, 'VERSION': 'success', 'LAYOUT': layout,
                                             **dict(zip(stages, values))},
                                        capture_output=True)
                self.assertEqual(result.returncode == 0, values == expected, (layout, values))
            for version in ['failure', 'skipped', 'cancelled']:
                result = subprocess.run(['bash', '-eo', 'pipefail', '-c', script('result')],
                                        env={**os.environ, 'VERSION': version, 'LAYOUT': layout,
                                             **dict(zip(stages, expected))},
                                        capture_output=True)
                self.assertNotEqual(result.returncode, 0)
        result = subprocess.run(['bash', '-eo', 'pipefail', '-c', script('result')],
                                env={**os.environ, 'VERSION': 'success', 'LAYOUT': 'unknown',
                                     'CURRENT': 'skipped', 'INTEGRATIONS': 'skipped', 'WEB': 'skipped', 'SPLIT': 'skipped', 'PREVIOUS': 'success'},
                                capture_output=True)
        self.assertNotEqual(result.returncode, 0)

    def test_package_and_requested_revision_are_forwarded(self):
        for name in ['current', 'integrations', 'web', 'split', 'previous']:
            for key in ['ref', 'release_package']:
                self.assertIn(f'{key}: ${{{{ inputs.{key} }}}}', job(name))
        for name in ['current', 'integrations', 'web', 'split']:
            for key in ['merge_pr', 'release_pr']:
                self.assertIn(f'{key}: ${{{{ inputs.{key} }}}}', job(name))
        for name in ['current', 'integrations', 'web', 'split', 'previous']:
            for key in ['package_id', 'bundle_sha256', 'runner_sha256']:
                self.assertIn(f'jobs.{name}.outputs.{key}', WORKFLOW)
        self.assertIn('needs: [version, current, integrations, web, split, previous]', job('result'))
        self.assertIn('if: always()', job('result'))


if __name__ == '__main__':
    unittest.main()
