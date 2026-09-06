import json
from pathlib import Path
from typing import Any

from google.auth.exceptions import RefreshError
from google.auth.transport.requests import Request
from google.oauth2.credentials import Credentials
from google_auth_oauthlib.flow import InstalledAppFlow
from googleapiclient.discovery import build
from googleapiclient.errors import HttpError

from email_mcp.auth.token_store import KeyringTokenStore, SecureTokenStoreError
from email_mcp.models.account import Account

GMAIL_READONLY_SCOPE = "https://www.googleapis.com/auth/gmail.readonly"
SCOPES = [GMAIL_READONLY_SCOPE]


class AuthenticationRequiredError(RuntimeError):
    """Raised when an account needs an interactive OAuth authorization."""


class GoogleOAuthManager:
    def __init__(self, credentials_file: Path, token_store: KeyringTokenStore) -> None:
        self._credentials_file = credentials_file
        self._token_store = token_store

    def credentials_for(self, account: Account) -> Credentials:
        token_data = self._token_store.load(account.id)
        if token_data is None:
            raise AuthenticationRequiredError(
                f"La cuenta {account.email} no está autenticada. Ejecuta: "
                f"email-mcp-auth auth {account.id}"
            )

        try:
            credentials = Credentials.from_authorized_user_info(token_data, SCOPES)
        except (ValueError, KeyError, TypeError) as exc:
            raise AuthenticationRequiredError(
                f"Las credenciales cifradas de {account.email} son inválidas; vuelve a autorizarla."
            ) from exc

        if credentials.valid:
            return credentials

        if credentials.refresh_token:
            try:
                credentials.refresh(Request())
            except RefreshError as exc:
                raise AuthenticationRequiredError(
                    f"Google rechazó la renovación de {account.email}; vuelve a autorizarla."
                ) from exc
            self._save_credentials(account, credentials)
            return credentials

        raise AuthenticationRequiredError(
            f"Las credenciales de {account.email} no se pueden renovar; vuelve a autorizarla."
        )

    def authorize(self, account: Account, *, open_browser: bool = True) -> Credentials:
        self._validate_client_secrets_file()
        flow = InstalledAppFlow.from_client_secrets_file(
            str(self._credentials_file),
            SCOPES,
        )
        credentials = flow.run_local_server(
            port=0,
            open_browser=open_browser,
            access_type="offline",
            # Force Google's account chooser even if another Gmail session is active.
            prompt="select_account consent",
            login_hint=account.email,
            authorization_prompt_message=(
                f"Autoriza únicamente la cuenta {account.email}. Abre este enlace: {{url}}"
            ),
            success_message="Autorización recibida. Ya puedes cerrar esta ventana.",
        )
        if not credentials.refresh_token:
            raise AuthenticationRequiredError(
                "Google no entregó un refresh token. Revoca el permiso anterior de la app y "
                "repite la autorización; no se guardó un token no renovable."
            )

        try:
            actual_email = self._profile_email(credentials)
        except (HttpError, OSError) as exc:
            raise AuthenticationRequiredError(
                "No fue posible verificar con Gmail la cuenta recién autorizada; no se guardó "
                "el token."
            ) from exc
        if actual_email.casefold() != account.email.casefold():
            raise AuthenticationRequiredError(
                f"Se autorizó {actual_email}, pero se esperaba {account.email}. "
                "No se guardó el token. Repite el proceso con la cuenta correcta."
            )

        self._save_credentials(account, credentials)
        return credentials

    def has_token(self, account: Account) -> bool:
        return self._token_store.load(account.id) is not None

    def remove_token(self, account: Account) -> bool:
        return self._token_store.delete(account.id)

    def keyring_backend_name(self) -> str:
        return self._token_store.backend_name()

    def _validate_client_secrets_file(self) -> None:
        if not self._credentials_file.is_file():
            raise AuthenticationRequiredError(
                "No se encontró el cliente OAuth de Google en "
                f"{self._credentials_file}. Descárgalo como aplicación de escritorio y "
                "guárdalo en esa ruta."
            )

    @staticmethod
    def _profile_email(credentials: Credentials) -> str:
        service = build("gmail", "v1", credentials=credentials, cache_discovery=False)
        profile: dict[str, Any] = service.users().getProfile(userId="me").execute()
        email = profile.get("emailAddress")
        if not isinstance(email, str) or not email:
            raise AuthenticationRequiredError(
                "Google no devolvió la dirección de la cuenta autorizada."
            )
        return email

    def _save_credentials(self, account: Account, credentials: Credentials) -> None:
        # to_json includes access/refresh tokens. It only ever enters the OS keyring.
        token_data = credentials.to_json()
        self._token_store.save(account.id, json.loads(token_data))


__all__ = [
    "AuthenticationRequiredError",
    "GMAIL_READONLY_SCOPE",
    "GoogleOAuthManager",
    "SCOPES",
    "SecureTokenStoreError",
]
