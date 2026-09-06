from functools import lru_cache

from googleapiclient.discovery import build

from email_mcp.auth.google_oauth import GoogleOAuthManager
from email_mcp.auth.token_store import KeyringTokenStore
from email_mcp.config.accounts import configured_accounts
from email_mcp.config.settings import Settings
from email_mcp.models.account import Account
from email_mcp.providers.gmail_client import GmailClient
from email_mcp.providers.gmail_query import GmailQueryBuilder
from email_mcp.services.account_service import AccountService
from email_mcp.services.email_service import EmailService


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    return Settings.from_environment()


@lru_cache(maxsize=1)
def get_account_service() -> AccountService:
    return AccountService(configured_accounts())


@lru_cache(maxsize=1)
def get_oauth_manager() -> GoogleOAuthManager:
    settings = get_settings()
    token_store = KeyringTokenStore(settings.keyring_service)
    return GoogleOAuthManager(settings.credentials_file, token_store)


def _gmail_client(account: Account) -> GmailClient:
    credentials = get_oauth_manager().credentials_for(account)
    google_service = build(
        "gmail",
        "v1",
        credentials=credentials,
        cache_discovery=False,
    )
    return GmailClient(account, google_service)


@lru_cache(maxsize=1)
def get_email_service() -> EmailService:
    return EmailService(get_account_service(), _gmail_client)


@lru_cache(maxsize=1)
def get_query_builder() -> GmailQueryBuilder:
    return GmailQueryBuilder(get_settings().timezone)
