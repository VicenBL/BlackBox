package com.example.blackbox.security.auth;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// Store process-local del MVP: no es durable y se vacía si Android mata o recrea
// el proceso del servicio.
public class InMemorySessionStore implements SessionStore {
    private final Map<String, AuthSession> sessionsById = new HashMap<>();

    @Override
    // Los métodos son synchronized porque executor y handlers pueden tocar sesiones
    // desde distintos hilos durante auth, refresh y acciones protegidas.
    public synchronized AuthSession createChallenge(String clientKey, long nowMs, long ttlMs) {
        String sessionId = UUID.randomUUID().toString();
        return createChallengeWithSessionId(sessionId, clientKey, nowMs, ttlMs);
    }

    @Override
    public synchronized AuthSession createChallengeWithSessionId(String sessionId, String clientKey, long nowMs, long ttlMs) {
        AuthSession session = new AuthSession(
                sessionId,
                clientKey,
                AuthSessionState.CHALLENGED,
                nowMs + ttlMs,
                0L
        );
        sessionsById.put(sessionId, session);
        return session;
    }

    @Override
    public synchronized AuthSession getBySessionId(String sessionId) {
        if (sessionId == null) {
            return null;
        }
        return sessionsById.get(sessionId);
    }

    @Override
    public synchronized boolean belongsToClient(String sessionId, String clientKey) {
        AuthSession session = sessionsById.get(sessionId);
        return session != null && session.getClientKey().equals(clientKey);
    }

    @Override
    public synchronized boolean markAuthenticated(String sessionId, long seq, long nowMs, long ttlMs) {
        AuthSession session = sessionsById.get(sessionId);
        if (session == null) {
            return false;
        }
        session.setState(AuthSessionState.AUTHENTICATED);
        session.setLastSeq(seq);
        session.setExpiresAtMs(nowMs + ttlMs);
        return true;
    }

    @Override
    public synchronized boolean validateAndAdvanceSeq(String sessionId, long seq) {
        // Comparar y avanzar en la misma sección crítica evita que dos solicitudes
        // concurrentes reutilicen el mismo seq.
        AuthSession session = sessionsById.get(sessionId);
        if (session == null) {
            return false;
        }
        if (seq <= session.getLastSeq()) {
            return false;
        }
        session.setLastSeq(seq);
        return true;
    }

    @Override
    public synchronized boolean refresh(String sessionId, long nowMs, long ttlMs) {
        AuthSession session = sessionsById.get(sessionId);
        if (session == null) {
            return false;
        }
        session.setExpiresAtMs(nowMs + ttlMs);
        return true;
    }

    @Override
    public synchronized void expire(String sessionId) {
        AuthSession session = sessionsById.get(sessionId);
        if (session == null) {
            return;
        }
        session.setState(AuthSessionState.EXPIRED);
    }
}
