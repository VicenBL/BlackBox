package com.example.blackbox.core;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;

import com.example.blackbox.api.BlackBoxActions;
import com.example.blackbox.api.BlackBoxBundleKeys;
import com.example.blackbox.api.BlackBoxMessageCodes;
import com.example.blackbox.api.BlackBoxStatusCodes;
import com.example.blackbox.api.ProtocolVersion;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class RequestParserTest {

    private RequestParser parser;
    private Messenger replyTo;

    @Before
    public void setUp() {
        parser = new RequestParser();
        replyTo = new Messenger(new Handler(Looper.getMainLooper()));
    }

    @Test
    public void shouldParseLegacyExecuteWithoutAuthFields() {
        // Protege compatibilidad: el parser acepta clientes pre-auth,
        // y la decisión de exigir sesión se aplica después en el dispatcher.
        Message message = baseExecuteMessage(BlackBoxActions.NFC_READ_SIMULATED);
        message.getData().putString("ignored_extra", "value");

        RequestParser.ParseOutcome outcome = parser.parse(message);

        assertTrue(outcome.isSuccess());
        assertNotNull(outcome.getRequest());
        assertEquals(BlackBoxActions.NFC_READ_SIMULATED, outcome.getRequest().getAction());
        assertNull(outcome.getRequest().getSessionId());
        assertNull(outcome.getRequest().getSeq());
        assertNull(outcome.getRequest().getNonce());
        assertNull(outcome.getRequest().getProof());
    }

    @Test
    public void shouldParseAuthProveWhenAllOptionalAuthFieldsAreValid() {
        Message message = baseExecuteMessage(BlackBoxActions.AUTH_PROVE);
        Bundle data = message.getData();
        data.putString(BlackBoxBundleKeys.SESSION_ID, "session-abc");
        data.putLong(BlackBoxBundleKeys.SEQ, 10L);
        data.putString(BlackBoxBundleKeys.NONCE, "AbCdEfGhIjKlMnOp");
        data.putString(BlackBoxBundleKeys.PROOF, "proof-opaque");

        RequestParser.ParseOutcome outcome = parser.parse(message);

        assertTrue(outcome.isSuccess());
        assertNotNull(outcome.getRequest());
        assertEquals("session-abc", outcome.getRequest().getSessionId());
        assertEquals(Long.valueOf(10L), outcome.getRequest().getSeq());
        assertEquals("AbCdEfGhIjKlMnOp", outcome.getRequest().getNonce());
        assertEquals("proof-opaque", outcome.getRequest().getProof());
    }

    @Test
    public void shouldReturnAuthInvalidRangeWhenSeqIsZero() {
        Message message = baseExecuteMessage(BlackBoxActions.AUTH_PROVE);
        Bundle data = message.getData();
        data.putString(BlackBoxBundleKeys.SESSION_ID, "session-abc");
        data.putLong(BlackBoxBundleKeys.SEQ, 0L);
        data.putString(BlackBoxBundleKeys.NONCE, "AbCdEfGhIjKlMnOp");
        data.putString(BlackBoxBundleKeys.PROOF, "proof-opaque");

        RequestParser.ParseOutcome outcome = parser.parse(message);

        assertTrue(!outcome.isSuccess());
        assertNotNull(outcome.getError());
        assertEquals(BlackBoxStatusCodes.ERR_AUTH_INVALID_RANGE, outcome.getError().getStatusCode());
    }

    @Test
    public void shouldReturnAuthInvalidFormatWhenNonceIsMalformed() {
        // El nonce se valida antes de llegar al backend para evitar espacios
        // o caracteres problemáticos cruzando IPC y JSON.
        Message message = baseExecuteMessage(BlackBoxActions.AUTH_BEGIN);
        message.getData().putString(BlackBoxBundleKeys.NONCE, "n0nce con espacios");

        RequestParser.ParseOutcome outcome = parser.parse(message);

        assertTrue(!outcome.isSuccess());
        assertNotNull(outcome.getError());
        assertEquals(BlackBoxStatusCodes.ERR_AUTH_INVALID_FORMAT, outcome.getError().getStatusCode());
    }

    @Test
    public void shouldReturnAuthMissingFieldsWhenAuthProveHasIncompleteMetadata() {
        Message message = baseExecuteMessage(BlackBoxActions.AUTH_PROVE);
        Bundle data = message.getData();
        data.putString(BlackBoxBundleKeys.SESSION_ID, "session-abc");
        data.putLong(BlackBoxBundleKeys.SEQ, 3L);
        data.putString(BlackBoxBundleKeys.NONCE, "AbCdEfGhIjKlMnOp");

        RequestParser.ParseOutcome outcome = parser.parse(message);

        assertTrue(!outcome.isSuccess());
        assertNotNull(outcome.getError());
        assertEquals(BlackBoxStatusCodes.ERR_AUTH_MISSING_FIELDS, outcome.getError().getStatusCode());
    }

    @Test
    public void shouldReturnAuthUnsupportedWhenSeqTypeIsNotNumeric() {
        // Bundle es frontera IPC: un cliente externo puede enviar tipos inesperados,
        // así que este test fija la respuesta defensiva del contrato.
        Message message = baseExecuteMessage(BlackBoxActions.AUTH_PROVE);
        Bundle data = message.getData();
        data.putString(BlackBoxBundleKeys.SESSION_ID, "session-abc");
        data.putString(BlackBoxBundleKeys.SEQ, "not-a-number");
        data.putString(BlackBoxBundleKeys.NONCE, "AbCdEfGhIjKlMnOp");
        data.putString(BlackBoxBundleKeys.PROOF, "proof-opaque");

        RequestParser.ParseOutcome outcome = parser.parse(message);

        assertTrue(!outcome.isSuccess());
        assertNotNull(outcome.getError());
        assertEquals(BlackBoxStatusCodes.ERR_AUTH_UNSUPPORTED, outcome.getError().getStatusCode());
    }

    private Message baseExecuteMessage(String action) {
        Message message = Message.obtain();
        message.what = BlackBoxMessageCodes.REQUEST_EXECUTE;
        message.replyTo = replyTo;

        Bundle data = new Bundle();
        data.putInt(BlackBoxBundleKeys.PROTOCOL_VERSION, ProtocolVersion.CURRENT);
        data.putString(BlackBoxBundleKeys.REQUEST_ID, "req-1");
        data.putString(BlackBoxBundleKeys.ACTION, action);
        data.putString(BlackBoxBundleKeys.PAYLOAD_JSON, "{}");
        data.putLong(BlackBoxBundleKeys.TIMEOUT_MS, RequestParser.DEFAULT_TIMEOUT_MS);
        message.setData(data);

        return message;
    }
}
