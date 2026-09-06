from email_mcp.models.email import Email
from email_mcp.services.email_service import EmailService


def run_get_email(
    service: EmailService,
    *,
    account: str,
    message_id: str,
) -> Email:
    return service.get_email(account=account, message_id=message_id)
