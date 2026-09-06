from collections.abc import Callable

from googleapiclient.errors import HttpError

from email_mcp.auth.google_oauth import AuthenticationRequiredError
from email_mcp.auth.token_store import SecureTokenStoreError
from email_mcp.models.account import Account
from email_mcp.models.email import AccountError, Email, EmailListResult
from email_mcp.providers.gmail_client import GmailClient
from email_mcp.services.account_service import AccountSelector, AccountService


class EmailService:
    def __init__(
        self,
        account_service: AccountService,
        client_factory: Callable[[Account], GmailClient],
    ) -> None:
        self._accounts = account_service
        self._client_factory = client_factory

    def find_emails(
        self,
        *,
        account: AccountSelector,
        query: str,
        limit: int,
    ) -> EmailListResult:
        selected_accounts = self._accounts.resolve(account)
        emails = []
        errors: list[AccountError] = []

        for selected_account in selected_accounts:
            try:
                client = self._client_factory(selected_account)
                emails.extend(client.list_emails(query=query, limit=limit))
            except (AuthenticationRequiredError, SecureTokenStoreError, HttpError, OSError) as exc:
                errors.append(AccountError(account=selected_account.email, error=str(exc)))

        emails.sort(key=lambda email: email.date, reverse=True)
        emails = emails[:limit]
        return EmailListResult(
            emails=emails,
            count=len(emails),
            accounts_queried=[item.email for item in selected_accounts],
            errors=errors,
        )

    def get_email(self, *, account: str, message_id: str) -> Email:
        selected_account = self._accounts.resolve_one(account)
        client = self._client_factory(selected_account)
        return client.get_email(message_id)
