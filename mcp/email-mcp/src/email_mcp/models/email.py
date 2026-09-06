from datetime import datetime

from pydantic import BaseModel, ConfigDict, Field


class Attachment(BaseModel):
    model_config = ConfigDict(frozen=True)

    id: str | None = Field(description="Identificador de Gmail para el adjunto.")
    filename: str
    mime_type: str
    size: int = Field(ge=0)


class EmailSummary(BaseModel):
    model_config = ConfigDict(frozen=True)

    id: str = Field(description="ID inmutable del mensaje en Gmail.")
    thread_id: str = Field(description="ID de la conversación en Gmail.")
    account: str = Field(description="Cuenta de Gmail que contiene el mensaje.")
    sender: str
    recipients: list[str]
    subject: str
    date: datetime
    unread: bool
    snippet: str


class Email(EmailSummary):
    body: str
    labels: list[str]
    attachments: list[Attachment]


class AccountError(BaseModel):
    model_config = ConfigDict(frozen=True)

    account: str
    error: str


class EmailListResult(BaseModel):
    model_config = ConfigDict(frozen=True)

    emails: list[EmailSummary]
    count: int = Field(ge=0)
    accounts_queried: list[str]
    errors: list[AccountError] = Field(default_factory=list)
