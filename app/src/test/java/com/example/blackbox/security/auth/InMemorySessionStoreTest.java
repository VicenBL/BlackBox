package com.example.blackbox.security.auth;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class InMemorySessionStoreTest {
    private static final long NOW_MS = 1_700_000_000_000L;

    private InMemorySessionStore sessionStore;

    @Before
    public void setUp() {
        sessionStore = new InMemorySessionStore();
    }

    @Test
    public void shouldCreateChallengeStateWithZeroSequence() {
        AuthSession session = sessionStore.createChallenge("client-a", NOW_MS, 300_000L);

        assertEquals(AuthSessionState.CHALLENGED, session.getState());
        assertEquals(0L, session.getLastSeq());
        assertTrue(session.getExpiresAtMs() > NOW_MS);
    }

    @Test
    public void shouldAdvanceSequenceOnlyWhenStrictlyIncreasing() {
        // Comparar y avanzar seq en la store fija la regla de monotonía
        // que protege refresh y acciones autenticadas contra replay.
        AuthSession session = sessionStore.createChallenge("client-a", NOW_MS, 300_000L);

        assertTrue(sessionStore.validateAndAdvanceSeq(session.getSessionId(), 1L));
        assertFalse(sessionStore.validateAndAdvanceSeq(session.getSessionId(), 1L));
        assertFalse(sessionStore.validateAndAdvanceSeq(session.getSessionId(), 0L));
    }

    @Test
    public void shouldMarkSessionAsAuthenticated() {
        AuthSession session = sessionStore.createChallenge("client-a", NOW_MS, 300_000L);

        assertTrue(sessionStore.markAuthenticated(session.getSessionId(), 2L, NOW_MS, 300_000L));
        AuthSession updated = sessionStore.getBySessionId(session.getSessionId());

        assertEquals(AuthSessionState.AUTHENTICATED, updated.getState());
        assertEquals(2L, updated.getLastSeq());
    }
}
