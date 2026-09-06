from datetime import UTC, datetime

from email_mcp.models.account import Account
from email_mcp.models.email import EmailSummary
from email_mcp.services.account_service import AccountService
from email_mcp.services.email_service import EmailService


def _summary(account: str, message_id: str, timestamp: int) -> EmailSummary:
    return EmailSummary(
        id=message_id,
        thread_id=f"thread-{message_id}",
        account=account,
        sender="sender@example.com",
        recipients=[account],
        subject=message_id,
        date=datetime.fromtimestamp(timestamp, tz=UTC),
        unread=True,
        snippet="preview",
    )


def test_combines_accounts_sorts_and_applies_global_limit() -> None:
    accounts = [
        Account(id="one", email="one@example.com"),
        Account(id="two", email="two@example.com"),
    ]
    messages_by_account = {
        "one": [_summary("one@example.com", "old", 10)],
        "two": [
            _summary("two@example.com", "new", 30),
            _summary("two@example.com", "middle", 20),
        ],
    }

    class FakeClient:
        def __init__(self, account: Account) -> None:
            self.account = account

        def list_emails(self, query: str, limit: int) -> list[EmailSummary]:
            assert query == "is:unread"
            assert limit == 2
            return messages_by_account[self.account.id]

    service = EmailService(AccountService(accounts), FakeClient)
    result = service.find_emails(account="all", query="is:unread", limit=2)

    assert [email.id for email in result.emails] == ["new", "middle"]
    assert result.count == 2
    assert result.accounts_queried == ["one@example.com", "two@example.com"]
    assert result.errors == []


def test_returns_partial_results_with_per_account_error() -> None:
    accounts = [
        Account(id="one", email="one@example.com"),
        Account(id="two", email="two@example.com"),
    ]

    class FakeClient:
        def __init__(self, account: Account) -> None:
            if account.id == "two":
                raise OSError("network unavailable")
            self.account = account

        def list_emails(self, query: str, limit: int) -> list[EmailSummary]:
            return [_summary(self.account.email, "available", 10)]

    result = EmailService(AccountService(accounts), FakeClient).find_emails(
        account="all", query="", limit=10
    )

    assert [email.id for email in result.emails] == ["available"]
    assert result.errors[0].account == "two@example.com"
    assert "network unavailable" in result.errors[0].error
