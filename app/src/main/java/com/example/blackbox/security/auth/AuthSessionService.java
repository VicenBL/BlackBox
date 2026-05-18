package com.example.blackbox.security.auth;

import android.os.IBinder;
import android.os.Messenger;

import com.example.blackbox.api.BlackBoxStatusCodes;
import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;
import com.example.blackbox.security.auth.backend.AuthBackendGateway;
import com.example.blackbox.security.auth.backend.AuthBackendModels;

import org.json.JSONObject;

import java.io.IOException;

public class AuthSessionService {
    public interface TimeProvider {
        long nowMs();
    }

    // Políticas MVP por defecto: el backend puede ajustar TTLs de challenge,
    // pero el servicio mantiene límites locales para que la sesión siga siendo determinista.
    private static final long NONCE_TTL_MS = 30_000L;
    private static final long SESSION_TTL_MS = 300_000L;
    private static final int MIN_PROOF_LENGTH = 8;

    private final SessionStore sessionStore;
    private final NonceStore nonceStore;
    private final TimeProvider timeProvider;
    private final AuthBackendGateway authBackendGateway;
    private final boolean backendValidationEnabled;

    public AuthSessionService(SessionStore sessionStore, NonceStore nonceStore) {
        this(sessionStore, nonceStore, System::currentTimeMillis, null, false);
    }

    public AuthSessionService(SessionStore sessionStore, NonceStore nonceStore, TimeProvider timeProvider) {
        this(sessionStore, nonceStore, timeProvider, null, false);
    }

    public AuthSessionService(
            SessionStore sessionStore,
            NonceStore nonceStore,
            TimeProvider timeProvider,
            AuthBackendGateway authBackendGateway,
            boolean backendValidationEnabled
    ) {
        this.sessionStore = sessionStore;
        this.nonceStore = nonceStore;
        this.timeProvider = timeProvider;
        this.authBackendGateway = authBackendGateway;
        this.backendValidationEnabled = backendValidationEnabled;
    }

    public BlackBoxResult begin(BlackBoxRequest request) throws Exception {
        long nowMs = timeProvider.nowMs();
        if (backendValidationEnabled && authBackendGateway != null) {
            // Cuando hay backend, el session_id y nonce emitidos fuera se registran localmente
            // para que replay, expiración y ownership se validen igual en cada llamada posterior.
            try {
                AuthBackendModels.ChallengeResponse response = authBackendGateway.challenge(
                        new AuthBackendModels.ChallengeRequest(
                                clientKey(request),
                                resolveCallerPackage(request),
                                nowMs
                        )
                );

                if (response == null || !response.ok || isBlank(response.sessionId) || isBlank(response.nonce)) {
                    return BlackBoxResult.error(
                            request.getRequestId(),
                            BlackBoxStatusCodes.ERR_AUTH_STATE_INVALID,
                            "El backend auth no devolvió un desafío válido"
                    );
                }

                long sessionTtlMs = response.sessionTtlMs > 0 ? response.sessionTtlMs : SESSION_TTL_MS;
                long nonceTtlMs = response.nonceTtlMs > 0 ? response.nonceTtlMs : NONCE_TTL_MS;

                AuthSession session = sessionStore.createChallengeWithSessionId(
                        response.sessionId,
                        clientKey(request),
                        nowMs,
                        sessionTtlMs
                );
                nonceStore.issue(session.getSessionId(), response.nonce, nowMs, nonceTtlMs);

                JSONObject data = new JSONObject();
                data.put("auth_state", AuthSessionState.CHALLENGED.name());
                data.put("session_id", session.getSessionId());
                data.put("nonce", response.nonce);
                data.put("nonce_ttl_ms", nonceTtlMs);
                data.put("session_ttl_ms", sessionTtlMs);
                data.put("next_seq", 1);

                return BlackBoxResult.success(
                        request.getRequestId(),
                        "Desafío de autenticación creado",
                        data.toString(),
                        0L
                );
            } catch (IOException ioException) {
                return BlackBoxResult.error(
                        request.getRequestId(),
                        BlackBoxStatusCodes.ERR_AUTH_BACKEND_UNAVAILABLE,
                        "No se pudo contactar con el backend auth"
                );
            }
        }

        // Fallback sin backend: el nonce del cliente se acepta solo en este modo local de MVP,
        // útil para pruebas aisladas del estado de sesión.
        AuthSession session = sessionStore.createChallenge(clientKey(request), nowMs, SESSION_TTL_MS);
        nonceStore.issue(session.getSessionId(), request.getNonce(), nowMs, NONCE_TTL_MS);

        JSONObject data = new JSONObject();
        data.put("auth_state", AuthSessionState.CHALLENGED.name());
        data.put("session_id", session.getSessionId());
        data.put("nonce", request.getNonce());
        data.put("nonce_ttl_ms", NONCE_TTL_MS);
        data.put("session_ttl_ms", SESSION_TTL_MS);
        data.put("next_seq", 1);

        return BlackBoxResult.success(
                request.getRequestId(),
                "Desafío de autenticación creado",
                data.toString(),
                0L
        );
    }

    public BlackBoxResult prove(BlackBoxRequest request) throws Exception {
        long nowMs = timeProvider.nowMs();
        // El orden de validación evita gastar backend o consumir nonce si antes falla
        // existencia de sesión, ownership, expiración, estado o política mínima de proof.
        if (request.getSeq() == null || request.getNonce() == null || request.getSessionId() == null) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_MISSING_FIELDS,
                    "Faltan campos auth obligatorios para auth.prove"
            );
        }

        AuthSession session = sessionStore.getBySessionId(request.getSessionId());
        if (session == null) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_SESSION_EXPIRED,
                    "No existe una sesión activa para session_id"
            );
        }

        if (!sessionStore.belongsToClient(request.getSessionId(), clientKey(request))) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_STATE_INVALID,
                    "La sesión no pertenece al cliente actual"
            );
        }

        if (session.getExpiresAtMs() < nowMs) {
            sessionStore.expire(request.getSessionId());
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_SESSION_EXPIRED,
                    "La sesión ha expirado"
            );
        }

        if (session.getState() != AuthSessionState.CHALLENGED) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_STATE_INVALID,
                    "Estado de sesión inválido para auth.prove"
            );
        }

        if (!isProofValid(request.getProof())) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_PROOF_INVALID,
                    "proof no cumple validación mínima"
            );
        }

        long effectiveNextSeq = request.getSeq() + 1;
        long effectiveSessionExpiresAtMs = nowMs + SESSION_TTL_MS;
        // El backend es autoridad sobre el proof, pero nonce y seq se conservan localmente
        // como guardas anti-replay aunque el servicio remoto responda OK.
        if (backendValidationEnabled && authBackendGateway != null) {
            try {
                AuthBackendModels.VerifyResponse response = authBackendGateway.verify(
                        new AuthBackendModels.VerifyRequest(
                                request.getSessionId(),
                                clientKey(request),
                                request.getNonce(),
                                request.getProof(),
                                request.getSeq(),
                                nowMs
                        )
                );

                if (response == null || !response.ok) {
                    return BlackBoxResult.error(
                            request.getRequestId(),
                            mapBackendError(response != null ? response.errorCode : null),
                            "El backend auth rechazó auth.prove"
                    );
                }

                if (response.nextSeq > 0) {
                    effectiveNextSeq = response.nextSeq;
                }
                if (response.sessionExpiresAtMs > nowMs) {
                    effectiveSessionExpiresAtMs = response.sessionExpiresAtMs;
                }
            } catch (IOException ioException) {
                return BlackBoxResult.error(
                        request.getRequestId(),
                        BlackBoxStatusCodes.ERR_AUTH_BACKEND_UNAVAILABLE,
                        "No se pudo contactar con el backend auth"
                );
            }
        }

        // El nonce se consume una sola vez y queda ligado a la sesión que lo recibió,
        // así un proof interceptado no puede reusarse en otro flujo.
        NonceStore.ConsumeNonceResult nonceResult = nonceStore.consume(request.getSessionId(), request.getNonce(), nowMs);
        if (nonceResult == NonceStore.ConsumeNonceResult.REPLAY) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_NONCE_REPLAY,
                    "El nonce ya fue consumido"
            );
        }

        if (nonceResult == NonceStore.ConsumeNonceResult.EXPIRED) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_SESSION_EXPIRED,
                    "El nonce ha expirado"
            );
        }

        if (nonceResult != NonceStore.ConsumeNonceResult.ACCEPTED) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_STATE_INVALID,
                    "El nonce no corresponde con la sesión"
            );
        }

        // seq debe crecer estrictamente: después del challenge, es la barrera principal
        // contra reintentos viejos o llamadas protegidas repetidas.
        if (!sessionStore.validateAndAdvanceSeq(request.getSessionId(), request.getSeq())) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_SEQ_INVALID,
                    "seq no es estrictamente creciente"
            );
        }

        long ttlMs = Math.max(1L, effectiveSessionExpiresAtMs - nowMs);
        long persistedSeq = Math.max(0L, effectiveNextSeq - 1L);
        sessionStore.markAuthenticated(request.getSessionId(), persistedSeq, nowMs, ttlMs);
        return authSuccess(request, request.getSessionId(), effectiveNextSeq, effectiveSessionExpiresAtMs);
    }

    public BlackBoxResult refresh(BlackBoxRequest request) throws Exception {
        long nowMs = timeProvider.nowMs();
        // refresh solo extiende sesiones ya autenticadas; no puede convertir un challenge
        // pendiente en sesión válida ni saltarse el avance monotónico de seq.
        if (request.getSeq() == null || request.getSessionId() == null) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_MISSING_FIELDS,
                    "Faltan campos auth obligatorios para auth.refresh"
            );
        }

        AuthSession session = sessionStore.getBySessionId(request.getSessionId());
        if (session == null) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_SESSION_EXPIRED,
                    "No existe una sesión activa para session_id"
            );
        }

        if (!sessionStore.belongsToClient(request.getSessionId(), clientKey(request))) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_STATE_INVALID,
                    "La sesión no pertenece al cliente actual"
            );
        }

        if (session.getExpiresAtMs() < nowMs) {
            sessionStore.expire(request.getSessionId());
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_SESSION_EXPIRED,
                    "La sesión ha expirado"
            );
        }

        if (session.getState() != AuthSessionState.AUTHENTICATED) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_STATE_INVALID,
                    "Estado de sesión inválido para auth.refresh"
            );
        }

        long effectiveNextSeq = request.getSeq() + 1;
        long effectiveSessionExpiresAtMs = nowMs + SESSION_TTL_MS;
        if (backendValidationEnabled && authBackendGateway != null) {
            // Si el backend participa, su vencimiento y next_seq se reflejan en la respuesta
            // pública, pero el store local sigue validando el seq recibido.
            try {
                AuthBackendModels.RefreshResponse response = authBackendGateway.refresh(
                        new AuthBackendModels.RefreshRequest(
                                request.getSessionId(),
                                request.getSeq(),
                                nowMs
                        )
                );

                if (response == null || !response.ok) {
                    return BlackBoxResult.error(
                            request.getRequestId(),
                            mapBackendError(response != null ? response.errorCode : null),
                            "El backend auth rechazó auth.refresh"
                    );
                }

                if (response.nextSeq > 0) {
                    effectiveNextSeq = response.nextSeq;
                }
                if (response.sessionExpiresAtMs > nowMs) {
                    effectiveSessionExpiresAtMs = response.sessionExpiresAtMs;
                }
            } catch (IOException ioException) {
                return BlackBoxResult.error(
                        request.getRequestId(),
                        BlackBoxStatusCodes.ERR_AUTH_BACKEND_UNAVAILABLE,
                        "No se pudo contactar con el backend auth"
                );
            }
        }

        if (!sessionStore.validateAndAdvanceSeq(request.getSessionId(), request.getSeq())) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_SEQ_INVALID,
                    "seq no es estrictamente creciente"
            );
        }

        long ttlMs = Math.max(1L, effectiveSessionExpiresAtMs - nowMs);
        sessionStore.refresh(request.getSessionId(), nowMs, ttlMs);
        return authSuccess(request, request.getSessionId(), effectiveNextSeq, effectiveSessionExpiresAtMs);
    }

    public BlackBoxResult authorizeProtectedAction(BlackBoxRequest request) {
        long nowMs = timeProvider.nowMs();
        // Las acciones de negocio protegidas no devuelven payload auth: solo consumen seq
        // y refrescan TTL para mantener viva una sesión que sigue usándose correctamente.
        if (request.getSessionId() == null || request.getSeq() == null) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_REQUIRED,
                    "Se requiere sesión auth para esta acción"
            );
        }

        AuthSession session = sessionStore.getBySessionId(request.getSessionId());
        if (session == null) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_SESSION_EXPIRED,
                    "No existe una sesión activa para session_id"
            );
        }

        if (!sessionStore.belongsToClient(request.getSessionId(), clientKey(request))) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_STATE_INVALID,
                    "La sesión no pertenece al cliente actual"
            );
        }

        if (session.getExpiresAtMs() < nowMs) {
            sessionStore.expire(request.getSessionId());
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_SESSION_EXPIRED,
                    "La sesión ha expirado"
            );
        }

        if (session.getState() != AuthSessionState.AUTHENTICATED) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_REQUIRED,
                    "La sesión aún no está autenticada"
            );
        }

        if (!sessionStore.validateAndAdvanceSeq(request.getSessionId(), request.getSeq())) {
            return BlackBoxResult.error(
                    request.getRequestId(),
                    BlackBoxStatusCodes.ERR_AUTH_SEQ_INVALID,
                    "seq no es estrictamente creciente"
            );
        }

        sessionStore.refresh(request.getSessionId(), nowMs, SESSION_TTL_MS);
        return null;
    }

    private BlackBoxResult authSuccess(BlackBoxRequest request, String sessionId, long nextSeq, long expiresAtMs)
            throws Exception {
        JSONObject data = new JSONObject();
        data.put("auth_state", AuthSessionState.AUTHENTICATED.name());
        data.put("session_id", sessionId);
        data.put("session_ttl_ms", SESSION_TTL_MS);
        data.put("session_expires_at_ms", expiresAtMs);
        data.put("next_seq", nextSeq);

        return BlackBoxResult.success(
                request.getRequestId(),
                "Autenticación válida",
                data.toString(),
                0L
        );
    }

    private static boolean isProofValid(String proof) {
        return proof != null && proof.length() >= MIN_PROOF_LENGTH;
    }

    private static int mapBackendError(String backendErrorCode) {
        if (backendErrorCode == null) {
            return BlackBoxStatusCodes.ERR_AUTH_STATE_INVALID;
        }

        switch (backendErrorCode) {
            case "AUTH_INVALID":
                return BlackBoxStatusCodes.ERR_AUTH_PROOF_INVALID;
            case "AUTH_REPLAY":
                return BlackBoxStatusCodes.ERR_AUTH_NONCE_REPLAY;
            case "AUTH_EXPIRED":
                return BlackBoxStatusCodes.ERR_AUTH_SESSION_EXPIRED;
            case "AUTH_UNAVAILABLE":
                return BlackBoxStatusCodes.ERR_AUTH_BACKEND_UNAVAILABLE;
            default:
                return BlackBoxStatusCodes.ERR_AUTH_STATE_INVALID;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String clientKey(BlackBoxRequest request) {
        // MVP: usamos la identidad del binder de respuesta como instancia de cliente.
        // Es process-local y se reinicia al morir el servicio, no es identidad durable.
        Messenger replyTo = request.getReplyTo();
        if (replyTo == null) {
            return "unknown";
        }

        IBinder binder = replyTo.getBinder();
        if (binder == null) {
            return "unknown";
        }

        return Integer.toHexString(System.identityHashCode(binder));
    }

    private static String resolveCallerPackage(BlackBoxRequest request) {
        if (request == null) {
            return "unknown";
        }

        String value = request.getCallerPackage();
        if (value == null || value.trim().isEmpty()) {
            return "unknown";
        }
        return value;
    }
}
