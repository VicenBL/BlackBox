# BlackBox

BlackBox es un middleware Android en Java basado en `Bound Service` + `Messenger`. Expone un único servicio IPC para que aplicaciones cliente soliciten acciones de dispositivo, como NFC o Bluetooth, sin acoplarse a la implementación interna.

## Objetivo

Desacoplar capacidades de dispositivo detrás de un contrato IPC estable, validado y versionado. El cliente envía solicitudes con `Bundle`, BlackBox valida seguridad/contrato, ejecuta la acción en segundo plano y devuelve respuestas estandarizadas.

## Estado actual del MVP

Implementado en este repo:

- Servicio Android exportado protegido por permiso `signature`.
- Contrato IPC v1 con validación estricta de versión, request id, `replyTo`, timeout, JSON y metadata auth.
- Pipeline interno: `RequestParser` → `PermissionGuard`/`CallerVerifier` → `RequestDispatcher` → `RequestRouter` → `BlackBoxExecutor` → `ResponseMessenger`.
- Auth backend activado por `BlackBoxSecurity.AUTH_BACKEND_ENABLED = true`.
- Auth en modo `ENFORCED` para acciones protegidas.
- Estado de sesiones y nonces en memoria, no persistente.

Acciones disponibles:

- `blackbox.ping`, health check sin sesión auth.
- `auth.begin`, inicio de challenge.
- `auth.prove`, prueba de autenticación.
- `auth.refresh`, renovación de sesión autenticada.
- `nfc.read.simulated`, acción protegida.
- `bluetooth.get.status`, acción protegida.

Acciones protegidas actualmente:

- `nfc.read.simulated`
- `bluetooth.get.status`

`blackbox.ping` y las acciones `auth.*` no requieren sesión autenticada previa.

## Arquitectura

```text
Cliente externo
   ↓ Messenger/Bundle
BlackBoxService + IncomingMessageHandler
   ↓
RequestParser
   ↓
PermissionGuard + CallerVerifier
   ↓
RequestDispatcher + AuthSessionService
   ↓
RequestRouter
   ↓
BlackBoxExecutor
   ↓
ActionHandler
   ↓
ResponseMessenger
```

Paquetes principales:

```text
com.example.blackbox
├── api/          # Constantes públicas del contrato IPC y seguridad
├── ipc/          # Servicio, dispatcher, entrada/salida Messenger
├── core/         # Parser, router y executor asíncrono
├── handlers/     # Implementación de acciones públicas
├── adapters/     # Acceso a capacidades Android o simuladas
├── security/     # Permisos, allowlist y auth
└── model/        # DTOs internos de solicitud/respuesta
```

## Seguridad

BlackBox aplica seguridad por capas:

1. **Manifest**
   - Permiso custom: `com.example.blackbox.permission.BIND_BLACKBOX_SERVICE`.
   - `protectionLevel="signature"`.
   - El servicio está exportado intencionalmente, pero exige ese permiso.

2. **Runtime permission guard**
   - `PermissionGuard` vuelve a comprobar el permiso contra el UID efectivo.
   - Esto evita depender solo de la protección declarativa del manifest.

3. **Allowlist de paquetes**
   - `CallerVerifier` resuelve los paquetes reales asociados al UID.
   - Solo permite paquetes configurados en `BlackBoxSecurity.DEFAULT_ALLOWED_CALLERS` más el propio paquete para desarrollo interno.

4. **Contexto auth confiable**
   - El `caller_package` enviado al backend se resuelve desde `PackageManager`.
   - No se acepta como dato arbitrario enviado por el cliente.

5. **Auth de acciones protegidas**
   - `RequestDispatcher` bloquea las acciones protegidas antes de llegar al handler.
   - La sesión debe estar autenticada y cada llamada debe usar `seq` estrictamente creciente.

Pendientes de hardening antes de producción:

- Revisar o retirar `com.example.blackbox.action.SET_AUTH_BACKEND_URL`.
- Restringir `network_security_config` a hosts concretos o migrar a HTTPS.
- Decidir si `blackbox_auth_backend_prefs` debe excluirse de backups.
- Sustituir URLs/mock de desarrollo por configuración productiva segura.

## Contrato IPC v1

### Códigos de mensaje

| Código | Nombre            | Uso                                |
| -----: | ----------------- | ---------------------------------- |
|  `100` | `REQUEST_EXECUTE` | Ejecutar una acción                |
|  `101` | `REQUEST_CANCEL`  | Cancelar una solicitud en curso    |
|  `102` | `REQUEST_PING`    | Ping normalizado a `blackbox.ping` |
|  `200` | `RESPONSE_RESULT` | Resultado terminal no-error        |
|  `201` | `RESPONSE_ERROR`  | Error terminal                     |
|  `202` | `RESPONSE_ACK`    | Aceptación no terminal             |
|  `300` | `EVENT_PROGRESS`  | Reservado/opcional                 |

### Campos de solicitud

Campos base:

- `protocol_version` (`int`): debe coincidir con la versión actual.
- `request_id` (`String`): correlativo del cliente.
- `replyTo` (`Messenger`): canal obligatorio de respuesta.
- `action` (`String`): obligatorio para `REQUEST_EXECUTE`.
- `payload_json` (`String`): objeto JSON válido para `REQUEST_EXECUTE`.
- `timeout_ms` (`long`, opcional): rango permitido `1000..30000`, default `8000`.
- `target_request_id` (`String`): obligatorio en `REQUEST_CANCEL`.

Campos auth:

- `session_id` (`String`, máximo 128 chars): requerido para `auth.prove`, `auth.refresh` y acciones protegidas.
- `seq` (`byte|short|int|long`): requerido para `auth.prove`, `auth.refresh` y acciones protegidas; debe ser `>= 1` y estrictamente creciente por sesión.
- `nonce` (`String`): requerido para `auth.begin` y `auth.prove`; formato `[A-Za-z0-9_-]{16,256}`.
- `proof` (`String`, máximo 2048 chars): requerido para `auth.prove`; el servicio exige longitud mínima de 8.

### Campos de respuesta

- `request_id`
- `status`: `OK`, `ERROR`, `CANCELED` o `TIMEOUT`.
- `status_code`
- `message`
- `data_json`
- `elapsed_ms`

`RESPONSE_ACK` no significa éxito de negocio. Solo indica que la solicitud pasó validación inicial y fue aceptada para ejecución asíncrona. En `REQUEST_EXECUTE`, el cliente debe esperar un `RESPONSE_RESULT` o `RESPONSE_ERROR` terminal con el mismo `request_id`. En `REQUEST_CANCEL`, el `ACK` corresponde al request de cancelación y el resultado `CANCELED`, si aplica, se emite con el `target_request_id`.

### Cancelación

`REQUEST_CANCEL` usa `target_request_id` para cancelar una tarea ya aceptada. Si el executor aún conoce la tarea:

- envía un resultado terminal `CANCELED` para el `target_request_id`;
- envía un `ACK` para el request de cancelación.

Si la tarea ya terminó o no existe, la cancelación responde con `ERR_REQUEST_NOT_FOUND`.

## Flujo auth

Flujo esperado para acceder a acciones protegidas:

1. Cliente envía `auth.begin` con `nonce`.
2. BlackBox pide challenge al backend si está activo.
3. Respuesta devuelve `session_id`, `nonce`, TTLs y `next_seq = 1`.
4. Cliente envía `auth.prove` con `session_id`, `seq = 1`, `nonce` y `proof`.
5. Si backend/local valida, la sesión pasa a `AUTHENTICATED` y devuelve el siguiente `seq`.
6. Acciones protegidas envían `session_id` + `seq` creciente.
7. `auth.refresh` extiende TTL de sesión autenticada y también consume `seq`.

Errores auth comunes:

| Código                         | Significado                                   |
| ------------------------------ | --------------------------------------------- |
| `ERR_AUTH_REQUIRED`            | Falta sesión válida para una acción protegida |
| `ERR_AUTH_SESSION_EXPIRED`     | Sesión o nonce expirado/no disponible         |
| `ERR_AUTH_NONCE_REPLAY`        | Nonce ya consumido                            |
| `ERR_AUTH_SEQ_INVALID`         | `seq` no es estrictamente creciente           |
| `ERR_AUTH_PROOF_INVALID`       | `proof` rechazado o no cumple política mínima |
| `ERR_AUTH_BACKEND_UNAVAILABLE` | No se pudo contactar con el backend auth      |

Importante: `InMemorySessionStore` e `InMemoryNonceStore` son process-local. Si Android mata el proceso, las sesiones activas se pierden y el cliente debe reiniciar el flujo auth.

## Backend auth mock / desarrollo

Con `AUTH_BACKEND_ENABLED = true`, BlackBox usa `HttpAuthBackendGateway` contra estos endpoints:

- `POST /auth/challenge`
- `POST /auth/verify`
- `POST /auth/refresh`

Payloads relevantes:

- `client_instance_id`
- `caller_package`
- `requested_at_ms`
- `session_id`
- `nonce`
- `proof`
- `seq`

Resolución de URL:

1. Override persistido en `SharedPreferences`, si es válido.
2. URL por defecto en dispositivo físico: `http://blackbox-mock.local:8080`.
3. URL de emulador Android: `http://10.0.2.2:8080`.
4. Fallback localhost en el gateway.

Override runtime de desarrollo:

- Acción: `com.example.blackbox.action.SET_AUTH_BACKEND_URL`.
- Extra: `auth_backend_url`.
- Formato aceptado: `http://host:port`.

Advertencia: `network_security_config.xml` permite HTTP cleartext globalmente para facilitar pruebas LAN/emulador. Esto es conveniente para el mock, pero no es una configuración final de producción.

## Acciones MVP

### `blackbox.ping`

- No requiere metadata auth.
- Devuelve estado básico del servicio, protocolo y hora del servidor.

### `auth.begin`

Requiere:

- `nonce`

Devuelve en `data_json`:

- `auth_state = CHALLENGED`
- `session_id`
- `nonce`
- `nonce_ttl_ms`
- `session_ttl_ms`
- `next_seq = 1`

### `auth.prove`

Requiere:

- `session_id`
- `seq`
- `nonce`
- `proof`

Devuelve sesión autenticada y `next_seq` si la prueba es válida.

### `auth.refresh`

Requiere:

- `session_id`
- `seq`

Extiende TTL de una sesión autenticada y devuelve el siguiente `seq`.

### `nfc.read.simulated`

Acción protegida. Requiere `session_id` y `seq` creciente.

Payload opcional:

```json
{
  "simulate_delay_ms": 300
}
```

`simulate_delay_ms` se acota entre `0` y `5000` para no bloquear workers indefinidamente.

### `bluetooth.get.status`

Acción protegida. Requiere `session_id` y `seq` creciente.

Devuelve:

- `supported`
- `enabled`
- `connected = false` en el MVP
- `connected_device_name = null` en el MVP
- `package`

Si Android lanza `SecurityException` por permisos Bluetooth runtime, el gateway degrada a `enabled = false` en lugar de romper el contrato IPC.

## Configuración Android y backups

- `android.permission.INTERNET` existe para llamadas HTTP al backend auth.
- `network_security_config.xml` es permisivo para desarrollo y permite cleartext global.
- `backup_rules.xml` y `data_extraction_rules.xml` documentan una decisión pendiente: el override de backend auth se guarda en SharedPreferences y debería excluirse o eliminarse antes de producción si apunta a entornos de desarrollo.

## Tests y validación

Hay tests JVM/Robolectric para:

- contrato de parsing IPC y compatibilidad con requests legacy;
- validación de metadata auth;
- máquina de estados de sesión;
- consumo único de nonce;
- monotonía de `seq`;
- integración fake con backend auth;
- compatibilidad DTO de `BlackBoxRequest`.

Comando sugerido:

```bash
./gradlew :app:testDebugUnitTest
```

## Observabilidad

Tag principal de logs:

- `BlackBoxFlow`

Eventos destacados:

- `SERVICE_CREATED`
- `BIND_ACCEPTED` / `BIND_REJECTED`
- `REQUEST_RECEIVED`
- `REQUEST_AUTHORIZED` / `REQUEST_DENIED`
- `HANDLER_START`
- `HANDLER_RESULT`
- `REQUEST_TIMEOUT`
- `RESPONSE_SENT`
- `AUTH_BACKEND_URL_UPDATED` / `AUTH_BACKEND_URL_REJECTED`

## Documentación complementaria

- `docs/blackbox-ipc-v1.md`
- `docs/architecture-decisions.md`
- `docs/implementation-log.md`
