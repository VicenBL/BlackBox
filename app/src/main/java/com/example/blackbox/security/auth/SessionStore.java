package com.example.blackbox.security.auth;

public interface SessionStore {
    AuthSession createChallenge(String clientKey, long nowMs, long ttlMs);

    AuthSession createChallengeWithSessionId(String sessionId, String clientKey, long nowMs, long ttlMs);

    AuthSession getBySessionId(String sessionId);

    boolean belongsToClient(String sessionId, String clientKey);

    boolean markAuthenticated(String sessionId, long seq, long nowMs, long ttlMs);

    boolean validateAndAdvanceSeq(String sessionId, long seq);

    boolean refresh(String sessionId, long nowMs, long ttlMs);

    void expire(String sessionId);
}
