package com.example.blackbox.model;

import com.example.blackbox.api.BlackBoxStatuses;
import com.example.blackbox.api.BlackBoxStatusCodes;

public class BlackBoxResult {
    private final String requestId;
    private final String status;
    private final int statusCode;
    private final String message;
    private final String dataJson;
    private final long elapsedMs;

    public BlackBoxResult(
            String requestId,
            String status,
            int statusCode,
            String message,
            String dataJson,
            long elapsedMs
    ) {
        this.requestId = requestId;
        this.status = status;
        this.statusCode = statusCode;
        this.message = message;
        this.dataJson = normalizeJson(dataJson);
        this.elapsedMs = elapsedMs;
    }

    public static BlackBoxResult success(String requestId, String message, String dataJson, long elapsedMs) {
        return new BlackBoxResult(
                requestId,
                BlackBoxStatuses.OK,
                BlackBoxStatusCodes.SUCCESS,
                message,
                dataJson,
                elapsedMs
        );
    }

    public static BlackBoxResult ack(String requestId, String message, String dataJson) {
        return new BlackBoxResult(
                requestId,
                BlackBoxStatuses.OK,
                BlackBoxStatusCodes.SUCCESS,
                message,
                dataJson,
                0L
        );
    }

    public static BlackBoxResult error(String requestId, int statusCode, String message) {
        return new BlackBoxResult(requestId, BlackBoxStatuses.ERROR, statusCode, message, "{}", 0L);
    }

    public static BlackBoxResult canceled(String requestId, int statusCode, String message, long elapsedMs) {
        return new BlackBoxResult(requestId, BlackBoxStatuses.CANCELED, statusCode, message, "{}", elapsedMs);
    }

    public static BlackBoxResult timeout(String requestId, int statusCode, String message, long elapsedMs) {
        return new BlackBoxResult(requestId, BlackBoxStatuses.TIMEOUT, statusCode, message, "{}", elapsedMs);
    }

    public BlackBoxResult withElapsedMs(long elapsed) {
        return new BlackBoxResult(requestId, status, statusCode, message, dataJson, elapsed);
    }

    public String getRequestId() {
        return requestId;
    }

    public String getStatus() {
        return status;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public String getMessage() {
        return message;
    }

    public String getDataJson() {
        return dataJson;
    }

    public long getElapsedMs() {
        return elapsedMs;
    }

    private static String normalizeJson(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "{}";
        }
        return value;
    }
}
