import importlib.util
import io
from pathlib import Path
import tempfile
import unittest
import zipfile


spec = importlib.util.spec_from_file_location('storage_artifact', Path(__file__).with_name('check-persistence-artifact.py'))
storage = importlib.util.module_from_spec(spec)
spec.loader.exec_module(storage)


class StorageClientOwnershipTest(unittest.TestCase):
    def setUp(self):
        required = {**storage.SOLO_ROSTER_PORTS, **storage.CONDUCT_CLIENT_CONTRACTS, **storage.PAYMENT_CLIENT_PORTS,
                    **storage.EMAIL_CLIENT_CONTRACTS, **storage.REGISTRATION_CLIENT_CONTRACTS}
        types = (storage.TOURNAMENT_CARD_CLIENTS | storage.PLAYER_READ_CLIENTS | storage.IDENTITY_CLIENTS
                 | storage.REGISTRATION_SCENARIOS | storage.STORAGE_CLIENTS | required.keys())
        self.classes = {name + '.class': b' '.join(required.get(name, ())) for name in types}

    def check(self):
        modules = ('padel-application', 'padel-web', 'padel-integrations')
        with tempfile.TemporaryDirectory() as temporary:
            artifact = Path(temporary) / 'boot.jar'
            with zipfile.ZipFile(artifact, 'w') as archive:
                for name, content in self.classes.items():
                    if name.startswith(storage.CLASSES):
                        archive.writestr(name, content)
                for module in modules:
                    data = io.BytesIO()
                    with zipfile.ZipFile(data, 'w') as nested:
                        for name, content in self.classes.items():
                            if name.startswith(module + '/'):
                                nested.writestr(name.removeprefix(module + '/'), content)
                    archive.writestr(storage.LIB + module + '-1.jar', data.getvalue())
            with zipfile.ZipFile(artifact) as archive:
                storage.check_storage_clients(archive, archive.namelist())

    def test_copy_of_a_project_class_in_another_module_fails_assembly(self):
        path = 'com/padle/core/application/results/ResultReport.class'
        owners = {}
        storage.register_project_classes([path], 'padel-application', owners)
        with self.assertRaisesRegex(ValueError, 'padel-application и padel-web'):
            storage.register_project_classes([path], 'padel-web', owners)

    def test_existing_clients_use_the_expected_libraries_and_ports(self):
        self.check()

    def test_wrong_owner_and_missing_contract_are_rejected(self):
        owner = storage.INTEGRATION_CLIENT + 'service/EmailService.class'
        wrong = storage.BOOT_CLIENT + 'service/EmailService.class'
        self.classes[wrong] = self.classes.pop(owner)
        with self.assertRaisesRegex(ValueError, 'модулях-владельцах'):
            self.check()
        self.classes[owner] = b''
        with self.assertRaisesRegex(ValueError, 'контракт'):
            self.check()

    def test_nested_class_in_web_cannot_access_the_database(self):
        self.classes[storage.WEB_CLIENT + 'service/americano/TeamPlayoffReadService$Reader.class'] = b'java/sql/Connection'
        with self.assertRaisesRegex(ValueError, 'обход'):
            self.check()
