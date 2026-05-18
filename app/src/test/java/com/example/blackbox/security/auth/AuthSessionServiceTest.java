package com.example.blackbox.security.auth;

import com.example.blackbox.api.BlackBoxActions;
import com.example.blackbox.api.BlackBoxStatusCodes;
import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE)
public class AuthSessionServiceTest {
    private static final long FIXED_NOW_MS = 1_700_000_000_000L;

    private AuthSessionService authSessionService;

    @Before
    public void setUp() {
        authSessionService = new AuthSessionService(
                new InMemorySessionStore(),
                new InMemoryNonceStore(),
                () -> FIXED_NOW_MS
        );
    }

    @Test
    public void shouldCreateChallengeSessionOnAuthBegin() throws Exception {
        BlackBoxResult beginResult = authSessionService.begin(baseRequest("req-begin", BlackBoxActions.AUTH_BEGIN,
                null, 1L, "AbCdEfGhIjKlMnOp", "proof-valid"));

        assertEquals(BlackBoxStatusCodes.SUCCESS, beginResult.getStatusCode());

        JSONObject data = new JSONObject(beginResult.getDataJson());
        assertEquals("CHALLENGED", data.getString("auth_state"));
        assertEquals("AbCdEfGhIjKlMnOp", data.getString("nonce"));
        assertTrue(data.getString("session_id").length() > 10);
    }

    @Test
    public void shouldAuthenticateWhenNonceAndSeqAreValid() throws Exception {
        BlackBoxResult beginResult = authSessionService.begin(baseRequest("req-1", BlackBoxActions.AUTH_BEGIN,
                null, 1L, "AbCdEfGhIjKlMnOp", "proof-valid"));
        String sessionId = new JSONObject(beginResult.getDataJson()).getString("session_id");

        BlackBoxResult proveResult = authSessionService.prove(baseRequest(
                "req-2",
                BlackBoxActions.AUTH_PROVE,
                sessionId,
                1L,
                "AbCdEfGhIjKlMnOp",
                "proof-valid"
        ));

        assertEquals(BlackBoxStatusCodes.SUCCESS, proveResult.getStatusCode());
        JSONObject data = new JSONObject(proveResult.getDataJson());
        assertEquals("AUTHENTICATED", data.getString("auth_state"));
        assertEquals(2L, data.getLong("next_seq"));
    }

    @Test
    public void shouldRejectSecondProveWhenSessionIsAlreadyAuthenticated() throws Exception {
        // Evita una regresión crítica: una sesión ya autenticada no puede repetir
        // auth.prove para reabrir el challenge o reutilizar el nonce.
        BlackBoxResult beginResult = authSessionService.begin(baseRequest("req-1", BlackBoxActions.AUTH_BEGIN,
                null, 1L, "AbCdEfGhIjKlMnOp", "proof-valid"));
        String sessionId = new JSONObject(beginResult.getDataJson()).getString("session_id");

        BlackBoxResult firstProve = authSessionService.prove(baseRequest(
                "req-2",
                BlackBoxActions.AUTH_PROVE,
                sessionId,
                1L,
                "AbCdEfGhIjKlMnOp",
                "proof-valid"
        ));
        assertEquals(BlackBoxStatusCodes.SUCCESS, firstProve.getStatusCode());

        BlackBoxResult replayProve = authSessionService.prove(baseRequest(
                "req-3",
                BlackBoxActions.AUTH_PROVE,
                sessionId,
                2L,
                "AbCdEfGhIjKlMnOp",
                "proof-valid"
        ));

        assertEquals(BlackBoxStatusCodes.ERR_AUTH_STATE_INVALID, replayProve.getStatusCode());
    }

    @Test
    public void shouldRejectRefreshWithStaleSeq() throws Exception {
        // Después del nonce inicial, seq es la defensa contra replay de refresh
        // y acciones protegidas antiguas.
        BlackBoxResult beginResult = authSessionService.begin(baseRequest("req-1", BlackBoxActions.AUTH_BEGIN,
                null, 1L, "AbCdEfGhIjKlMnOp", "proof-valid"));
        String sessionId = new JSONObject(beginResult.getDataJson()).getString("session_id");

        BlackBoxResult proveResult = authSessionService.prove(baseRequest(
                "req-2",
                BlackBoxActions.AUTH_PROVE,
                sessionId,
                1L,
                "AbCdEfGhIjKlMnOp",
                "proof-valid"
        ));
        assertEquals(BlackBoxStatusCodes.SUCCESS, proveResult.getStatusCode());

        BlackBoxResult refreshResult = authSessionService.refresh(baseRequest(
                "req-3",
                BlackBoxActions.AUTH_REFRESH,
                sessionId,
                1L,
                null,
                "proof-valid"
        ));

        assertEquals(BlackBoxStatusCodes.ERR_AUTH_SEQ_INVALID, refreshResult.getStatusCode());
    }

    @Test
    public void shouldRejectProofThatDoesNotMeetMinimumPolicy() throws Exception {
        BlackBoxResult beginResult = authSessionService.begin(baseRequest("req-1", BlackBoxActions.AUTH_BEGIN,
                null, 1L, "AbCdEfGhIjKlMnOp", "proof-valid"));
        String sessionId = new JSONObject(beginResult.getDataJson()).getString("session_id");

        BlackBoxResult proveResult = authSessionService.prove(baseRequest(
                "req-2",
                BlackBoxActions.AUTH_PROVE,
                sessionId,
                1L,
                "AbCdEfGhIjKlMnOp",
                "short"
        ));

        assertEquals(BlackBoxStatusCodes.ERR_AUTH_PROOF_INVALID, proveResult.getStatusCode());
    }

    @Test
    public void shouldRequireAuthForProtectedActionWhenSessionMetadataIsMissing() {
        // Los handlers protegidos no deben ejecutarse si faltan session_id o seq;
        // el dispatcher debe recibir una decisión de denegación antes del handler.
        BlackBoxResult result = authSessionService.authorizeProtectedAction(baseRequest(
                "req-protected-1",
                BlackBoxActions.NFC_READ_SIMULATED,
                null,
                null,
                null,
                null
        ));

        assertEquals(BlackBoxStatusCodes.ERR_AUTH_REQUIRED, result.getStatusCode());
    }

    @Test
    public void shouldAuthorizeProtectedActionWithAuthenticatedSessionAndIncreasingSeq() throws Exception {
        BlackBoxResult beginResult = authSessionService.begin(baseRequest("req-1", BlackBoxActions.AUTH_BEGIN,
                null, 1L, "AbCdEfGhIjKlMnOp", "proof-valid"));
        String sessionId = new JSONObject(beginResult.getDataJson()).getString("session_id");

        BlackBoxResult proveResult = authSessionService.prove(baseRequest(
                "req-2",
                BlackBoxActions.AUTH_PROVE,
                sessionId,
                1L,
                "AbCdEfGhIjKlMnOp",
                "proof-valid"
        ));
        assertEquals(BlackBoxStatusCodes.SUCCESS, proveResult.getStatusCode());

        BlackBoxResult decision = authSessionService.authorizeProtectedAction(baseRequest(
                "req-3",
                BlackBoxActions.BLUETOOTH_GET_STATUS,
                sessionId,
                2L,
                null,
                null
        ));

        assertNull(decision);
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
}
