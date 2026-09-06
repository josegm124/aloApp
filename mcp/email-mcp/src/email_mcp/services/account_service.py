from collections.abc import Iterable

from email_mcp.models.account import Account

AccountSelector = str | list[str]


class AccountService:
    def __init__(self, accounts: Iterable[Account]) -> None:
        self._accounts = tuple(accounts)
        self._by_id = {account.id.casefold(): account for account in self._accounts}
        self._by_email = {account.email.casefold(): account for account in self._accounts}

    @property
    def all(self) -> tuple[Account, ...]:
        return self._accounts

    def resolve(self, selector: AccountSelector) -> tuple[Account, ...]:
        raw_values = selector.split(",") if isinstance(selector, str) else list(selector)

        values = [value.strip() for value in raw_values if value.strip()]
        if not values:
            raise ValueError("Debes indicar una cuenta, varias cuentas o 'all'.")

        if any(value.casefold() == "all" for value in values):
            if len(values) != 1:
                raise ValueError("'all' no se puede combinar con otros identificadores de cuenta.")
            return self._accounts

        resolved: list[Account] = []
        seen: set[str] = set()
        for value in values:
            lookup = value.casefold()
            account = self._by_id.get(lookup) or self._by_email.get(lookup)
            if account is None:
                aliases = [item.id for item in self._accounts]
                emails = [item.email for item in self._accounts]
                allowed = ", ".join([*aliases, *emails])
                raise ValueError(f"Cuenta desconocida {value!r}. Usa 'all' o uno de: {allowed}.")
            if account.id not in seen:
                resolved.append(account)
                seen.add(account.id)
        return tuple(resolved)

    def resolve_one(self, selector: str) -> Account:
        accounts = self.resolve(selector)
        if len(accounts) != 1:
            raise ValueError("get_email requiere exactamente una cuenta, no 'all' ni una lista.")
        return accounts[0]
