package com.example.blackbox.security.auth;

import java.util.HashMap;
import java.util.Map;

public class InMemoryNonceStore implements NonceStore {
    // El nonce es la clave de búsqueda; el registro conserva sesión, expiración
    // y marca de uso para distinguir replay de otros errores.
    private final Map<String, NonceRecord> nonceRecords = new HashMap<>();

    @Override
    public synchronized void issue(String sessionId, String nonce, long nowMs, long ttlMs) {
        if (nonce == null || nonce.isEmpty()) {
            return;
        }
        nonceRecords.put(nonce, new NonceRecord(sessionId, nowMs + ttlMs));
    }

    @Override
    public synchronized ConsumeNonceResult consume(String sessionId, String nonce, long nowMs) {
        // El enum permite devolver status codes precisos: replay, expiración,
        // nonce de otra sesión o nonce inexistente no son el mismo fallo.
        NonceRecord record = nonceRecords.get(nonce);
        if (record == null) {
            return ConsumeNonceResult.NOT_FOUND;
        }

        if (!record.sessionId.equals(sessionId)) {
            return ConsumeNonceResult.SESSION_MISMATCH;
        }

        if (record.expiresAtMs < nowMs) {
            return ConsumeNonceResult.EXPIRED;
        }

        if (record.used) {
            return ConsumeNonceResult.REPLAY;
        }

        record.used = true;
        return ConsumeNonceResult.ACCEPTED;
    }

    private static class NonceRecord {
        private final String sessionId;
        private final long expiresAtMs;
        private boolean used;

        private NonceRecord(String sessionId, long expiresAtMs) {
            this.sessionId = sessionId;
            this.expiresAtMs = expiresAtMs;
            this.used = false;
        }
    }
}
