import importlib.util
import io
from pathlib import Path
import tempfile
import unittest
import zipfile


spec = importlib.util.spec_from_file_location('web_artifact', Path(__file__).with_name('check-web-artifact.py'))
web = importlib.util.module_from_spec(spec)
spec.loader.exec_module(web)


class WebResourceOwnershipTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.source = {'padel-web': {'templates/a.html': b'html', 'i18n/messages.properties': b'text',
                                    'static/js/form.js': b'script'},
                       'padel-integrations': {'templates/email/one.html': b'mail'},
                       'padel-bootstrap': {'static/app/index.html': b'expo', 'META-INF/spring.factories': b'factory'}}
        self.misplaced_metadata = False
        for module, files in self.source.items():
            for path, data in files.items():
                target = self.root / module / 'src/main/resources' / path
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
        self.source['padel-bootstrap']['static/web/index.html'] = b'generated'

    def verify(self):
        archive = self.root / 'boot.jar'
        with zipfile.ZipFile(archive, 'w') as boot:
            for module, files in self.source.items():
                if module == 'padel-bootstrap':
                    for path, data in files.items():
                        if path in web.BOOT_METADATA and not self.misplaced_metadata:
                            boot.writestr(path, data)
                        else:
                            boot.writestr('BOOT-INF/classes/' + path, data)
                else:
                    content = io.BytesIO()
                    with zipfile.ZipFile(content, 'w') as nested:
                        for path, data in files.items():
                            nested.writestr(path, data)
                    boot.writestr('BOOT-INF/lib/' + module + '-1.jar', content.getvalue())
        with zipfile.ZipFile(archive) as boot:
            web.check_ui_resources(boot, self.root)

    def test_reads_sources_in_owned_modules_and_accepts_generated_spa(self):
        self.verify()

    def test_rejects_boot_metadata_outside_packaged_meta_inf(self):
        self.misplaced_metadata = True
        with self.assertRaisesRegex(ValueError, 'метаданных'):
            self.verify()

    def test_detects_duplicate_missing_and_modified_resource(self):
        self.source['padel-bootstrap']['templates/a.html'] = b'html'
        with self.assertRaisesRegex(ValueError, 'владелец|повтор'):
            self.verify()
        del self.source['padel-bootstrap']['templates/a.html']
        del self.source['padel-web']['static/js/form.js']
        with self.assertRaisesRegex(ValueError, 'отсутствуют'):
            self.verify()
        self.source['padel-web']['static/js/form.js'] = b'stale'
        with self.assertRaisesRegex(ValueError, 'отличается'):
            self.verify()
