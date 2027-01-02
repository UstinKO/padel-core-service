#!/usr/bin/env python3
"""Проверяет штатное дерево исходников Maven при сборке проверяемой ревизии."""
from pathlib import Path
import re
from xml.etree import ElementTree


def check(root):
    root = root.resolve()
    retired = root / 'src'
    if retired.exists() or retired.is_symlink():
        raise ValueError('Корневой src вернулся: разместите исходники в модуле-владельце')

    reactor = ElementTree.parse(root / 'pom.xml')
    properties = reactor.find('{*}properties')
    inherited = {item.tag.split('}')[-1]: item.text for item in properties} if properties is not None else {}
    modules = [module.text for module in reactor.findall('{*}modules/{*}module')]
    for directory in (root, *(root / module for module in modules)):
        pom = ElementTree.parse(directory / 'pom.xml')
        values = dict(inherited)
        for group in pom.iterfind('.//{*}properties'):
            values.update({item.tag.split('}')[-1]: item.text for item in group})
        values.update({'project.basedir': str(directory), 'basedir': str(directory),
                       'project.parent.basedir': str(directory.parent),
                       'maven.multiModuleProjectDirectory': str(root)})
        for element in pom.iter():
            if element.tag.split('}')[-1] not in ('sourceDirectory', 'testSourceDirectory', 'directory', 'source'):
                continue
            value = (element.text or '').strip()
            for _ in range(len(values)):
                expanded = re.sub(r'\$\{([^}]+)}', lambda match: values.get(match[1]) or match[0], value)
                if expanded == value:
                    break
                value = expanded
            target = (directory / value).resolve()
            if target == retired or retired in target.parents:
                raise ValueError(f'{directory.relative_to(root)}/pom.xml возвращает корневой src: {element.text}')


if __name__ == '__main__':
    try:
        check(Path.cwd())
    except ValueError as error:
        raise SystemExit(str(error)) from None
    print('Исходники Maven находятся в модулях reactor')
