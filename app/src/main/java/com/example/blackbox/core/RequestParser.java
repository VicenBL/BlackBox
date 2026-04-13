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

public class RequestParser {
    public static final long DEFAULT_TIMEOUT_MS = 8_000L;
    public static final long MIN_TIMEOUT_MS = 1_000L;
    public static final long MAX_TIMEOUT_MS = 30_000L;

    private static final String INTERNAL_CANCEL_ACTION = "__internal.cancel__";

    public ParseOutcome parse(Message message) {
        Messenger replyTo = message.replyTo;
        Bundle data = message.getData() != null ? message.getData() : Bundle.EMPTY;

        String requestId = readString(data, BlackBoxBundleKeys.REQUEST_ID);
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

        return ParseOutcome.success(new BlackBoxRequest(
                protocolVersion,
                requestId,
                messageCode,
                action,
                payloadJson,
                timeoutMs,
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
                replyTo,
                SystemClock.elapsedRealtime()
        ));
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
}
