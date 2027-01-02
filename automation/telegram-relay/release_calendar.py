"""Выбор активной ветки для релизного процесса и релея."""

from datetime import date, timedelta
import re


PHASE_SIX_RELEASE = "realese-2026.12.14"
HOLIDAY_SOURCE_DAY = date(2026, 12, 21)
HOLIDAY_RELEASE_DAY = date(2027, 1, 18)
HOLIDAY_CUTOFF_DAY = HOLIDAY_RELEASE_DAY - timedelta(days=3)


def holiday_schedule(today):
    return HOLIDAY_SOURCE_DAY <= today < HOLIDAY_CUTOFF_DAY


def active(refs, today):
    # В пятницу открывается выпуск через десять дней. До фактического создания
    # его ветки предыдущая продолжает принимать работу.
    friday = today - timedelta(days=(today.weekday() - 4) % 7)
    ceiling = HOLIDAY_RELEASE_DAY if holiday_schedule(today) else friday + timedelta(days=10)
    dates = []
    for ref in refs:
        match = re.fullmatch(r"realese-(\d{4})\.(\d{2})\.([1-9]\d?)", ref)
        if not match:
            continue
        try:
            day = date(*map(int, match.groups()))
        except ValueError:
            continue
        if day.weekday() == 0 and day <= ceiling:
            dates.append(day)
    if not dates:
        raise ValueError("Нет активной релизной ветки")
    latest = max(dates)
    if latest <= today:
        raise ValueError("Отсутствует ветка следующего выпуска. Проверьте пятничную отсечку")
    return f"realese-{latest:%Y.%m}.{latest.day}"
