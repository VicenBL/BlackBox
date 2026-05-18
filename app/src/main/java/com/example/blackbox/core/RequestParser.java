package com.example.blackbox.core;

import android.os.Bundle;
import android.os.Message;
import android.os.Messenger;
import android.os.SystemClock;

import com.example.blackbox.api.BlackBoxActions;
import com.example.blackbox.api.BlackBoxBundleKeys;
import com.example.blackbox.api.BlackBoxMessageCodes;
import com.example.blackbox.api.BlackBoxStatusCodes;
import com.example.blackbox.api.ProtocolVersion;
import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.regex.Pattern;

public class RequestParser {
    // Límites públicos del contrato IPC v1: protegen al servicio de mensajes malformados
    // y mantienen tiempos de ejecución razonables para clientes externos.
    public static final long DEFAULT_TIMEOUT_MS = 8_000L;
    public static final long MIN_TIMEOUT_MS = 1_000L;
    public static final long MAX_TIMEOUT_MS = 30_000L;
    private static final int MAX_SESSION_ID_LENGTH = 128;
    private static final int MAX_PROOF_LENGTH = 2048;
    private static final Pattern NONCE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{16,256}$");

    private static final String INTERNAL_CANCEL_ACTION = "__internal.cancel__";

    public ParseOutcome parse(Message message) {
        Messenger replyTo = message.replyTo;
        Bundle data = message.getData() != null ? message.getData() : Bundle.EMPTY;

        String requestId = readString(data, BlackBoxBundleKeys.REQUEST_ID);
        // Sin Messenger de respuesta no podemos devolver un error de protocolo al cliente;
        // el dispatcher solo podrá registrar el rechazo.
        if (replyTo == null) {
            return ParseOutcome.error(
                    null,
                    BlackBoxResult.error(
                            safeRequestId(requestId),
                            BlackBoxStatusCodes.ERR_REPLY_TO_MISSING,
                            "Falta el campo replyTo en la solicitud"
                    )
            );
        }

        int protocolVersion = data.getInt(BlackBoxBundleKeys.PROTOCOL_VERSION, Integer.MIN_VALUE);
        // Fallar rápido ante versiones distintas evita interpretar un Bundle con forma
        // nueva o antigua como si siguiera el contrato actual.
        if (protocolVersion != ProtocolVersion.CURRENT) {
            return ParseOutcome.error(
                    replyTo,
                    BlackBoxResult.error(
                            safeRequestId(requestId),
                            BlackBoxStatusCodes.ERR_PROTOCOL_VERSION_UNSUPPORTED,
                            "La protocol_version no es compatible"
                    )
            );
        }

        if (isBlank(requestId)) {
            return ParseOutcome.error(
                    replyTo,
                    BlackBoxResult.error(
                            "desconocido",
                            BlackBoxStatusCodes.ERR_REQUEST_ID_MISSING,
                            "Falta el campo request_id"
                    )
            );
        }

        long timeoutMs = data.containsKey(BlackBoxBundleKeys.TIMEOUT_MS)
                ? data.getLong(BlackBoxBundleKeys.TIMEOUT_MS)
                : DEFAULT_TIMEOUT_MS;

        // El cliente propone timeout, pero el servicio acota la duración para proteger
        // el pool de ejecución frente a esperas excesivas.
        if (timeoutMs < MIN_TIMEOUT_MS || timeoutMs > MAX_TIMEOUT_MS) {
            return ParseOutcome.error(
                    replyTo,
                    BlackBoxResult.error(
                            requestId,
                            BlackBoxStatusCodes.ERR_TIMEOUT_INVALID,
                            "El campo timeout_ms está fuera de rango"
                    )
            );
        }

        // REQUEST_PING se normaliza como una acción más para reutilizar router, executor
        // y formato de respuesta sin crear un camino paralelo.
        switch (message.what) {
            case BlackBoxMessageCodes.REQUEST_PING:
                return ParseOutcome.success(new BlackBoxRequest(
                        protocolVersion,
                        requestId,
                        message.what,
                        BlackBoxActions.BLACKBOX_PING,
                        "{}",
                        timeoutMs,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        replyTo,
                        SystemClock.elapsedRealtime()
                ));

            case BlackBoxMessageCodes.REQUEST_EXECUTE:
                return parseExecute(protocolVersion, requestId, timeoutMs, data, replyTo, message.what);

            case BlackBoxMessageCodes.REQUEST_CANCEL:
                return parseCancel(protocolVersion, requestId, timeoutMs, data, replyTo, message.what);

            default:
                return ParseOutcome.error(
                        replyTo,
                        BlackBoxResult.error(
                            requestId,
                            BlackBoxStatusCodes.ERR_INTERNAL,
                            "Código de mensaje no reconocido"
                    )
            );
        }
    }

    private ParseOutcome parseExecute(
            int protocolVersion,
            String requestId,
            long timeoutMs,
            Bundle data,
            Messenger replyTo,
            int messageCode
    ) {
        String action = readString(data, BlackBoxBundleKeys.ACTION);
        if (isBlank(action)) {
            return ParseOutcome.error(
                    replyTo,
                    BlackBoxResult.error(
                            requestId,
                            BlackBoxStatusCodes.ERR_ACTION_MISSING,
                            "Falta el campo action"
                    )
            );
        }

        String payloadJson = data.getString(BlackBoxBundleKeys.PAYLOAD_JSON);
        if (isBlank(payloadJson) || !isJsonObject(payloadJson)) {
            return ParseOutcome.error(
                    replyTo,
                    BlackBoxResult.error(
                            requestId,
                            BlackBoxStatusCodes.ERR_PAYLOAD_INVALID_JSON,
                            "payload_json debe ser un objeto JSON válido"
                    )
            );
        }

        // Los campos auth son opcionales para compatibilidad con EXECUTE legado,
        // pero las acciones auth y protegidas aplican requisitos más estrictos luego.
        BlackBoxResult authValidationError = validateOptionalAuthContext(action, data, requestId);
        if (authValidationError != null) {
            return ParseOutcome.error(replyTo, authValidationError);
        }

        AuthContext authContext = parseOptionalAuthContext(data);

        return ParseOutcome.success(new BlackBoxRequest(
                protocolVersion,
                requestId,
                messageCode,
                action,
                payloadJson,
                timeoutMs,
                null,
                authContext.sessionId,
                authContext.seq,
                authContext.nonce,
                authContext.proof,
                null,
                replyTo,
                SystemClock.elapsedRealtime()
        ));
    }

    private ParseOutcome parseCancel(
            int protocolVersion,
            String requestId,
            long timeoutMs,
            Bundle data,
            Messenger replyTo,
            int messageCode
    ) {
        String targetRequestId = readString(data, BlackBoxBundleKeys.TARGET_REQUEST_ID);
        if (isBlank(targetRequestId)) {
            return ParseOutcome.error(
                    replyTo,
                    BlackBoxResult.error(
                            requestId,
                            BlackBoxStatusCodes.ERR_REQUEST_ID_MISSING,
                            "Falta el campo target_request_id"
                    )
            );
        }

        return ParseOutcome.success(new BlackBoxRequest(
                protocolVersion,
                requestId,
                messageCode,
                INTERNAL_CANCEL_ACTION,
                "{}",
                timeoutMs,
                targetRequestId,
                null,
                null,
                null,
                null,
                null,
                replyTo,
                SystemClock.elapsedRealtime()
        ));
    }

    private BlackBoxResult validateOptionalAuthContext(String action, Bundle data, String requestId) {
        // Bundle cruza procesos y puede traer tipos inesperados; validamos defensivamente
        // antes de construir el modelo interno que usarán seguridad y handlers.
        if (!isStringTypeSupported(data, BlackBoxBundleKeys.SESSION_ID)
                || !isStringTypeSupported(data, BlackBoxBundleKeys.NONCE)
                || !isStringTypeSupported(data, BlackBoxBundleKeys.PROOF)) {
            return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_UNSUPPORTED,
                    "Uno o más campos auth tienen un tipo no soportado");
        }

        String sessionId = readNullableTrimmed(data, BlackBoxBundleKeys.SESSION_ID);
        if (sessionId != null) {
            if (sessionId.isEmpty()) {
                return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_INVALID_FORMAT,
                        "session_id no puede estar vacío");
            }
            if (sessionId.length() > MAX_SESSION_ID_LENGTH) {
                return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_INVALID_RANGE,
                        "session_id supera la longitud máxima permitida");
            }
        }

        if (data.containsKey(BlackBoxBundleKeys.SEQ)) {
            if (!isSeqTypeSupported(data, BlackBoxBundleKeys.SEQ)) {
                return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_UNSUPPORTED,
                        "seq tiene un tipo no soportado");
            }

            long seqValue = data.getLong(BlackBoxBundleKeys.SEQ);
            if (seqValue < 1) {
                return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_INVALID_RANGE,
                        "seq debe ser mayor o igual a 1");
            }
        }

        String nonce = readNullableTrimmed(data, BlackBoxBundleKeys.NONCE);
        // El alfabeto del nonce evita espacios y caracteres de control al pasar por IPC,
        // logs y payloads JSON hacia el backend.
        if (nonce != null && !NONCE_PATTERN.matcher(nonce).matches()) {
            return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_INVALID_FORMAT,
                    "nonce tiene formato inválido");
        }

        String proof = readNullableTrimmed(data, BlackBoxBundleKeys.PROOF);
        if (proof != null) {
            if (proof.isEmpty()) {
                return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_INVALID_FORMAT,
                        "proof no puede estar vacío");
            }
            if (proof.length() > MAX_PROOF_LENGTH) {
                return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_INVALID_RANGE,
                        "proof supera la longitud máxima permitida");
            }
        }

        if (BlackBoxActions.AUTH_BEGIN.equals(action) && nonce == null) {
            return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_MISSING_FIELDS,
                    "Faltan campos auth para auth.begin");
        }

        if (BlackBoxActions.AUTH_PROVE.equals(action)
                && (sessionId == null || !data.containsKey(BlackBoxBundleKeys.SEQ) || nonce == null || proof == null)) {
            return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_MISSING_FIELDS,
                    "Faltan campos auth para auth.prove");
        }

        if (BlackBoxActions.AUTH_REFRESH.equals(action)
                && (sessionId == null || !data.containsKey(BlackBoxBundleKeys.SEQ))) {
            return authError(requestId, BlackBoxStatusCodes.ERR_AUTH_MISSING_FIELDS,
                    "Faltan campos auth para auth.refresh");
        }

        return null;
    }

    private static AuthContext parseOptionalAuthContext(Bundle data) {
        String sessionId = readNullableTrimmed(data, BlackBoxBundleKeys.SESSION_ID);
        Long seq = data.containsKey(BlackBoxBundleKeys.SEQ) ? data.getLong(BlackBoxBundleKeys.SEQ) : null;
        String nonce = readNullableTrimmed(data, BlackBoxBundleKeys.NONCE);
        String proof = readNullableTrimmed(data, BlackBoxBundleKeys.PROOF);
        return new AuthContext(sessionId, seq, nonce, proof);
    }

    private static boolean isJsonObject(String payloadJson) {
        try {
            new JSONObject(payloadJson);
            return true;
        } catch (JSONException exception) {
            return false;
        }
    }

    private static String readString(Bundle data, String key) {
        String value = data.getString(key);
        return value == null ? "" : value.trim();
    }

    private static String readNullableTrimmed(Bundle data, String key) {
        if (!data.containsKey(key)) {
            return null;
        }

        Object value = data.get(key);
        if (value == null) {
            return "";
        }

        if (!(value instanceof String)) {
            return null;
        }

        return ((String) value).trim();
    }

    private static boolean isSeqTypeSupported(Bundle data, String key) {
        Object value = data.get(key);
        return value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long;
    }

    private static boolean isStringTypeSupported(Bundle data, String key) {
        if (!data.containsKey(key)) {
            return true;
        }

        Object value = data.get(key);
        return value == null || value instanceof String;
    }

    private static BlackBoxResult authError(String requestId, int statusCode, String message) {
        return BlackBoxResult.error(requestId, statusCode, message);
    }

    private static String safeRequestId(String requestId) {
        return isBlank(requestId) ? "desconocido" : requestId;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    public static class ParseOutcome {
        private final BlackBoxRequest request;
        private final BlackBoxResult error;
        private final Messenger replyTo;

        private ParseOutcome(BlackBoxRequest request, BlackBoxResult error, Messenger replyTo) {
            this.request = request;
            this.error = error;
            this.replyTo = replyTo;
        }

        public static ParseOutcome success(BlackBoxRequest request) {
            return new ParseOutcome(request, null, request.getReplyTo());
        }

        public static ParseOutcome error(Messenger replyTo, BlackBoxResult error) {
            return new ParseOutcome(null, error, replyTo);
        }

        public boolean isSuccess() {
            return request != null;
        }

        public BlackBoxRequest getRequest() {
            return request;
        }

        public BlackBoxResult getError() {
            return error;
        }

        public Messenger getReplyTo() {
            return replyTo;
        }
    }

    private static class AuthContext {
        private final String sessionId;
        private final Long seq;
        private final String nonce;
        private final String proof;

        private AuthContext(String sessionId, Long seq, String nonce, String proof) {
            this.sessionId = sessionId;
            this.seq = seq;
            this.nonce = nonce;
            this.proof = proof;
        }
    }
}
