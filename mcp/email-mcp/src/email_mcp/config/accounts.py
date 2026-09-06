from types import MappingProxyType

from email_mcp.models.account import Account

_ACCOUNT_EMAILS = {
    "personal_1": "eguerrero2118@gmail.com",
    "personal_2": "23guerrerojose@gmail.com",
    "personal_3": "conjguerrero@gmail.com",
}

# Public and immutable at runtime. These are identifiers, not credentials.
ACCOUNTS = MappingProxyType(_ACCOUNT_EMAILS)


def configured_accounts() -> tuple[Account, ...]:
    return tuple(Account(id=account_id, email=email) for account_id, email in ACCOUNTS.items())
