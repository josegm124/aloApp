import json
from typing import Any

from keyring.backend import KeyringBackend
from keyring.backends.SecretService import Keyring as SecretServiceKeyring
from keyring.errors import KeyringError
from secretstorage.exceptions import SecretStorageException


class SecureTokenStoreError(RuntimeError):
    """Raised when OAuth tokens cannot be handled by a secure OS keyring."""


class KeyringTokenStore:
    """Persist OAuth credential JSON inside Ubuntu's encrypted Secret Service vault."""

    def __init__(
        self,
        service_name: str,
        backend: KeyringBackend | None = None,
        *,
        require_secret_service: bool = True,
    ) -> None:
        self._service_name = service_name
        # Select Secret Service directly. Never let keyring's backend chainer fall
        # through to a third-party plaintext backend.
        self._backend = backend or SecretServiceKeyring()
        self._require_secret_service = require_secret_service

    def _active_backend(self) -> KeyringBackend:
        backend = self._backend
        if self._require_secret_service and not self._uses_secret_service(backend):
            raise SecureTokenStoreError(
                "No hay un backend Secret Service seguro activo. En Ubuntu inicia/desbloquea "
                "GNOME Keyring y verifica con `email-mcp-auth keyring`. No se guardó ningún token."
            )
        return backend

    @classmethod
    def _uses_secret_service(cls, backend: Any) -> bool:
        backend_name = f"{type(backend).__module__}.{type(backend).__qualname__}".casefold()
        return "secretservice" in backend_name

    def backend_name(self) -> str:
        backend = self._active_backend()
        try:
            _ = backend.priority
        except (KeyringError, SecretStorageException, OSError, RuntimeError) as exc:
            raise SecureTokenStoreError(
                "Secret Service está instalado pero no es accesible. Comprueba la sesión D-Bus "
                "y que GNOME Keyring esté iniciado y desbloqueado."
            ) from exc
        return f"{type(backend).__module__}.{type(backend).__qualname__}"

    def load(self, account_id: str) -> dict[str, Any] | None:
        try:
            raw_token = self._active_backend().get_password(self._service_name, account_id)
        except (KeyringError, SecretStorageException, OSError) as exc:
            raise SecureTokenStoreError(
                "No fue posible leer GNOME Keyring. Comprueba que la sesión y el llavero "
                "estén desbloqueados."
            ) from exc

        if raw_token is None:
            return None
        try:
            token_data = json.loads(raw_token)
        except (TypeError, json.JSONDecodeError) as exc:
            raise SecureTokenStoreError(
                f"El token cifrado de {account_id!r} no contiene JSON válido."
            ) from exc
        if not isinstance(token_data, dict):
            raise SecureTokenStoreError(
                f"El token cifrado de {account_id!r} tiene un formato inválido."
            )
        return token_data

    def save(self, account_id: str, token_data: dict[str, Any]) -> None:
        serialized = json.dumps(token_data, ensure_ascii=False, separators=(",", ":"))
        try:
            self._active_backend().set_password(self._service_name, account_id, serialized)
        except (KeyringError, SecretStorageException, OSError) as exc:
            raise SecureTokenStoreError(
                "No fue posible guardar el token en GNOME Keyring; no se creó un fallback inseguro."
            ) from exc

    def delete(self, account_id: str) -> bool:
        backend = self._active_backend()
        try:
            if backend.get_password(self._service_name, account_id) is None:
                return False
            backend.delete_password(self._service_name, account_id)
        except (KeyringError, SecretStorageException, OSError) as exc:
            raise SecureTokenStoreError(
                f"No fue posible eliminar el token cifrado de {account_id!r}."
            ) from exc
        return True
