package com.example.blackbox.security.auth;

import com.example.blackbox.api.BlackBoxActions;
import com.example.blackbox.api.BlackBoxStatusCodes;
import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;
import com.example.blackbox.security.auth.backend.AuthBackendGateway;
import com.example.blackbox.security.auth.backend.AuthBackendModels;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE)
public class AuthSessionServiceBackendGatewayTest {
    private static final long FIXED_NOW_MS = 1_700_000_000_000L;

    private FakeBackendGateway backendGateway;
    private AuthSessionService service;

    @Before
    public void setUp() {
        backendGateway = new FakeBackendGateway();
        service = new AuthSessionService(
                new InMemorySessionStore(),
                new InMemoryNonceStore(),
                () -> FIXED_NOW_MS,
                backendGateway,
                true
        );
    }

    @Test
    public void shouldUseBackendChallengePayloadWhenBackendEnabled() throws Exception {
        // Lo emitido por el backend se convierte en estado local de sesión y nonce,
        // no se devuelve al cliente como dato suelto sin control posterior.
        backendGateway.challengeResponse = new AuthBackendModels.ChallengeResponse(
                true,
                "session-backend-1",
                "BackendNonce_123456",
                45_000L,
                360_000L
        );

        BlackBoxResult result = service.begin(baseRequest("req-1", BlackBoxActions.AUTH_BEGIN, null, null, "ignored-nonce", "proof-ok"));

        assertEquals(BlackBoxStatusCodes.SUCCESS, result.getStatusCode());
        JSONObject data = new JSONObject(result.getDataJson());
        assertEquals("session-backend-1", data.getString("session_id"));
        assertEquals("BackendNonce_123456", data.getString("nonce"));
    }

    @Test
    public void shouldReturnBackendUnavailableWhenChallengeFailsByNetwork() throws Exception {
        // Una caída de red debe exponerse como error de protocolo estable,
        // no como excepción o timeout opaco para el cliente.
        backendGateway.failChallengeWithIo = true;

        BlackBoxResult result = service.begin(baseRequest("req-2", BlackBoxActions.AUTH_BEGIN, null, null, "ignored-nonce", "proof-ok"));

        assertEquals(BlackBoxStatusCodes.ERR_AUTH_BACKEND_UNAVAILABLE, result.getStatusCode());
    }

    @Test
    public void shouldMapBackendVerifyErrorToProofInvalid() throws Exception {
        // Los códigos internos del backend se traducen a status codes públicos
        // para que el cliente no dependa del formato remoto.
        backendGateway.challengeResponse = new AuthBackendModels.ChallengeResponse(
                true,
                "session-backend-2",
                "BackendNonce_123456",
                45_000L,
                360_000L
        );
        backendGateway.verifyResponse = new AuthBackendModels.VerifyResponse(
                false,
                null,
                "session-backend-2",
                0L,
                0L,
                "AUTH_INVALID"
        );

        BlackBoxResult begin = service.begin(baseRequest("req-3", BlackBoxActions.AUTH_BEGIN, null, null, "ignored-nonce", "proof-ok"));
        String sessionId = new JSONObject(begin.getDataJson()).getString("session_id");

        BlackBoxResult prove = service.prove(baseRequest(
                "req-4",
                BlackBoxActions.AUTH_PROVE,
                sessionId,
                1L,
                "BackendNonce_123456",
                "proof-ok"
        ));

        assertEquals(BlackBoxStatusCodes.ERR_AUTH_PROOF_INVALID, prove.getStatusCode());
        assertTrue(backendGateway.verifyCalled);
    }

    private BlackBoxRequest baseRequest(
            String requestId,
            String action,
            String sessionId,
            Long seq,
            String nonce,
            String proof
    ) {
        return new BlackBoxRequest(
                1,
                requestId,
                100,
                action,
                "{}",
                8_000L,
                null,
                sessionId,
                seq,
                nonce,
                proof,
                null,
                null,
                0L
        );
    }

    private static class FakeBackendGateway implements AuthBackendGateway {
        private AuthBackendModels.ChallengeResponse challengeResponse =
                new AuthBackendModels.ChallengeResponse(true, "session-default", "DefaultNonce_123456", 30_000L, 300_000L);
        private AuthBackendModels.VerifyResponse verifyResponse =
                new AuthBackendModels.VerifyResponse(true, "AUTHENTICATED", "session-default", 2L, 1_700_000_100_000L, null);
        private AuthBackendModels.RefreshResponse refreshResponse =
                new AuthBackendModels.RefreshResponse(true, "session-default", 1_700_000_200_000L, 3L, null);
        private boolean failChallengeWithIo;
        private boolean verifyCalled;

        @Override
        public AuthBackendModels.ChallengeResponse challenge(AuthBackendModels.ChallengeRequest request) throws IOException {
            if (failChallengeWithIo) {
                throw new IOException("network down");
            }
            return challengeResponse;
        }

        @Override
        public AuthBackendModels.VerifyResponse verify(AuthBackendModels.VerifyRequest request) {
            verifyCalled = true;
            return verifyResponse;
        }

        @Override
        public AuthBackendModels.RefreshResponse refresh(AuthBackendModels.RefreshRequest request) {
            return refreshResponse;
        }
    }
}
