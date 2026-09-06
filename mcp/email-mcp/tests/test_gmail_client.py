import base64
from unittest.mock import MagicMock

from email_mcp.models.account import Account
from email_mcp.providers.gmail_client import GmailClient


def _encoded(text: str) -> str:
    return base64.urlsafe_b64encode(text.encode()).decode().rstrip("=")


def test_lists_normalized_message_metadata() -> None:
    service = MagicMock()
    messages = service.users.return_value.messages.return_value
    messages.list.return_value.execute.return_value = {"messages": [{"id": "m1"}]}
    messages.get.return_value.execute.return_value = {
        "id": "m1",
        "threadId": "t1",
        "internalDate": "1786968000000",
        "labelIds": ["INBOX", "UNREAD"],
        "snippet": "A short preview",
        "payload": {
            "headers": [
                {"name": "From", "value": "GitHub <noreply@github.com>"},
                {"name": "To", "value": "José <jose@example.com>"},
                {"name": "Subject", "value": "Security alert"},
            ]
        },
    }

    client = GmailClient(Account(id="personal_1", email="one@example.com"), service)
    result = client.list_emails("is:unread", 10)

    assert len(result) == 1
    assert result[0].id == "m1"
    assert result[0].thread_id == "t1"
    assert result[0].account == "one@example.com"
    assert result[0].sender == "GitHub <noreply@github.com>"
    assert result[0].recipients == ["José <jose@example.com>"]
    assert result[0].unread is True
    messages.list.assert_called_once_with(
        userId="me", q="is:unread", maxResults=10, includeSpamTrash=False
    )


def test_get_email_prefers_plain_body_and_lists_attachments() -> None:
    service = MagicMock()
    messages = service.users.return_value.messages.return_value
    messages.get.return_value.execute.return_value = {
        "id": "m2",
        "threadId": "t2",
        "internalDate": "1786968000000",
        "labelIds": ["INBOX"],
        "snippet": "Preview",
        "payload": {
            "mimeType": "multipart/mixed",
            "headers": [
                {"name": "From", "value": "sender@example.com"},
                {"name": "To", "value": "receiver@example.com"},
                {"name": "Subject", "value": "Invoice"},
            ],
            "parts": [
                {
                    "mimeType": "text/plain",
                    "filename": "",
                    "body": {"data": _encoded("Hello from the body")},
                },
                {
                    "mimeType": "application/pdf",
                    "filename": "invoice.pdf",
                    "body": {"attachmentId": "a1", "size": 1200},
                },
            ],
        },
    }

    client = GmailClient(Account(id="personal_1", email="one@example.com"), service)
    result = client.get_email("m2")

    assert result.body == "Hello from the body"
    assert result.unread is False
    assert result.attachments[0].id == "a1"
    assert result.attachments[0].filename == "invoice.pdf"
    assert result.attachments[0].size == 1200
