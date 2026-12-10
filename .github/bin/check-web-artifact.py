"""Проверяет владельца публичного каталога клубов в готовом Boot JAR."""

import argparse
import io
from pathlib import Path
import zipfile


PACKAGE = 'com/padle/core/web/clubs/'
TEMPLATES = {'templates/clubs/list.html', 'templates/clubs/view.html'}
ROUTES = {PACKAGE + name + '.class' for name in ('ClubViewController', 'PublicClubController')}


def check(jar):
    with zipfile.ZipFile(jar) as boot:
        libraries = boot.namelist()
        web = [name for name in libraries if name.startswith('BOOT-INF/lib/padel-web-') and name.endswith('.jar')]
        if len(web) != 1:
            raise ValueError('Требуется ровно одна библиотека padel-web')
        bootstrap = 'BOOT-INF/classes/'
        moved = TEMPLATES | ROUTES | {'com/padle/core/padelcoreservice/controller/view/ClubViewController.class'}
        if any(bootstrap + path in libraries for path in moved):
            raise ValueError('В bootstrap осталась копия контроллера или шаблона каталога')
        with zipfile.ZipFile(io.BytesIO(boot.read(web[0]))) as module:
            files = module.namelist()
            if any(files.count(path) != 1 for path in TEMPLATES | ROUTES):
                raise ValueError('В padel-web требуется по одному экземпляру контроллеров и шаблонов каталога')
            if any(module.read(path)[6:8] != b'\x00\x3d' for path in ROUTES):
                raise ValueError('Контроллеры каталога должны быть скомпилированы для Java 17')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path,
                        default=Path('padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar'))
    check(parser.parse_args().jar)
    print('web-artifact: один модуль, контроллеры Java 17 и шаблоны каталога')
