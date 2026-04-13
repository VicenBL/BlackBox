package com.example.blackbox.ipc;

import android.os.Binder;
import android.os.Message;
import android.util.Log;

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

import org.json.JSONObject;

public class RequestDispatcher {
    private static final String TAG_FLOW = "BlackBoxFlow";

    private final RequestParser requestParser;
    private final RequestRouter requestRouter;
    private final BlackBoxExecutor executor;
    private final ResponseMessenger responseMessenger;
    private final PermissionGuard permissionGuard;
    private final CallerVerifier callerVerifier;

    public RequestDispatcher(
            RequestParser requestParser,
            RequestRouter requestRouter,
            BlackBoxExecutor executor,
            ResponseMessenger responseMessenger,
            PermissionGuard permissionGuard,
            CallerVerifier callerVerifier
    ) {
        this.requestParser = requestParser;
        this.requestRouter = requestRouter;
        this.executor = executor;
        this.responseMessenger = responseMessenger;
        this.permissionGuard = permissionGuard;
        this.callerVerifier = callerVerifier;
    }

    public void dispatch(Message message) {
        RequestParser.ParseOutcome parseOutcome = requestParser.parse(message);
        if (!parseOutcome.isSuccess()) {
            if (parseOutcome.getReplyTo() != null) {
                responseMessenger.sendResult(parseOutcome.getReplyTo(), parseOutcome.getError());
            }
            Log.w(TAG_FLOW, "REQUEST_DENIED reason=PARSE_ERROR");
            return;
        }

        BlackBoxRequest request = parseOutcome.getRequest();
        int callerUid = message.sendingUid > 0 ? message.sendingUid : Binder.getCallingUid();

        Log.d(TAG_FLOW, "REQUEST_RECEIVED request_id=" + request.getRequestId() + " action=" + request.getAction());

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

        Log.d(TAG_FLOW, "REQUEST_AUTHORIZED request_id=" + request.getRequestId());

        if (request.getMessageCode() == BlackBoxMessageCodes.REQUEST_CANCEL) {
            handleCancel(request);
            return;
        }

        ActionHandler handler = requestRouter.findHandler(request.getAction());
        if (handler == null) {
            responseMessenger.sendResult(
                    request.getReplyTo(),
                    BlackBoxResult.error(
                            request.getRequestId(),
                            BlackBoxStatusCodes.ERR_ACTION_UNKNOWN,
                            "Acción desconocida"
                    )
            );
            Log.w(TAG_FLOW, "REQUEST_DENIED request_id=" + request.getRequestId() + " reason=UNKNOWN_ACTION");
            return;
        }

        responseMessenger.sendAck(request.getReplyTo(), request.getRequestId(), "Solicitud aceptada", "{}");

        Log.d(TAG_FLOW, "HANDLER_START request_id=" + request.getRequestId() + " action=" + request.getAction());
        executor.submit(request, handler, result -> {
            if (BlackBoxStatuses.TIMEOUT.equals(result.getStatus())) {
                Log.w(TAG_FLOW, "REQUEST_TIMEOUT request_id=" + result.getRequestId());
            } else {
                Log.d(TAG_FLOW, "HANDLER_RESULT request_id=" + result.getRequestId() + " status=" + result.getStatus());
            }
            responseMessenger.sendResult(request.getReplyTo(), result);
            Log.d(TAG_FLOW, "RESPONSE_SENT request_id=" + result.getRequestId());
        });
    }

    public void shutdown() {
        executor.shutdown();
    }

    private void handleCancel(BlackBoxRequest cancelRequest) {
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
}
