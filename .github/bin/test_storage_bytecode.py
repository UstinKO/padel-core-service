import io
import struct
import unittest
import zipfile

from storage_bytecode import CLASSES, LEGACY, WIRING, check_bridges, inventory


def classfile(name, parent='java/lang/Object', descriptors=(), strings=()):
    pool = []

    def utf8(value):
        data = value.encode()
        pool.append(b'\x01' + struct.pack('>H', len(data)) + data)
        return len(pool)

    def indexed(tag, value):
        index = utf8(value)
        pool.append(struct.pack('>BH', tag, index))
        return len(pool)

    current = indexed(7, name)
    superclass = indexed(7, parent)
    for value in descriptors:
        utf8(value)
    for value in strings:
        indexed(8, value)
    return (b'\xca\xfe\xba\xbe\x00\x00\x00=' + struct.pack('>H', len(pool) + 1)
            + b''.join(pool) + struct.pack('>HHHH', 1, current, superclass, 0) + b'\x00' * 6)


def archive(*classes):
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, 'w') as app:
        for name, options in classes:
            app.writestr(CLASSES + name + '.class', classfile(name, **options))
    return zipfile.ZipFile(buffer)


class StorageBytecodeTest(unittest.TestCase):
    def test_new_storage_type_is_rejected_even_in_a_generic_descriptor(self):
        consumer = LEGACY + 'service/Example'
        for target in ('javax/sql/DataSource', 'jakarta/persistence/EntityManager',
                       'com/padle/core/persistence/identity/PlayerPadel'):
            with self.subTest(target=target), archive((consumer, {
                'descriptors': (f'()Ljava/util/List<L{target};>;',),
            })) as app:
                with self.assertRaisesRegex(ValueError, 'Новые зависимости.*\n.*' + target):
                    check_bridges(app, set())
                self.assertEqual(check_bridges(app, {(consumer, target)}), 1)

    def test_controller_cannot_be_added_to_bridge_registry(self):
        consumer = LEGACY + 'controller/Example'
        target = 'com/padle/core/persistence/identity/PlayerPadel'
        with archive((consumer, {'descriptors': (f'()L{target};',)})) as app:
            with self.assertRaisesRegex(ValueError, 'Контроллеры не должны обращаться к хранению'):
                check_bridges(app, {(consumer, target)})

    def test_new_consumer_of_indirect_storage_type_is_rejected(self):
        base, extended, reader = (LEGACY + name for name in ('Base', 'Extended', 'Reader'))
        with archive((base, {'parent': 'org/springframework/data/jpa/repository/JpaRepository'}),
                     (extended, {'parent': base}), (reader, {'descriptors': ('L' + extended + ';',)})) as app:
            self.assertIn((reader, extended), inventory(app))
            with self.assertRaisesRegex(ValueError, 'Reader → .*Extended'):
                check_bridges(app, inventory(app) - {(reader, extended)})

    def test_wiring_exception_does_not_allow_a_storage_reference_in_another_class(self):
        application, configuration = WIRING
        other = LEGACY + 'AnotherConfiguration'
        options = {'descriptors': ('L' + configuration + ';',)}
        with archive((application, options), (other, options)) as app:
            self.assertEqual(inventory(app), {(other, configuration)})

    def test_sql_constant_is_rejected_and_old_entries_cannot_be_left_in_the_registry(self):
        consumer = LEGACY + 'NewQuery'
        with archive((consumer, {'strings': ('select id\nfrom records where id = ?',)})) as app:
            with self.assertRaisesRegex(ValueError, 'NewQuery → SQL'):
                check_bridges(app, set())
        with archive((consumer, {'strings': ('Выберите значение из списка',)})) as app:
            with self.assertRaisesRegex(ValueError, 'исчезнувшие зависимости'):
                check_bridges(app, {(consumer, 'SQL')})
