package com.example.blackbox.ipc;

import android.os.Binder;
import android.os.Message;
import android.util.Log;

import com.example.blackbox.api.BlackBoxActions;
import com.example.blackbox.api.BlackBoxMessageCodes;
import com.example.blackbox.api.BlackBoxStatusCodes;
import com.example.blackbox.api.BlackBoxStatuses;
import com.example.blackbox.core.ActionHandler;
import com.example.blackbox.core.BlackBoxExecutor;
import com.example.blackbox.core.RequestParser;
import com.example.blackbox.core.RequestRouter;
import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;
import com.example.blackbox.security.CallerVerifier;
import com.example.blackbox.security.PermissionGuard;
import com.example.blackbox.security.auth.AuthEnforcementMode;
import com.example.blackbox.security.auth.AuthSessionService;

import org.json.JSONObject;

public class RequestDispatcher {
    private static final String TAG_FLOW = "BlackBoxFlow";

    private final RequestParser requestParser;
    private final RequestRouter requestRouter;
    private final BlackBoxExecutor executor;
    private final ResponseMessenger responseMessenger;
    private final PermissionGuard permissionGuard;
    private final CallerVerifier callerVerifier;
    private final AuthSessionService authSessionService;
    private final AuthEnforcementMode authEnforcementMode;

    public RequestDispatcher(
            RequestParser requestParser,
            RequestRouter requestRouter,
            BlackBoxExecutor executor,
            ResponseMessenger responseMessenger,
            PermissionGuard permissionGuard,
            CallerVerifier callerVerifier,
            AuthSessionService authSessionService,
            AuthEnforcementMode authEnforcementMode
    ) {
        this.requestParser = requestParser;
        this.requestRouter = requestRouter;
        this.executor = executor;
        this.responseMessenger = responseMessenger;
        this.permissionGuard = permissionGuard;
        this.callerVerifier = callerVerifier;
        this.authSessionService = authSessionService;
        this.authEnforcementMode = authEnforcementMode;
    }

    public void dispatch(Message message) {
        RequestParser.ParseOutcome parseOutcome = requestParser.parse(message);
        // Si el contrato no se puede parsear, solo respondemos cuando existe replyTo;
        // sin canal de vuelta no hay forma segura de devolver errores de protocolo.
        if (!parseOutcome.isSuccess()) {
            if (parseOutcome.getReplyTo() != null) {
                responseMessenger.sendResult(parseOutcome.getReplyTo(), parseOutcome.getError());
            }
            Log.w(TAG_FLOW, "REQUEST_DENIED reason=PARSE_ERROR");
            return;
        }

        BlackBoxRequest request = parseOutcome.getRequest();
        // En Messenger priorizamos sendingUid; el fallback cubre rutas donde Android no lo informa
        // y evita autorizar una solicitud sin identidad efectiva.
        int callerUid = message.sendingUid > 0 ? message.sendingUid : Binder.getCallingUid();

        Log.d(TAG_FLOW, "REQUEST_RECEIVED request_id=" + request.getRequestId() + " action=" + request.getAction());

        // Primera barrera runtime: replica el permiso signature del manifest contra el UID real
        // para no depender solo de la declaración estática del servicio.
        if (!permissionGuard.hasPermissionForUid(callerUid)) {
            responseMessenger.sendResult(
                    request.getReplyTo(),
                    BlackBoxResult.error(
                            request.getRequestId(),
                            BlackBoxStatusCodes.ERR_PERMISSION_DENIED,
                            "La aplicación solicitante no dispone del permiso de firma requerido"
                    )
            );
            Log.w(TAG_FLOW, "REQUEST_DENIED request_id=" + request.getRequestId() + " reason=PERMISSION_DENIED");
            return;
        }

        // Segunda barrera runtime: el permiso de firma demuestra confianza de certificado,
        // pero la allowlist reduce explícitamente qué paquetes pueden usar este IPC.
        if (!callerVerifier.isCallerAllowed(callerUid)) {
            responseMessenger.sendResult(
                    request.getReplyTo(),
                    BlackBoxResult.error(
                            request.getRequestId(),
                            BlackBoxStatusCodes.ERR_CALLER_UNAUTHORIZED,
                            "El paquete de la aplicación solicitante no está autorizado"
                    )
            );
            Log.w(
                    TAG_FLOW,
                    "REQUEST_DENIED request_id="
                            + request.getRequestId()
                            + " reason=CALLER_UNAUTHORIZED caller="
                            + callerVerifier.describeCaller(callerUid)
            );
            return;
        }

        String callerPackage = callerVerifier.resolveAllowedCallerPackage(callerUid);
        // El backend auth recibe el paquete autorizado resuelto por el servicio,
        // no un caller_package que el cliente pudiera inyectar en el payload.
        BlackBoxRequest effectiveRequest = request.withCallerPackage(callerPackage != null ? callerPackage : "unknown");

        Log.d(TAG_FLOW, "REQUEST_AUTHORIZED request_id=" + effectiveRequest.getRequestId());

        // La cancelación entra como mensaje IPC propio, pero se normaliza a una pseudo-acción
        // interna que apunta a un request_id ya en ejecución.
        if (effectiveRequest.getMessageCode() == BlackBoxMessageCodes.REQUEST_CANCEL) {
            handleCancel(effectiveRequest);
            return;
        }

        // En modo ENFORCED, las acciones protegidas se bloquean antes de llegar al handler;
        // en SHADOW se registra la decisión sin romper compatibilidad durante pruebas.
        BlackBoxResult authDecision = evaluateProtectedActionAuth(effectiveRequest);
        if (authDecision != null) {
            if (authEnforcementMode == AuthEnforcementMode.ENFORCED) {
                responseMessenger.sendResult(effectiveRequest.getReplyTo(), authDecision);
                Log.w(TAG_FLOW, "REQUEST_DENIED request_id=" + effectiveRequest.getRequestId() + " reason=AUTH_ENFORCED");
                return;
            }

            if (authEnforcementMode == AuthEnforcementMode.SHADOW) {
                Log.w(
                        TAG_FLOW,
                        "REQUEST_AUTH_SHADOW_DENY request_id="
                                + effectiveRequest.getRequestId()
                                + " action="
                                + effectiveRequest.getAction()
                                + " status_code="
                                + authDecision.getStatusCode()
                );
            }
        }

        ActionHandler handler = requestRouter.findHandler(effectiveRequest.getAction());
        if (handler == null) {
            responseMessenger.sendResult(
                    effectiveRequest.getReplyTo(),
                    BlackBoxResult.error(
                            effectiveRequest.getRequestId(),
                            BlackBoxStatusCodes.ERR_ACTION_UNKNOWN,
                            "Acción desconocida"
                    )
            );
            Log.w(TAG_FLOW, "REQUEST_DENIED request_id=" + effectiveRequest.getRequestId() + " reason=UNKNOWN_ACTION");
            return;
        }

        // El ACK solo confirma que la solicitud fue aceptada para ejecución asíncrona;
        // el éxito de negocio llega después como RESULT o ERROR terminal.
        responseMessenger.sendAck(effectiveRequest.getReplyTo(), effectiveRequest.getRequestId(), "Solicitud aceptada", "{}");

        Log.d(TAG_FLOW, "HANDLER_START request_id=" + effectiveRequest.getRequestId() + " action=" + effectiveRequest.getAction());
        executor.submit(effectiveRequest, handler, result -> {
            if (BlackBoxStatuses.TIMEOUT.equals(result.getStatus())) {
                Log.w(TAG_FLOW, "REQUEST_TIMEOUT request_id=" + result.getRequestId());
            } else {
                Log.d(TAG_FLOW, "HANDLER_RESULT request_id=" + result.getRequestId() + " status=" + result.getStatus());
            }
            responseMessenger.sendResult(effectiveRequest.getReplyTo(), result);
            Log.d(TAG_FLOW, "RESPONSE_SENT request_id=" + result.getRequestId());
        });
    }

    public void shutdown() {
        executor.shutdown();
    }

    private void handleCancel(BlackBoxRequest cancelRequest) {
        // Cancelar es best-effort: si el executor todavía conoce la tarea, se corta y se informa
        // el target_request_id; si ya terminó o nunca existió, el request de cancelación falla.
        boolean canceled = executor.cancel(cancelRequest.getTargetRequestId());
        if (canceled) {
            responseMessenger.sendResult(
                    cancelRequest.getReplyTo(),
                    BlackBoxResult.canceled(
                            cancelRequest.getTargetRequestId(),
                            BlackBoxStatusCodes.ERR_REQUEST_CANCELED,
                            "Solicitud cancelada",
                            0L
                    )
            );

            JSONObject ackJson = new JSONObject();
            try {
                ackJson.put("target_request_id", cancelRequest.getTargetRequestId());
            } catch (Exception ignored) {
            }
            responseMessenger.sendAck(
                    cancelRequest.getReplyTo(),
                    cancelRequest.getRequestId(),
                    "Cancelación aceptada",
                    ackJson.toString()
            );
            return;
        }

        responseMessenger.sendResult(
                cancelRequest.getReplyTo(),
                BlackBoxResult.error(
                        cancelRequest.getRequestId(),
                        BlackBoxStatusCodes.ERR_REQUEST_NOT_FOUND,
                        "target_request_id no encontrado"
                )
        );
    }

    private BlackBoxResult evaluateProtectedActionAuth(BlackBoxRequest request) {
        // La autorización auth está aislada de los handlers para que ninguna acción protegida
        // pueda olvidar validar session_id y seq antes de ejecutar lógica de dispositivo.
        if (authEnforcementMode == AuthEnforcementMode.OFF) {
            return null;
        }

        if (authSessionService == null) {
            return null;
        }

        if (!requiresAuthenticatedSession(request.getAction())) {
            return null;
        }

        return authSessionService.authorizeProtectedAction(request);
    }

    private boolean requiresAuthenticatedSession(String action) {
        // Lista cerrada del MVP: ping y acciones auth quedan abiertas,
        // mientras NFC y Bluetooth requieren sesión autenticada.
        if (action == null) {
            return false;
        }

        if (isAuthAction(action)) {
            return false;
        }

        return BlackBoxActions.NFC_READ_SIMULATED.equals(action)
                || BlackBoxActions.BLUETOOTH_GET_STATUS.equals(action);
    }

    private static boolean isAuthAction(String action) {
        return BlackBoxActions.AUTH_BEGIN.equals(action)
                || BlackBoxActions.AUTH_PROVE.equals(action)
                || BlackBoxActions.AUTH_REFRESH.equals(action);
    }
}
