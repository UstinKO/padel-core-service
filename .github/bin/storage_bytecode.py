"""Инвентарь зависимостей bootstrap от хранения в байткоде Java."""

import re
import struct
from dataclasses import dataclass

from java_classfile import constant_pool

LEGACY = 'com/padle/core/padelcoreservice/'
PERSISTENCE = 'com/padle/core/persistence/'
CLASSES = 'BOOT-INF/classes/'
WIRING = (LEGACY + 'PadelCoreServiceApplication', PERSISTENCE + 'PersistenceConfiguration')

STORAGE_PREFIXES = (
    PERSISTENCE, LEGACY + 'repository/',
    'jakarta/persistence/', 'javax/persistence/', 'javax/sql/', 'java/sql/',
    'org/hibernate/', 'org/postgresql/', 'org/springframework/jdbc/', 'org/springframework/orm/jpa/',
    'org/springframework/data/jpa/', 'org/springframework/data/jdbc/',
    'org/springframework/data/relational/', 'org/springframework/data/repository/',
    'org/springframework/session/jdbc/', 'liquibase/',
)
SQL = re.compile(
    rb'\b(?:SELECT\s+.+?\bFROM\s+|INSERT\s+INTO\s+|UPDATE\s+[\w."]+\s+SET\s+'
    rb'|DELETE\s+FROM\s+|(?:CREATE|ALTER|DROP)\s+(?:TABLE|SCHEMA|INDEX)\s+)',
    re.IGNORECASE | re.DOTALL,
)
@dataclass
class ClassLinks:
    references: set[str]
    parents: set[str]
    has_sql: bool


def class_links(code):
    pool = constant_pool(code)
    _, _, superclass, interface_count = struct.unpack_from('>HHHH', code, pool.end)
    interfaces = struct.unpack_from(f'>{interface_count}H', code, pool.end + 8)
    parents = {pool.class_name(parent) for parent in (superclass, *interfaces) if parent}
    has_sql = any(tag == 8 and SQL.search(pool.name(value)) for tag, value in filter(None, pool.entries))
    return ClassLinks(pool.type_references(), parents, has_sql)


def inventory(archive):
    classes = {name.removeprefix(CLASSES).removesuffix('.class'): class_links(archive.read(name))
               for name in archive.namelist() if name.startswith(CLASSES) and name.endswith('.class')}

    def is_storage_type(name):
        return name.startswith(STORAGE_PREFIXES)

    storage_types = set()
    # Наследник репозитория может ссылаться только на соседний класс bootstrap.
    while True:
        inherited = {name for name, links in classes.items()
                     if any(parent in storage_types or is_storage_type(parent) for parent in links.parents)}
        if inherited == storage_types:
            break
        storage_types = inherited

    edges = set()
    for name, links in classes.items():
        edges.update((name, reference) for reference in links.references
                     if reference != name and (reference in storage_types or is_storage_type(reference)))
        if links.has_sql:
            edges.add((name, 'SQL'))
    return edges - {WIRING}


def load_bridges(path):
    edges = set()
    for line in path.read_text().splitlines():
        if line and not line.startswith('#'):
            client, *references = line.split()
            edges.update((LEGACY + client, reference) for reference in references)
    return edges


def check_bridges(archive, expected):
    actual = inventory(archive)
    controllers = sorted((client, target) for client, target in actual if client.startswith(LEGACY + 'controller/'))
    if controllers:
        details = '\n'.join(f'{client} → {target}' for client, target in controllers)
        raise ValueError('Контроллеры не должны обращаться к хранению напрямую:\n' + details)
    if actual - expected:
        added = '\n'.join(f'{client} → {target}' for client, target in sorted(actual - expected))
        raise ValueError('Новые зависимости bootstrap от хранения:\n' + added)
    if expected - actual:
        removed = '\n'.join(f'{client} → {target}' for client, target in sorted(expected - actual))
        raise ValueError('Удалите из реестра исчезнувшие зависимости:\n' + removed)
    return len(actual)
