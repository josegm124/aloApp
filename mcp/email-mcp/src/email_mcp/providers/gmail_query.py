import re
from datetime import date, datetime, time, timedelta
from zoneinfo import ZoneInfo

_CONTROL_CHARACTERS = re.compile(r"[\x00-\x1f\x7f]+")


class GmailQueryBuilder:
    def __init__(self, timezone: ZoneInfo) -> None:
        self._timezone = timezone

    def build(
        self,
        *,
        from_date: str | None = None,
        to_date: str | None = None,
        unread: bool | None = None,
        sender: str | None = None,
        recipient: str | None = None,
        subject: str | None = None,
        keywords: str | None = None,
    ) -> str:
        start_date = self._parse_date(from_date, "from_date")
        end_date = self._parse_date(to_date, "to_date")
        if start_date and end_date and start_date > end_date:
            raise ValueError("from_date no puede ser posterior a to_date.")

        clauses: list[str] = []
        if start_date:
            start = datetime.combine(start_date, time.min, tzinfo=self._timezone)
            # Gmail's after operator is strict; subtract one second to include midnight.
            clauses.append(f"after:{int(start.timestamp()) - 1}")
        if end_date:
            exclusive_end = datetime.combine(
                end_date + timedelta(days=1), time.min, tzinfo=self._timezone
            )
            clauses.append(f"before:{int(exclusive_end.timestamp())}")

        if unread is True:
            clauses.append("is:unread")
        elif unread is False:
            clauses.append("is:read")

        self._append_field(clauses, "from", sender)
        self._append_field(clauses, "to", recipient)
        self._append_field(clauses, "subject", subject)
        if keywords and keywords.strip():
            clauses.append(self._quoted(keywords))

        return " ".join(clauses)

    @staticmethod
    def _parse_date(value: str | None, field_name: str) -> date | None:
        if value is None:
            return None
        try:
            return date.fromisoformat(value)
        except ValueError as exc:
            raise ValueError(f"{field_name} debe tener formato YYYY-MM-DD: {value!r}") from exc

    @classmethod
    def _append_field(cls, clauses: list[str], operator: str, value: str | None) -> None:
        if value and value.strip():
            clauses.append(f"{operator}:{cls._quoted(value)}")

    @staticmethod
    def _quoted(value: str) -> str:
        sanitized = _CONTROL_CHARACTERS.sub(" ", value).strip()
        if not sanitized:
            raise ValueError("Los filtros de texto no pueden contener sólo espacios o controles.")
        escaped = sanitized.replace("\\", "\\\\").replace('"', '\\"')
        return f'"{escaped}"'
