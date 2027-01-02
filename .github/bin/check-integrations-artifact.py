#!/usr/bin/env python3
"""Проверяет размещение почтового адаптера и его ресурсов в Boot JAR."""

import argparse
from collections import Counter
import io
from pathlib import Path
import zipfile

from java_classfile import type_references


ROOT = Path(__file__).resolve().parents[2]
PREFIX = 'com/padle/core/integrations/'
PORT = 'com/padle/core/application/notification/EmailDelivery'
EMAIL_SERVICE = 'com/padle/core/padelcoreservice/service/EmailService'
EMAIL_METRICS = PREFIX + 'email/EmailDeliveryMetrics'
EMAIL_SOURCE_TYPES = {'com/padle/core/padelcoreservice/annotation/' + name for name in ('Timed', 'MetricTag', 'TrackErrors')}
EMAIL_SOURCE_TYPES.add('com/padle/core/padelcoreservice/util/TournamentLevelText')
TELEGRAM_PORTS = {
    'HttpPlayerTelegramApi': 'PlayerTelegramApi',
    'HttpPlayerTelegramFiles': 'PlayerTelegramFileDownload',
    'PlayerTelegramFiles': 'PlayerTelegramFileDownload',
    'PlayerTelegramConfirmation': 'PlayerTelegramDelivery',
    'PlayerTelegramReceipts': 'PlayerTelegramBotActions$Receipts',
    'HttpLegacyTelegramTransport': 'LegacyTelegramTransport',
    'TelegramCampaignWorker': 'TelegramCampaignStore',
    'StoredPlayerTelegramDelivery': 'PlayerTelegramDelivery',
    'PlayerTelegramPollJob': 'PlayerTelegramPolling',
}
TELEGRAM_BOOTSTRAP = 'com/padle/core/padelcoreservice/telegram/'
REQUIRED = {
    PREFIX + 'notification/AmericanoEnrollmentMail.class', PREFIX + 'email/PairRosterMail.class', PREFIX + 'email/SoloRosterMail.class',
    EMAIL_SERVICE + '.class', EMAIL_METRICS + '.class',
    PREFIX + 'email/EmailIntegrationConfiguration.class',
    PREFIX + 'email/SmtpEmailDelivery.class',
    'padel-email.yml',
    PREFIX + 'telegram/TelegramIntegrationConfiguration.class',
    PREFIX + 'telegram/TelegramScheduledJobs.class',
    *(PREFIX + f'telegram/{adapter}.class' for adapter in TELEGRAM_PORTS),
}
REQUIRED.update(PREFIX + 'scheduling/' + name + '.class' for name in (
    'TournamentReminderJobs', 'TelegramReminderJobs', 'AttributionExpiryJobs'))
REQUIRED.update(PREFIX + 'telegram/' + name + '.class' for name in (
    'HttpCampaignTranslation', 'TelegramBotPoller', 'TelegramService', 'TelegramReminderScheduler',
    'PlayerTelegramPollAlerts', 'TelegramLogAppender', 'StructuredAlert', 'PlayerTelegramMenu', 'PlayerTelegramBookings',
    'PlayerTelegramBookingTracking', 'TelegramReceiptButtons'))
REQUIRED.update(PREFIX + 'results/' + name + '.class' for name in ('AdminXlsxExportService', 'ResultFiles'))
FORBIDDEN = ('com/padle/core/padelcoreservice/', 'com/padle/core/persistence/',
             'com/padle/core/web/', 'com/padle/core/contract/', 'jakarta/persistence/',
             'org/springframework/data/', 'org/springframework/jdbc/', 'java/sql/', 'javax/sql/')


def resources(paths):
    return {path for path in paths if path.startswith('templates/email/') and not path.endswith('/')}


def check(jar):
    source_dir = ROOT / 'padel-integrations/src/main/resources'
    expected = resources(path.relative_to(source_dir).as_posix()
                         for path in source_dir.glob('templates/email/**/*.html'))
    if not expected:
        raise ValueError('В исходниках модуля нет шаблонов писем')

    with zipfile.ZipFile(jar) as boot:
        libraries = [entry for entry in boot.namelist()
                     if entry.startswith('BOOT-INF/lib/') and entry.endswith('.jar')]
        owned = [entry for entry in libraries if entry.startswith('BOOT-INF/lib/padel-integrations-')]
        if len(owned) != 1:
            raise ValueError('Требуется ровно одна библиотека padel-integrations')

        bootstrap = 'BOOT-INF/classes/'
        bootstrap_entries = [entry.removeprefix(bootstrap)
                             for entry in boot.namelist() if entry.startswith(bootstrap)]
        if any(path.startswith(TELEGRAM_BOOTSTRAP + adapter + suffix)
               for path in bootstrap_entries
               for adapter in ('PlayerTelegramApi', 'PlayerTelegramDelivery',
                               'PlayerTelegramPoller', 'TelegramCampaignWorker')
               for suffix in ('.class', '$')):
            raise ValueError('В bootstrap остались прежние адаптеры транспорта, доставки или опроса Telegram')
        if duplicates(bootstrap_entries):
            raise ValueError('В bootstrap остались классы или ресурсы адаптера рассылки')

        application = next(entry for entry in libraries if entry.startswith('BOOT-INF/lib/padel-application-'))
        with zipfile.ZipFile(io.BytesIO(boot.read(application))) as module:
            feedback = 'com/padle/core/application/elo/EloPilotFeedbackService.class'
            check_email_client(module.read(feedback), feedback)

        for library in (entry for entry in libraries
                        if entry.startswith('BOOT-INF/lib/padel-') and entry != owned[0]):
            with zipfile.ZipFile(io.BytesIO(boot.read(library))) as other:
                if duplicates(other.namelist()):
                    raise ValueError(f'Ресурсы или классы интеграций дублируются в {library}')

        with zipfile.ZipFile(io.BytesIO(boot.read(owned[0]))) as module:
            files = module.namelist()
            if any(path.startswith('BOOT-INF/') for path in files):
                raise ValueError('Библиотека интеграций упакована как исполняемый JAR')
            occurrences = Counter(files)
            if resources(files) != expected or any(occurrences[path] != 1 for path in expected | REQUIRED):
                raise ValueError('Требуется ровно один экземпляр каждого класса и ресурса почтового адаптера')
            for path in files:
                is_mail = path.removesuffix('.class').split('$', 1)[0] == EMAIL_SERVICE
                if (path.startswith(PREFIX) or is_mail) and path.endswith('.class'):
                    code = module.read(path)
                    if code[:4] != b'\xca\xfe\xba\xbe' or code[6:8] != b'\x00\x3d':
                        raise ValueError(f'Класс {path} должен быть скомпилирован для Java 17')
                    references = type_references(code)
                    if is_mail:
                        references = {ref for ref in references if ref not in EMAIL_SOURCE_TYPES
                                      and ref.split('$', 1)[0] != EMAIL_SERVICE}
                    # EmailService сохраняет прежнее имя и принадлежит этой же библиотеке.
                    if any(reference.startswith(FORBIDDEN) and reference.split('$', 1)[0] != EMAIL_SERVICE
                           for reference in references):
                        raise ValueError(f'Класс {path} зависит от запрещённого слоя')
            client = module.read(EMAIL_SERVICE + '.class')
            check_email_client(client, EMAIL_SERVICE)
            if EMAIL_METRICS not in type_references(client):
                raise ValueError('Почтовый сервис должен подключать метрики через EmailDeliveryMetrics')
            for adapter, port in TELEGRAM_PORTS.items():
                code = module.read(PREFIX + f'telegram/{adapter}.class')
                if f'com/padle/core/application/telegram/{port}' not in type_references(code):
                    raise ValueError(f'Адаптер {adapter} должен использовать прикладной порт {port}')
            adapter = module.read(PREFIX + 'email/SmtpEmailDelivery.class')
            if PORT not in type_references(adapter):
                raise ValueError('SMTP-адаптер не использует прикладной порт доставки')
            check_meta_delivery(bootstrap_entries, module)


def check_email_client(code, path):
    references = type_references(code)
    if PORT not in references or any(reference.startswith(
            ('jakarta/mail/', 'org/springframework/mail/', 'org/thymeleaf/')) for reference in references):
        raise ValueError(f'Клиент {path} должен использовать нейтральный порт доставки')


def check_meta_delivery(bootstrap_entries, module):
    classes = ('MetaCapiClient', 'MetaDeliveryJob', 'MetaProperties', 'MetaIntegrationConfiguration')
    adapter_prefix = PREFIX + 'marketing/'
    legacy_prefix = 'com/padle/core/padelcoreservice/marketing/'
    if bootstrap_entries.count('com/padle/core/padelcoreservice/config/MetaConfiguration.class') != 1:
        raise ValueError('Требуется одно подключение CAPI в bootstrap')
    occurrences = Counter(module.namelist())
    if occurrences['padel-meta.yml'] != 1:
        raise ValueError('Требуется ровно один padel-meta.yml в padel-integrations')
    for name in classes:
        path = f'{adapter_prefix}{name}.class'
        if occurrences[path] != 1:
            raise ValueError(f'Требуется ровно один класс {path} в padel-integrations')
        if any(entry.startswith((f'{legacy_prefix}{name}.class', f'{legacy_prefix}{name}$'))
               for entry in bootstrap_entries):
            raise ValueError(f'В bootstrap остался прежний класс {name}')

    job = module.read(adapter_prefix + 'MetaDeliveryJob.class')
    if 'com/padle/core/application/registration/MarketingEvents' not in type_references(job):
        raise ValueError('Доставка CAPI должна работать через прикладной порт MarketingEvents')


def duplicates(paths):
    return bool(resources(paths)) or any(path in ('padel-email.yml', 'padel-meta.yml') or
                                         path.removesuffix('.class').split('$', 1)[0] == EMAIL_SERVICE or
                                         path.startswith(PREFIX) and path.endswith('.class')
                                         for path in paths)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path,
                        default=Path('padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar'))
    check(parser.parse_args().jar)
    print('integrations-artifact: один модуль, SMTP-адаптер Java 17 и единый владелец почтовых ресурсов')
