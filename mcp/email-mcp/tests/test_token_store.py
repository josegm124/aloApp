import pytest

from email_mcp.auth.token_store import KeyringTokenStore, SecureTokenStoreError


class InsecureBackend:
    priority = 1


class ChainedBackend:
    priority = 10

    def __init__(self) -> None:
        self.backends = [FakeSecretServiceBackend()]


class FakeSecretServiceBackend:
    priority = 5

    def __init__(self) -> None:
        self.values: dict[tuple[str, str], str] = {}

    def get_password(self, service: str, username: str) -> str | None:
        return self.values.get((service, username))

    def set_password(self, service: str, username: str, password: str) -> None:
        self.values[(service, username)] = password

    def delete_password(self, service: str, username: str) -> None:
        del self.values[(service, username)]


FakeSecretServiceBackend.__module__ = "keyring.backends.SecretService"


def test_rejects_non_secret_service_backend() -> None:
    store = KeyringTokenStore("test", backend=InsecureBackend())  # type: ignore[arg-type]
    with pytest.raises(SecureTokenStoreError, match="Secret Service"):
        store.load("personal_1")


def test_rejects_chainer_even_if_it_contains_secret_service() -> None:
    store = KeyringTokenStore("test", backend=ChainedBackend())  # type: ignore[arg-type]
    with pytest.raises(SecureTokenStoreError, match="Secret Service"):
        store.load("personal_1")


def test_round_trips_token_without_printing_or_files() -> None:
    backend = FakeSecretServiceBackend()
    store = KeyringTokenStore("test", backend=backend)  # type: ignore[arg-type]
    token = {"token": "access-secret", "refresh_token": "refresh-secret"}

    store.save("personal_1", token)

    assert store.load("personal_1") == token
    assert store.delete("personal_1") is True
    assert store.load("personal_1") is None
