#!/usr/bin/env python3
"""Проверка единственного владельца выделенных движков в исполняемом jar."""
import argparse
import io
import zipfile


SERVICE = 'com/padle/core/padelcoreservice/service/'
PLAYOFF = 'com/padle/core/engines/playoff/'
PLAYOFF_TYPES = {
    'PlayoffMatchingEngine': ('Candidate', 'Pairing', 'MatchingResult', 'PriorityOrder'),
    'QualificationPairing': ('Pairing',),
    'PlayoffFormat': (),
    'PlayoffRematchSwap': (),
    'EarlyPlayoffSeeding': ('Standing', 'Fixture', 'Pair', 'Result', 'Search'),
    'PlayoffContinuation': (),
    'QualificationCompletion': ('Pair',),
    'QualificationSchedule': ('Team', 'Meeting', 'Suggestion', 'Check', 'State'),
    'TeamWaiting': ('Interval', 'Context', 'Pause', 'Waiting'),
}
NESTED_TYPES = {
    **{PLAYOFF + name: nested for name, nested in PLAYOFF_TYPES.items()},
    SERVICE + 'KingOfCourtPairingEngine': ('PartnershipKey', 'PartnershipStats', 'PlayedCourt'),
    SERVICE + 'americano/AmericanoScheduleEngine': ('MatchSlot',),
    SERVICE + 'americano/AmericanoScheduleValidator': ('ScheduleReport',),
    SERVICE + 'americano/RoundRobinSetStandingsEngine': ('Team', 'Match', 'Ranked', 'Meetings'),
    SERVICE + 'americano/RoundRobinPointsStandingsEngine': ('Team', 'Ranked'),
    SERVICE + 'americano/RoundRobinFinalOrderEngine': ('Standing', 'Match', 'Ranked'),
    'com/padle/core/engines/results/FinishedPlayoff': ('Match', 'Places'),
    'com/padle/core/engines/roundrobin/RoundRobinSchedule': ('Pair',),
}
ENGINES = tuple(NESTED_TYPES)
RETIRED = {SERVICE + 'americano/' + name for name in PLAYOFF_TYPES}
ALL_ENGINE_TYPES = set(ENGINES) | RETIRED
REQUIRED_CLASSES = tuple(engine + '.class' for engine in ENGINES) + tuple(
    engine + '$' + nested + '.class' for engine, names in NESTED_TYPES.items() for nested in names)


def belongs(name, classes):
    return name.endswith('.class') and name[:-6].split('$', 1)[0] in classes


def check_archive(path):
    with zipfile.ZipFile(path) as application:
        names = application.namelist()
        libraries = [name for name in names
                     if name.startswith('BOOT-INF/lib/padel-tournament-engines-') and name.endswith('.jar')]
        if len(libraries) != 1:
            raise ValueError('Требуется ровно одна библиотека padel-tournament-engines')
        if any(name.startswith('BOOT-INF/classes/') and belongs(name[len('BOOT-INF/classes/'):], ALL_ENGINE_TYPES)
               for name in names):
            raise ValueError('Дубликат движка в BOOT-INF/classes')
        for other in names:
            if other.startswith('BOOT-INF/lib/padel-') and other.endswith('.jar') and other != libraries[0]:
                with zipfile.ZipFile(io.BytesIO(application.read(other))) as module:
                    if any(belongs(name, ALL_ENGINE_TYPES) for name in module.namelist()):
                        raise ValueError('Копия движка в ' + other)
        with zipfile.ZipFile(io.BytesIO(application.read(libraries[0]))) as library:
            entries = library.namelist()
            if any(belongs(name, RETIRED) for name in entries):
                raise ValueError('В движках сохранена копия класса из старого пакета playoff')
            if any(entries.count(name) != 1 for name in REQUIRED_CLASSES):
                raise ValueError('Движок или его вложенный тип отсутствует в библиотеке')
            if any(name.startswith('BOOT-INF/') for name in entries):
                raise ValueError('Library jar не должен быть перепакован Spring Boot')
            for name in entries:
                if name.endswith('.class'):
                    code = library.read(name)
                    if code[:4] != b'\xca\xfe\xba\xbe' or int.from_bytes(code[6:8], 'big') != 61:
                        raise ValueError('Bytecode библиотеки должен соответствовать Java 17')
                    if b'org/springframework/' in code or b'jakarta/persistence/' in code:
                        raise ValueError('Bytecode библиотеки зависит от Spring или JPA')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', default='padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar')
    arguments = parser.parse_args()
    check_archive(arguments.jar)
    print('engine-artifact: одна библиотека, без дубликата в bootstrap, Java 17, без Spring/JPA')


if __name__ == '__main__':
    main()
