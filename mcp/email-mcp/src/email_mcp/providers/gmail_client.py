import base64
import binascii
import re
from collections.abc import Iterable
from datetime import UTC, datetime
from email.header import decode_header
from email.utils import getaddresses, parsedate_to_datetime
from html.parser import HTMLParser
from typing import Any

from email_mcp.models.account import Account
from email_mcp.models.email import Attachment, Email, EmailSummary

_METADATA_HEADERS = ["From", "To", "Cc", "Bcc", "Subject", "Date"]


class _HTMLTextExtractor(HTMLParser):
    _BLOCK_TAGS = {
        "address",
        "article",
        "blockquote",
        "br",
        "div",
        "footer",
        "h1",
        "h2",
        "h3",
        "h4",
        "h5",
        "h6",
        "header",
        "li",
        "p",
        "pre",
        "section",
        "table",
        "tr",
    }

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.fragments: list[str] = []
        self._ignored_depth = 0

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        del attrs
        if tag in {"script", "style", "head"}:
            self._ignored_depth += 1
        elif not self._ignored_depth and tag in self._BLOCK_TAGS:
            self.fragments.append("\n")

    def handle_endtag(self, tag: str) -> None:
        if tag in {"script", "style", "head"} and self._ignored_depth:
            self._ignored_depth -= 1
        elif not self._ignored_depth and tag in self._BLOCK_TAGS:
            self.fragments.append("\n")

    def handle_data(self, data: str) -> None:
        if not self._ignored_depth:
            self.fragments.append(data)

    def text(self) -> str:
        text = "".join(self.fragments).replace("\r", "")
        text = re.sub(r"[ \t]+", " ", text)
        text = re.sub(r" *\n *", "\n", text)
        return re.sub(r"\n{3,}", "\n\n", text).strip()


class GmailClient:
    def __init__(self, account: Account, service: Any) -> None:
        self._account = account
        self._service = service

    def list_emails(self, query: str, limit: int) -> list[EmailSummary]:
        response = (
            self._service.users()
            .messages()
            .list(
                userId="me",
                q=query or None,
                maxResults=limit,
                includeSpamTrash=False,
            )
            .execute()
        )
        message_refs = response.get("messages", [])
        summaries: list[EmailSummary] = []
        for message_ref in message_refs:
            message = (
                self._service.users()
                .messages()
                .get(
                    userId="me",
                    id=message_ref["id"],
                    format="metadata",
                    metadataHeaders=_METADATA_HEADERS,
                )
                .execute()
            )
            summaries.append(self._normalize_summary(message))
        return summaries

    def get_email(self, message_id: str) -> Email:
        if not message_id.strip():
            raise ValueError("message_id no puede estar vacío.")
        message = (
            self._service.users()
            .messages()
            .get(userId="me", id=message_id.strip(), format="full")
            .execute()
        )
        payload = message.get("payload", {})
        summary = self._normalize_summary(message)
        body = self._extract_body(message["id"], payload)
        attachments = self._extract_attachments(payload)
        return Email(
            **summary.model_dump(),
            body=body,
            labels=sorted(message.get("labelIds", [])),
            attachments=attachments,
        )

    def _normalize_summary(self, message: dict[str, Any]) -> EmailSummary:
        headers = self._header_map(message.get("payload", {}).get("headers", []))
        return EmailSummary(
            id=message["id"],
            thread_id=message.get("threadId", ""),
            account=self._account.email,
            sender=self._decoded_header(headers.get("from", "")) or "(remitente desconocido)",
            recipients=self._recipients(headers),
            subject=self._decoded_header(headers.get("subject", "")) or "(sin asunto)",
            date=self._message_datetime(message, headers.get("date")),
            unread="UNREAD" in message.get("labelIds", []),
            snippet=str(message.get("snippet", "")),
        )

    @staticmethod
    def _header_map(headers: Iterable[dict[str, str]]) -> dict[str, str]:
        result: dict[str, str] = {}
        for header in headers:
            name = header.get("name", "").casefold()
            if name and name not in result:
                result[name] = header.get("value", "")
        return result

    @classmethod
    def _recipients(cls, headers: dict[str, str]) -> list[str]:
        values = [
            cls._decoded_header(headers[name]) for name in ("to", "cc", "bcc") if headers.get(name)
        ]
        recipients: list[str] = []
        for display_name, address in getaddresses(values):
            if not address:
                continue
            recipients.append(f"{display_name} <{address}>" if display_name else address)
        return recipients

    @staticmethod
    def _decoded_header(value: str) -> str:
        decoded: list[str] = []
        for fragment, encoding in decode_header(value):
            if isinstance(fragment, bytes):
                try:
                    decoded.append(fragment.decode(encoding or "utf-8", errors="replace"))
                except LookupError:
                    decoded.append(fragment.decode("utf-8", errors="replace"))
            else:
                decoded.append(fragment)
        return "".join(decoded).strip()

    @staticmethod
    def _message_datetime(message: dict[str, Any], date_header: str | None) -> datetime:
        internal_date = message.get("internalDate")
        if internal_date is not None:
            try:
                return datetime.fromtimestamp(int(internal_date) / 1000, tz=UTC)
            except (TypeError, ValueError, OverflowError):
                pass
        if date_header:
            try:
                parsed = parsedate_to_datetime(date_header)
                if parsed.tzinfo is None:
                    parsed = parsed.replace(tzinfo=UTC)
                return parsed.astimezone(UTC)
            except (TypeError, ValueError, OverflowError):
                pass
        return datetime.fromtimestamp(0, tz=UTC)

    def _extract_body(self, message_id: str, payload: dict[str, Any]) -> str:
        plain_parts: list[str] = []
        html_parts: list[str] = []
        for part in self._walk_parts(payload):
            if part.get("filename"):
                continue
            mime_type = str(part.get("mimeType", "")).casefold()
            if mime_type not in {"text/plain", "text/html"}:
                continue
            text = self._decode_text_part(message_id, part)
            if not text:
                continue
            if mime_type == "text/plain":
                plain_parts.append(text)
            else:
                html_parts.append(text)

        if plain_parts:
            return "\n\n".join(part.strip() for part in plain_parts if part.strip())
        if html_parts:
            extractor = _HTMLTextExtractor()
            extractor.feed("\n".join(html_parts))
            extractor.close()
            return extractor.text()
        return ""

    def _decode_text_part(self, message_id: str, part: dict[str, Any]) -> str:
        body = part.get("body", {})
        data = body.get("data")
        if not data and body.get("attachmentId"):
            attachment = (
                self._service.users()
                .messages()
                .attachments()
                .get(
                    userId="me",
                    messageId=message_id,
                    id=body["attachmentId"],
                )
                .execute()
            )
            data = attachment.get("data")
        if not data:
            return ""
        try:
            decoded = self._decode_base64url(data)
        except (ValueError, binascii.Error):
            return ""
        charset = self._part_charset(part)
        try:
            return decoded.decode(charset, errors="replace")
        except LookupError:
            return decoded.decode("utf-8", errors="replace")

    @classmethod
    def _part_charset(cls, part: dict[str, Any]) -> str:
        headers = cls._header_map(part.get("headers", []))
        content_type = headers.get("content-type", "")
        match = re.search(r"charset\s*=\s*[\"']?([^;\"'\s]+)", content_type, re.I)
        return match.group(1) if match else "utf-8"

    @classmethod
    def _extract_attachments(cls, payload: dict[str, Any]) -> list[Attachment]:
        attachments: list[Attachment] = []
        for part in cls._walk_parts(payload):
            filename = str(part.get("filename", ""))
            if not filename:
                continue
            body = part.get("body", {})
            attachments.append(
                Attachment(
                    id=body.get("attachmentId"),
                    filename=filename,
                    mime_type=str(part.get("mimeType", "application/octet-stream")),
                    size=int(body.get("size", 0)),
                )
            )
        return attachments

    @classmethod
    def _walk_parts(cls, payload: dict[str, Any]) -> Iterable[dict[str, Any]]:
        yield payload
        for part in payload.get("parts", []):
            yield from cls._walk_parts(part)

    @staticmethod
    def _decode_base64url(value: str) -> bytes:
        padding = "=" * (-len(value) % 4)
        return base64.urlsafe_b64decode(value + padding)
