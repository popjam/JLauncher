import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name('fresh.sh')
ENV = {**os.environ, 'GIT_AUTHOR_NAME': 't', 'GIT_AUTHOR_EMAIL': 't@t', 'GIT_COMMITTER_NAME': 't', 'GIT_COMMITTER_EMAIL': 't@t'}
ENV.pop('TAMA_STALE_OK', None)


class Fresh(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.git('.', 'init', '-q', '-b', 'main', 'upstream')
        self.commit('upstream', 'one')
        self.git('.', 'clone', '-q', 'upstream', 'tama')

    def git(self, folder, *args):
        return subprocess.run(['git', *args], cwd=self.root / folder, env=ENV, check=True, capture_output=True, text=True).stdout.strip()

    def commit(self, folder, text):
        (self.root / folder / 'file').write_text(text)
        self.git(folder, 'add', '.')
        self.git(folder, 'commit', '-qm', text)

    def run_script(self, **env):
        return subprocess.run([SCRIPT, self.root / 'tama', 'main'], env={**ENV, **env}, capture_output=True, text=True)

    def test_an_up_to_date_checkout_passes_with_its_own_work(self):
        self.commit('tama', 'mine')
        (self.root / 'tama/file').write_text('unfinished')
        self.assertEqual(self.run_script().returncode, 0)

    def test_a_clean_checkout_behind_is_updated(self):
        self.commit('upstream', 'two')
        self.assertEqual(self.run_script().returncode, 0)
        self.assertEqual((self.root / 'tama/file').read_text(), 'two')

    def test_a_checkout_with_unfinished_work_behind_is_refused_and_left_alone(self):
        self.commit('upstream', 'two')
        (self.root / 'tama/file').write_text('unfinished')
        result = self.run_script()
        self.assertEqual(result.returncode, 1)
        self.assertIn('1 commits behind', result.stderr)
        self.assertEqual((self.root / 'tama/file').read_text(), 'unfinished')
        self.assertEqual(self.run_script(TAMA_STALE_OK='1').returncode, 0)

    def test_other_commits_behind_are_refused(self):
        self.commit('tama', 'mine')
        self.commit('upstream', 'two')
        self.assertEqual(self.run_script().returncode, 1)

    def test_offline_compares_with_the_last_known_state(self):
        (self.root / 'upstream').rename(self.root / 'gone')
        self.assertEqual(self.run_script().returncode, 0)


if __name__ == '__main__':
    unittest.main()
