package com.example.blackbox.security.auth;

public interface NonceStore {
    void issue(String sessionId, String nonce, long nowMs, long ttlMs);

    ConsumeNonceResult consume(String sessionId, String nonce, long nowMs);

    enum ConsumeNonceResult {
        ACCEPTED,
        NOT_FOUND,
        SESSION_MISMATCH,
        EXPIRED,
        REPLAY
    }
}
