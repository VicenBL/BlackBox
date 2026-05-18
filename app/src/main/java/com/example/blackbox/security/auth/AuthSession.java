package com.example.blackbox.security.auth;

public class AuthSession {
    private final String sessionId;
    private final String clientKey;
    private volatile AuthSessionState state;
    private volatile long expiresAtMs;
    private volatile long lastSeq;

    public AuthSession(String sessionId, String clientKey, AuthSessionState state, long expiresAtMs, long lastSeq) {
        this.sessionId = sessionId;
        this.clientKey = clientKey;
        this.state = state;
        this.expiresAtMs = expiresAtMs;
        this.lastSeq = lastSeq;
    }

    public String getSessionId() {
        return sessionId;
    }

    public String getClientKey() {
        return clientKey;
    }

    public AuthSessionState getState() {
        return state;
    }

    public void setState(AuthSessionState state) {
        this.state = state;
    }

    public long getExpiresAtMs() {
        return expiresAtMs;
    }

    public void setExpiresAtMs(long expiresAtMs) {
        this.expiresAtMs = expiresAtMs;
    }

    public long getLastSeq() {
        return lastSeq;
    }

    public void setLastSeq(long lastSeq) {
        this.lastSeq = lastSeq;
    }
}
