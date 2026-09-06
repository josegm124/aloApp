import os
from dataclasses import dataclass
from pathlib import Path
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from dotenv import load_dotenv

PROJECT_ROOT = Path(__file__).resolve().parents[3]


@dataclass(frozen=True, slots=True)
class Settings:
    credentials_file: Path
    timezone: ZoneInfo
    keyring_service: str

    @classmethod
    def from_environment(cls) -> "Settings":
        load_dotenv(PROJECT_ROOT / ".env", override=False)

        raw_credentials = os.getenv("EMAIL_MCP_CREDENTIALS_FILE", "credentials/client_secret.json")
        credentials_file = Path(raw_credentials).expanduser()
        if not credentials_file.is_absolute():
            credentials_file = PROJECT_ROOT / credentials_file

        timezone_name = os.getenv("EMAIL_MCP_TIMEZONE", "America/Mexico_City")
        try:
            timezone = ZoneInfo(timezone_name)
        except ZoneInfoNotFoundError as exc:
            raise ValueError(f"Zona horaria no válida: {timezone_name!r}") from exc

        keyring_service = os.getenv("EMAIL_MCP_KEYRING_SERVICE", "email-mcp.gmail-oauth")
        if not keyring_service.strip():
            raise ValueError("EMAIL_MCP_KEYRING_SERVICE no puede estar vacío")

        return cls(
            credentials_file=credentials_file.resolve(),
            timezone=timezone,
            keyring_service=keyring_service.strip(),
        )
