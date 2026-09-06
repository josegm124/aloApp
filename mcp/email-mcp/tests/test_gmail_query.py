from datetime import datetime, time, timedelta
from zoneinfo import ZoneInfo

import pytest

from email_mcp.providers.gmail_query import GmailQueryBuilder


def test_builds_timezone_accurate_inclusive_filters() -> None:
    timezone = ZoneInfo("America/Mexico_City")
    builder = GmailQueryBuilder(timezone)
    query = builder.build(
        from_date="2026-08-16",
        to_date="2026-08-16",
        unread=True,
        sender="GitHub",
        subject="security alert",
    )

    start = datetime.combine(datetime(2026, 8, 16).date(), time.min, tzinfo=timezone)
    end = datetime.combine(
        datetime(2026, 8, 16).date() + timedelta(days=1),
        time.min,
        tzinfo=timezone,
    )
    assert query == (
        f"after:{int(start.timestamp()) - 1} before:{int(end.timestamp())} "
        'is:unread from:"GitHub" subject:"security alert"'
    )


def test_supports_read_recipient_and_safe_keywords() -> None:
    query = GmailQueryBuilder(ZoneInfo("UTC")).build(
        unread=False,
        recipient="billing@example.com",
        keywords='invoice "August"',
    )
    assert query == 'is:read to:"billing@example.com" "invoice \\"August\\""'


def test_rejects_invalid_or_reversed_dates() -> None:
    builder = GmailQueryBuilder(ZoneInfo("UTC"))
    with pytest.raises(ValueError, match="YYYY-MM-DD"):
        builder.build(from_date="17/08/2026")
    with pytest.raises(ValueError, match="posterior"):
        builder.build(from_date="2026-08-18", to_date="2026-08-17")
