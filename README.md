# BlackBox

Middleware Android (Java) basado en `Bound Service` + `Messenger` para recibir solicitudes de aplicaciones externas, ejecutar acciones de dispositivo y devolver respuestas estandarizadas.

## Objetivo

Desacoplar la lógica de integración con capacidades de dispositivo (NFC, Bluetooth y futuras extensiones) para que las aplicaciones cliente consuman un único servicio IPC estable.

## Estado actual (MVP)

Implementado y operativo con:

- Servicio exportado protegido por permiso `signature`.
- Contrato IPC v1 con control de versión, validación y errores estandarizados.
- Pipeline interno: parser → seguridad → router → executor → respuesta.
- Acciones MVP:
  - `blackbox.ping`
  - `nfc.read.simulated`
  - `bluetooth.get.status`

## Arquitectura

- **Entrada IPC**: `BlackBoxService` + `IncomingMessageHandler` + `Messenger`.
- **Orquestación**: `RequestDispatcher`.
- **Validación de contrato**: `RequestParser`.
- **Seguridad en ejecución**: `PermissionGuard` + `CallerVerifier`.
- **Enrutado de acciones**: `RequestRouter`.
- **Ejecución asíncrona**: `BlackBoxExecutor` (con timeout y cancelación).
- **Salida al cliente**: `ResponseMessenger`.

## Seguridad

### 1) Seguridad en Manifest

- Permiso custom de firma:
  - `com.example.blackbox.permission.BIND_BLACKBOX_SERVICE`
- Servicio exportado protegido por dicho permiso.
- Acción única de bind:
  - `com.example.blackbox.action.BIND_BLACKBOX`

### 2) Seguridad en tiempo de ejecución

- Verificación del permiso efectivo del UID llamante.
- Verificación de paquete llamante autorizado (allowlist).
- Rechazo de solicitudes sin `replyTo`.
- Rechazo de acción desconocida con error estándar.

## Contrato IPC v1

### Códigos de mensaje

- `100` REQUEST_EXECUTE
- `101` REQUEST_CANCEL
- `102` REQUEST_PING
- `200` RESPONSE_RESULT
- `201` RESPONSE_ERROR
- `202` RESPONSE_ACK
- `300` EVENT_PROGRESS (opcional)

### Campos mínimos de solicitud

- `protocol_version` (int)
- `request_id` (UUID)
- `action` (string; para EXECUTE)
- `payload_json` (string JSON; para EXECUTE)
- `timeout_ms` (long; opcional)
- `target_request_id` (UUID; para CANCEL)

### Campos de respuesta

- `request_id`
- `status` (`OK | ERROR | CANCELED | TIMEOUT`)
- `status_code`
- `message`
- `data_json`
- `elapsed_ms`

## Flujo resumido de una solicitud

1. El cliente hace `bindService` con la acción de BlackBox.
2. `onBind()` valida acción y devuelve el `IBinder` del `Messenger`.
3. El mensaje entra por `IncomingMessageHandler`.
4. `RequestDispatcher` parsea y valida contrato.
5. Se aplican comprobaciones de seguridad en ejecución.
6. Se enruta la acción al handler correspondiente.
7. Se ejecuta en segundo plano con timeout/cancelación.
8. Se responde al cliente mediante `replyTo`.

## Estructura principal de paquetes

```text
com.example.blackbox
├── api/
├── ipc/
├── core/
├── handlers/
├── adapters/
├── security/
└── model/
```

## Integración de cliente (requisitos mínimos)

1. Estar firmado con el mismo certificado para poder usar el permiso `signature`.
2. Declarar y usar la acción de bind de BlackBox.
3. Enviar siempre `replyTo` y campos obligatorios del contrato v1.
4. Gestionar respuestas `ACK`, `RESULT` y `ERROR` por `request_id`.

## Observabilidad

- Tag de logs: `BlackBoxFlow`.
- Eventos clave por solicitud:
  - `REQUEST_RECEIVED`
  - `REQUEST_AUTHORIZED` / `REQUEST_DENIED`
  - `HANDLER_START`
  - `HANDLER_RESULT`
  - `RESPONSE_SENT`
  - `REQUEST_TIMEOUT`

## Documentación complementaria

- `docs/blackbox-ipc-v1.md`
- `docs/architecture-decisions.md`
- `docs/implementation-log.md`
