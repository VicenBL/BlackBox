package com.example.blackbox.security.auth;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class InMemoryNonceStoreTest {
    private static final long NOW_MS = 1_700_000_000_000L;

    private InMemoryNonceStore nonceStore;

    @Before
    public void setUp() {
        nonceStore = new InMemoryNonceStore();
    }

    @Test
    public void shouldConsumeNonceOnlyOnce() {
        // Regla anti-replay: un nonce aceptado queda marcado y no puede autorizar
        // un segundo intento aunque siga dentro del TTL.
        nonceStore.issue("session-1", "AbCdEfGhIjKlMnOp", NOW_MS, 30_000L);

        NonceStore.ConsumeNonceResult first = nonceStore.consume("session-1", "AbCdEfGhIjKlMnOp", NOW_MS);
        NonceStore.ConsumeNonceResult second = nonceStore.consume("session-1", "AbCdEfGhIjKlMnOp", NOW_MS + 1);

        assertEquals(NonceStore.ConsumeNonceResult.ACCEPTED, first);
        assertEquals(NonceStore.ConsumeNonceResult.REPLAY, second);
    }

    @Test
    public void shouldRejectNonceForDifferentSession() {
        // Un nonce emitido para una sesión no puede trasladarse a otra,
        // aunque el valor textual coincida.
        nonceStore.issue("session-1", "AbCdEfGhIjKlMnOp", NOW_MS, 30_000L);

        NonceStore.ConsumeNonceResult result = nonceStore.consume("session-2", "AbCdEfGhIjKlMnOp", NOW_MS + 1);
        assertEquals(NonceStore.ConsumeNonceResult.SESSION_MISMATCH, result);
    }

    @Test
    public void shouldRejectExpiredNonce() {
        nonceStore.issue("session-1", "AbCdEfGhIjKlMnOp", NOW_MS, 30_000L);

        NonceStore.ConsumeNonceResult result = nonceStore.consume("session-1", "AbCdEfGhIjKlMnOp", NOW_MS + 30_001L);
        assertEquals(NonceStore.ConsumeNonceResult.EXPIRED, result);
    }
}
