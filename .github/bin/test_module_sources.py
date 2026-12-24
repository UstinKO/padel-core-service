import tempfile
import unittest
from pathlib import Path

from check_module_sources import check


class ModuleSourcesTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.module = self.root / 'padel-bootstrap'
        self.module.mkdir()
        (self.root / 'pom.xml').write_text('<project><modules><module>padel-bootstrap</module></modules>'
            '<properties><padel.root>${maven.multiModuleProjectDirectory}</padel.root></properties></project>')
        self.pom = self.module / 'pom.xml'
        self.pom.write_text('<project/>')

    def test_module_resource_and_generated_frontend(self):
        self.pom.write_text('<project><build><sourceDirectory>${project.basedir}/src/main/java</sourceDirectory>'
                            '<directory>${padel.root}/target/generated-resources/frontend</directory></build></project>')
        check(self.root)

    def test_root_directory_and_pom_overrides_are_rejected(self):
        (self.root / 'src').mkdir()
        with self.assertRaisesRegex(ValueError, 'Корневой src'):
            check(self.root)
        (self.root / 'src').rmdir()
        for tag, path in [('sourceDirectory', '${padel.root}/src/main/java'),
                          ('directory', '${project.parent.basedir}/src/main/resources'),
                          ('testSourceDirectory', '../src/test/java'), ('source', '${alias}/src/test/js')]:
            with self.subTest(path=path):
                self.pom.write_text(f'<project><properties><alias>${{padel.root}}</alias></properties>'
                                    f'<build><{tag}>{path}</{tag}></build></project>')
                with self.assertRaisesRegex(ValueError, 'возвращает корневой src'):
                    check(self.root)
