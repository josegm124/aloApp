import pytest
from mcp import Client

import email_mcp.main as server_module
from email_mcp.main import mcp
from email_mcp.models.email import EmailListResult


@pytest.fixture
def anyio_backend() -> str:
    return "asyncio"


@pytest.mark.anyio
async def test_server_exposes_exactly_the_three_mvp_tools() -> None:
    async with Client(mcp, raise_exceptions=True) as client:
        page = await client.list_tools()

    assert {tool.name for tool in page.tools} == {
        "list_emails",
        "get_email",
        "search_emails",
    }


@pytest.mark.anyio
async def test_list_tool_returns_structured_content(monkeypatch: pytest.MonkeyPatch) -> None:
    class FakeQueryBuilder:
        def build(self, **filters: object) -> str:
            assert filters["unread"] is True
            return "is:unread"

    class FakeEmailService:
        def find_emails(self, *, account: object, query: str, limit: int) -> EmailListResult:
            assert account == "all"
            assert query == "is:unread"
            assert limit == 5
            return EmailListResult(emails=[], count=0, accounts_queried=["one@example.com"])

    monkeypatch.setattr(server_module, "get_query_builder", FakeQueryBuilder)
    monkeypatch.setattr(server_module, "get_email_service", FakeEmailService)

    async with Client(mcp, raise_exceptions=True) as client:
        result = await client.call_tool(
            "list_emails",
            {"account": "all", "unread": True, "limit": 5},
        )

    assert result.is_error is False
    assert result.structured_content == {
        "emails": [],
        "count": 0,
        "accounts_queried": ["one@example.com"],
        "errors": [],
    }
