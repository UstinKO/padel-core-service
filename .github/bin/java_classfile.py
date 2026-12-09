"""Чтение ссылок Java classfile для проверок артефактов."""

import re
import struct
from dataclasses import dataclass

TYPE = re.compile(rb'L([\w/$]+/[\w/$]+)(?=[;<.:])')
INTERNAL_NAME = re.compile(rb'[\w$]+(?:/[\w$]+)+')

# Размеры фиксированных записей constant pool после байта тега. UTF8 читается отдельно.
SIZES = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4,
         15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}


@dataclass
class ConstantPool:
    entries: list
    end: int

    def utf8(self, index):
        return self.entries[index][1]

    def name(self, value):
        return self.utf8(struct.unpack('>H', value)[0])

    def class_name(self, index):
        return self.name(self.entries[index][1]).decode('ascii')

    def type_references(self):
        references = set()
        for tag, value in filter(None, self.entries):
            if tag == 7 and INTERNAL_NAME.fullmatch(self.name(value)):
                references.add(self.name(value).decode('ascii'))
            if tag == 1:
                references.update(name.decode('ascii') for name in TYPE.findall(value))
        return references


def constant_pool(code):
    if code[:4] != b'\xca\xfe\xba\xbe':
        raise ValueError('Ожидался Java classfile')
    try:
        count, = struct.unpack_from('>H', code, 8)
        entries = [None] * count
        index, cursor = 1, 10
        while index < count:
            tag = code[cursor]
            cursor += 1
            if tag == 1:
                size, = struct.unpack_from('>H', code, cursor)
                cursor += 2
            else:
                size = SIZES[tag]
            if cursor + size > len(code):
                raise ValueError('Обрезанный constant pool')
            entries[index] = (tag, code[cursor:cursor + size])
            cursor += size
            index += 2 if tag in (5, 6) else 1
        return ConstantPool(entries, cursor)
    except (IndexError, KeyError, struct.error) as failure:
        raise ValueError('Некорректный constant pool') from failure


def type_references(code):
    try:
        return constant_pool(code).type_references()
    except (IndexError, TypeError, struct.error) as failure:
        raise ValueError('Некорректная ссылка constant pool') from failure
