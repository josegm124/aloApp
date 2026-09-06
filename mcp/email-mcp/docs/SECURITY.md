# Seguridad

## Activos protegidos

- Access tokens y refresh tokens de las tres cuentas.
- El cliente OAuth descargado de Google Cloud.
- El contenido de los correos consultados en tiempo de ejecución.

## Controles del MVP

- Scope único: `gmail.readonly`.
- Un token independiente por alias de cuenta.
- Tokens almacenados como secretos de GNOME Keyring/Secret Service.
- Rechazo explícito de backends que no sean Secret Service.
- Ningún fallback a `.env`, JSON o archivo de tokens.
- `credentials/`, `tokens/` y `.env` ignorados por Git.
- Validación de que la cuenta autorizada coincide con el alias esperado.
- Tools MCP marcadas como read-only.
- No hay tools de envío, modificación, archivado ni eliminación.
- No se registran cuerpos ni credenciales.
- Los adjuntos sólo se enumeran; su contenido no se devuelve.

## Qué significa “cifrado” aquí

GNOME Keyring mantiene su almacén cifrado en disco. La clave de desbloqueo está ligada a la
sesión del usuario, no a una variable de entorno del proyecto. Mientras el llavero está
desbloqueado, un proceso ejecutado por ese mismo usuario puede pedir el secreto; éste es el
comportamiento esperado de un gestor de credenciales de escritorio.

Esto protege frente a la copia offline del disco o del repositorio, pero no frente a malware o
un proceso ya comprometido que se ejecute como el mismo usuario dentro de una sesión
desbloqueada. Para ese riesgo se requieren aislamiento del host, cifrado de disco, actualizaciones
del sistema y control de acceso a la sesión.

## Archivos y permisos

`credentials/client_secret.json` no contiene contraseñas de Gmail, pero sí el secreto del
cliente OAuth. Debe mantenerse fuera de Git y con modo `0600`:

```bash
chmod 600 credentials/client_secret.json
```

El directorio `tokens/` queda reservado e ignorado por defensa en profundidad. La implementación
actual no escribe tokens allí.

## Fase de escritura futura

Antes de habilitar modificaciones se deben separar scopes, introducir confirmación explícita para
acciones destructivas o de envío, registrar sólo metadatos de auditoría y añadir pruebas contra
confused-deputy/prompt injection. No debe ampliarse el scope del MVP de lectura silenciosamente.

