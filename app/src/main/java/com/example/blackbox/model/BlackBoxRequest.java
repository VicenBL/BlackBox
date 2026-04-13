package com.example.blackbox.model;

import android.os.Messenger;

public class BlackBoxRequest {
    private final int protocolVersion;
    private final String requestId;
    private final int messageCode;
    private final String action;
    private final String payloadJson;
    private final long timeoutMs;
    private final String targetRequestId;
    private final Messenger replyTo;
    private final long receivedAtMs;

    public BlackBoxRequest(
            int protocolVersion,
            String requestId,
            int messageCode,
            String action,
            String payloadJson,
            long timeoutMs,
            String targetRequestId,
            Messenger replyTo,
            long receivedAtMs
    ) {
        this.protocolVersion = protocolVersion;
        this.requestId = requestId;
        this.messageCode = messageCode;
        this.action = action;
        this.payloadJson = payloadJson;
        this.timeoutMs = timeoutMs;
        this.targetRequestId = targetRequestId;
        this.replyTo = replyTo;
        this.receivedAtMs = receivedAtMs;
    }

    public int getProtocolVersion() {
        return protocolVersion;
    }

    public String getRequestId() {
        return requestId;
    }

    public int getMessageCode() {
        return messageCode;
    }

    public String getAction() {
        return action;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public long getTimeoutMs() {
        return timeoutMs;
    }

    public String getTargetRequestId() {
        return targetRequestId;
    }

    public Messenger getReplyTo() {
        return replyTo;
    }

    public long getReceivedAtMs() {
        return receivedAtMs;
    }
}
