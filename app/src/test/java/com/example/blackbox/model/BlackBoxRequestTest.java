package com.example.blackbox.model;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class BlackBoxRequestTest {

    @Test
    public void shouldKeepAuthFieldsNullForLegacyShape() {
        // La forma legacy sigue siendo válida a nivel DTO para no romper clientes
        // que todavía no envían metadata auth en acciones no protegidas.
        BlackBoxRequest request = new BlackBoxRequest(
                1,
                "req-legacy",
                100,
                "nfc.read.simulated",
                "{}",
                8000L,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                123L
        );

        assertEquals(1, request.getProtocolVersion());
        assertEquals("req-legacy", request.getRequestId());
        assertEquals("nfc.read.simulated", request.getAction());
        assertNull(request.getSessionId());
        assertNull(request.getSeq());
        assertNull(request.getNonce());
        assertNull(request.getProof());
    }

    @Test
    public void shouldExposeAllAuthFieldsWhenProvided() {
        BlackBoxRequest request = new BlackBoxRequest(
                1,
                "req-auth",
                100,
                "auth.prove",
                "{}",
                8000L,
                null,
                "session-123",
                9L,
                "AbCdEfGhIjKlMnOp",
                "opaque-proof",
                null,
                null,
                999L
        );

        assertEquals("session-123", request.getSessionId());
        assertEquals(Long.valueOf(9L), request.getSeq());
        assertEquals("AbCdEfGhIjKlMnOp", request.getNonce());
        assertEquals("opaque-proof", request.getProof());
    }
}
