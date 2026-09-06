import pytest

from email_mcp.config.accounts import configured_accounts
from email_mcp.services.account_service import AccountService


@pytest.fixture
def service() -> AccountService:
    return AccountService(configured_accounts())


def test_resolves_alias_email_list_and_all(service: AccountService) -> None:
    assert [item.id for item in service.resolve("personal_1")] == ["personal_1"]
    assert [item.id for item in service.resolve("23guerrerojose@gmail.com")] == ["personal_2"]
    assert [item.id for item in service.resolve(["personal_3", "personal_1"])] == [
        "personal_3",
        "personal_1",
    ]
    assert len(service.resolve("all")) == 3


def test_rejects_unknown_or_ambiguous_selector(service: AccountService) -> None:
    with pytest.raises(ValueError, match="Cuenta desconocida"):
        service.resolve("work")
    with pytest.raises(ValueError, match="no se puede combinar"):
        service.resolve(["all", "personal_1"])
    with pytest.raises(ValueError, match="exactamente una"):
        service.resolve_one("all")
