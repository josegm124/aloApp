# Email MCP

Servidor MCP local, en Python, para consultar tres cuentas de Gmail con permisos de sólo
lectura:

- `personal_1` → `eguerrero2118@gmail.com`
- `personal_2` → `23guerrerojose@gmail.com`
- `personal_3` → `conjguerrero@gmail.com`

Expone exactamente las tres tools del MVP: `list_emails`, `get_email` y `search_emails`.
Acepta un alias, una dirección, una lista de cuentas o `all`; al consultar varias cuentas,
combina los mensajes, los ordena por fecha y conserva la cuenta de origen.

## Seguridad de los tokens en Ubuntu

Los tokens **no se guardan en `.env`, JSON, SQLite ni texto plano**. Se almacenan directamente
en GNOME Keyring usando la API Freedesktop Secret Service. El almacén del sistema permanece
cifrado en disco y se desbloquea con la sesión del usuario.

El servidor valida el backend antes de leer o escribir. Si Secret Service no está disponible,
falla de forma cerrada y no crea un fallback inseguro. El LLM sólo recibe los modelos
normalizados de correo; el token nunca forma parte de la salida MCP ni de los logs.

Consulta [SECURITY.md](docs/SECURITY.md) para conocer el modelo de amenazas y las limitaciones.

## 1. Requisitos

- Ubuntu con sesión de usuario y GNOME Keyring/Secret Service desbloqueado.
- Python 3.12 o posterior.
- Un proyecto de Google Cloud con Gmail API habilitada.
- Un cliente compatible con MCP por `stdio`.

Paquetes habituales de Ubuntu:

```bash
sudo apt update
sudo apt install python3-venv gnome-keyring libsecret-tools
```

## 2. Entorno Python

```bash
python3 -m venv .venv
source .venv/bin/activate
python -m pip install --upgrade pip
python -m pip install -e '.[dev]'
```

También se incluyen `requirements.txt` y `requirements-dev.txt` para un flujo basado en pip.

## 3. Crear el cliente OAuth de Google

1. Crea o selecciona un proyecto en Google Cloud.
2. Habilita **Gmail API**.
3. Configura la pantalla de consentimiento OAuth.
4. Si la aplicación está en modo de prueba, agrega las tres cuentas como usuarios de prueba.
5. Crea un OAuth Client ID de tipo **Desktop app**.
6. Descarga el JSON y guárdalo como `credentials/client_secret.json`.
7. Restringe sus permisos locales:

```bash
chmod 600 credentials/client_secret.json
```

El cliente OAuth también es sensible y la carpeta `credentials/` está ignorada por Git.
Sólo se solicita este scope:

```text
https://www.googleapis.com/auth/gmail.readonly
```

Guías oficiales: [quickstart de Gmail en Python](https://developers.google.com/workspace/gmail/api/quickstart/python)
y [búsqueda de mensajes](https://developers.google.com/workspace/gmail/api/guides/filtering).

## 4. Configuración local no secreta

Los valores predeterminados ya sirven para este proyecto. Si deseas cambiarlos:

```bash
cp .env.example .env
```

`.env` sólo contiene rutas, zona horaria y el nombre lógico del keyring. Nunca coloques allí
access tokens, refresh tokens, client secrets ni contraseñas.

## 5. Primera milestone: autenticar una cuenta

Comprueba primero que Python ve un backend Secret Service seguro:

```bash
email-mcp-auth keyring
```

Después autoriza la primera cuenta. Se abrirá el navegador y el código comprobará que Google
devuelva exactamente la cuenta esperada antes de persistir el token:

```bash
email-mcp-auth auth personal_1
email-mcp-auth status
```

Para completar las tres cuentas:

```bash
email-mcp-auth auth personal_2
email-mcp-auth auth personal_3
```

También puede usarse `email-mcp-auth auth all`; ejecutará tres consentimientos consecutivos.
Los tokens sobreviven los reinicios porque residen en GNOME Keyring.

## 6. Ejecutar y probar el MCP

Servidor `stdio`:

```bash
email-mcp
```

Que el proceso quede esperando sin imprimir nada es lo correcto: `stdout` está reservado para
el protocolo MCP. Para inspeccionarlo visualmente:

```bash
mcp dev src/email_mcp/main.py
```

Ejecutar pruebas y lint:

```bash
pytest
ruff check .
```

## 7. Configuración de un cliente MCP

Usa rutas absolutas. Un cliente con configuración JSON tipo `mcpServers` puede lanzar:

```json
{
  "mcpServers": {
    "email-mcp": {
      "command": "/absolute/path/to/aloApp/mcp/email-mcp/.venv/bin/email-mcp",
      "args": []
    }
  }
}
```

No hace falta pasar tokens ni secretos en `env`. El proceso accede al keyring de la misma
sesión Ubuntu en la que se ejecuta el cliente MCP.

## 8. Contrato de tools

### `list_emails`

Filtros: `account`, `from_date`, `to_date`, `unread`, `sender`, `subject`, `limit`.
`from_date` y `to_date` son inclusivas y usan `America/Mexico_City` por defecto. Internamente
se convierten a epoch seconds para evitar que Gmail interprete las fechas en PST.

Ejemplo:

```json
{
  "account": "all",
  "from_date": "2026-08-16",
  "to_date": "2026-08-16",
  "unread": true,
  "limit": 10
}
```

### `get_email`

Recibe una sola `account` y el `message_id` devuelto por una lista o búsqueda. Devuelve
remitente, destinatarios, asunto, fecha, cuerpo, labels, adjuntos disponibles y `thread_id`.
No descarga el contenido de los adjuntos.

### `search_emails`

Añade filtros `recipient` y `keywords` a los filtros de búsqueda. Se apoya en la sintaxis de
Gmail Search y mantiene el resultado normalizado, sin devolver la respuesta cruda de Google.

Cuando `account="all"`, `limit` es global: se solicitan hasta `limit` candidatos por cuenta,
se combinan por fecha y se devuelven como máximo `limit`. Si una cuenta falla, las demás pueden
devolver resultados y la respuesta incluye un arreglo `errors` por cuenta.

## Estructura

```text
src/email_mcp/
├── main.py                  # MCPServer y registro de tres tools
├── cli.py                   # autorización interactiva fuera del MCP
├── app.py                   # composición de dependencias
├── auth/                    # OAuth y GNOME Keyring
├── config/                  # cuentas y settings
├── models/                  # modelos normalizados
├── providers/               # Gmail API y constructor de consultas
├── services/                # selección y combinación de cuentas
└── tools/                   # handlers de las tools MCP
```

## Diagnóstico de GNOME Keyring

En una sesión gráfica normal el llavero suele estar ya disponible. En un entorno headless,
Secret Service necesita una sesión D-Bus y un keyring desbloqueado. No uses un backend
`PlaintextKeyring` como solución temporal. Ejecuta de nuevo:

```bash
email-mcp-auth keyring
```

La documentación de [`keyring`](https://keyring.readthedocs.io/en/stable/) describe la
configuración de Secret Service en Linux y sesiones sin interfaz gráfica.

