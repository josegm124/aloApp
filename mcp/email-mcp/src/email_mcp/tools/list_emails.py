from email_mcp.models.email import EmailListResult
from email_mcp.providers.gmail_query import GmailQueryBuilder
from email_mcp.services.account_service import AccountSelector
from email_mcp.services.email_service import EmailService


def run_list_emails(
    service: EmailService,
    query_builder: GmailQueryBuilder,
    *,
    account: AccountSelector,
    from_date: str | None,
    to_date: str | None,
    unread: bool | None,
    sender: str | None,
    subject: str | None,
    limit: int,
) -> EmailListResult:
    query = query_builder.build(
        from_date=from_date,
        to_date=to_date,
        unread=unread,
        sender=sender,
        subject=subject,
    )
    return service.find_emails(account=account, query=query, limit=limit)
