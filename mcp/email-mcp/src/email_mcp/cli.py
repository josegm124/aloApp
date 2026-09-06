import argparse

from email_mcp.app import get_account_service, get_oauth_manager
from email_mcp.auth.google_oauth import AuthenticationRequiredError
from email_mcp.auth.token_store import SecureTokenStoreError


def _parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="email-mcp-auth",
        description="Administra la autorización OAuth sin exponer tokens al MCP ni al LLM.",
    )
    subparsers = parser.add_subparsers(dest="command", required=True)

    auth = subparsers.add_parser("auth", help="Autoriza una cuenta o todas en el navegador.")
    auth.add_argument("account", help="Alias, email o 'all'.")
    auth.add_argument(
        "--no-browser",
        action="store_true",
        help="Imprime el enlace para abrirlo manualmente en otro perfil o en incógnito.",
    )

    subparsers.add_parser(
        "status", help="Muestra qué cuentas tienen token (sin leerlo en pantalla)."
    )
    subparsers.add_parser("keyring", help="Verifica que GNOME Keyring/Secret Service esté activo.")
    return parser


def main() -> None:
    args = _parser().parse_args()
    accounts = get_account_service()
    oauth = get_oauth_manager()
    try:
        if args.command == "keyring":
            print(f"Backend seguro activo: {oauth.keyring_backend_name()}")
            return

        if args.command == "status":
            print(f"Backend seguro activo: {oauth.keyring_backend_name()}")
            for account in accounts.all:
                state = "autenticada" if oauth.has_token(account) else "pendiente"
                print(f"{account.id}: {account.email} — {state}")
            return

        for account in accounts.resolve(args.account):
            print(f"Iniciando autorización de {account.email}…")
            oauth.authorize(account, open_browser=not args.no_browser)
            print(f"OK: {account.email} quedó autenticada en GNOME Keyring.")
    except KeyboardInterrupt:
        raise SystemExit("Autorización cancelada; no se guardó ningún token.") from None
    except (AuthenticationRequiredError, SecureTokenStoreError, ValueError) as exc:
        raise SystemExit(f"Error: {exc}") from exc


if __name__ == "__main__":
    main()
