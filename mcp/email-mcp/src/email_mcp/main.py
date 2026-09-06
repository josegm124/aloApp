from typing import Annotated

from mcp.server import MCPServer
from mcp.types import ToolAnnotations
from pydantic import Field

from email_mcp.app import get_email_service, get_query_builder
from email_mcp.models.email import Email, EmailListResult
from email_mcp.services.account_service import AccountSelector
from email_mcp.tools.get_email import run_get_email
from email_mcp.tools.list_emails import run_list_emails
from email_mcp.tools.search_emails import run_search_emails

mcp = MCPServer("email-mcp")

AccountArgument = Annotated[
    AccountSelector,
    Field(
        description=(
            "Alias (personal_1, personal_2, personal_3), dirección Gmail, lista de cuentas o 'all'."
        )
    ),
]
DateArgument = Annotated[
    str | None,
    Field(description="Fecha inclusiva en formato YYYY-MM-DD."),
]
LimitArgument = Annotated[
    int,
    Field(ge=1, le=100, description="Máximo global de mensajes a devolver."),
]


@mcp.tool(
    title="Listar correos",
    annotations=ToolAnnotations(read_only_hint=True, open_world_hint=True),
)
async def list_emails(
    account: AccountArgument = "all",
    from_date: DateArgument = None,
    to_date: DateArgument = None,
    unread: Annotated[
        bool | None,
        Field(description="true: sólo no leídos; false: sólo leídos; null: ambos."),
    ] = None,
    sender: Annotated[str | None, Field(description="Texto o email del remitente.")] = None,
    subject: Annotated[
        str | None, Field(description="Texto que debe aparecer en el asunto.")
    ] = None,
    limit: LimitArgument = 10,
) -> EmailListResult:
    """Lista mensajes recientes aplicando filtros básicos y los combina entre cuentas."""
    return run_list_emails(
        get_email_service(),
        get_query_builder(),
        account=account,
        from_date=from_date,
        to_date=to_date,
        unread=unread,
        sender=sender,
        subject=subject,
        limit=limit,
    )


@mcp.tool(
    title="Abrir un correo",
    annotations=ToolAnnotations(read_only_hint=True, open_world_hint=True),
)
async def get_email(
    account: Annotated[
        str,
        Field(description="Una sola cuenta: alias o dirección Gmail; no acepta 'all'."),
    ],
    message_id: Annotated[
        str,
        Field(min_length=1, description="ID devuelto previamente por list_emails o search_emails."),
    ],
) -> Email:
    """Obtiene el contenido completo y metadatos normalizados de un mensaje."""
    return run_get_email(get_email_service(), account=account, message_id=message_id)


@mcp.tool(
    title="Buscar correos",
    annotations=ToolAnnotations(read_only_hint=True, open_world_hint=True),
)
async def search_emails(
    account: AccountArgument = "all",
    from_date: DateArgument = None,
    to_date: DateArgument = None,
    sender: Annotated[str | None, Field(description="Texto o email del remitente.")] = None,
    recipient: Annotated[str | None, Field(description="Texto o email del destinatario.")] = None,
    subject: Annotated[
        str | None, Field(description="Texto que debe aparecer en el asunto.")
    ] = None,
    keywords: Annotated[
        str | None,
        Field(description="Palabra o frase a buscar en el mensaje mediante Gmail Search."),
    ] = None,
    unread: Annotated[
        bool | None,
        Field(description="true: sólo no leídos; false: sólo leídos; null: ambos."),
    ] = None,
    limit: LimitArgument = 20,
) -> EmailListResult:
    """Busca mensajes por fecha, personas, asunto, palabras clave y estado de lectura."""
    return run_search_emails(
        get_email_service(),
        get_query_builder(),
        account=account,
        from_date=from_date,
        to_date=to_date,
        sender=sender,
        recipient=recipient,
        subject=subject,
        keywords=keywords,
        unread=unread,
        limit=limit,
    )


def run() -> None:
    mcp.run()


if __name__ == "__main__":
    run()
