package com.example.blackbox.security.auth.backend;

public final class AuthBackendModels {
    private AuthBackendModels() {
    }

    public static final class ChallengeRequest {
        public final String clientInstanceId;
        public final String callerPackage;
        public final long requestedAtMs;

        public ChallengeRequest(String clientInstanceId, String callerPackage, long requestedAtMs) {
            this.clientInstanceId = clientInstanceId;
            this.callerPackage = callerPackage;
            this.requestedAtMs = requestedAtMs;
        }
    }

    public static final class ChallengeResponse {
        public final boolean ok;
        public final String sessionId;
        public final String nonce;
        public final long nonceTtlMs;
        public final long sessionTtlMs;

        public ChallengeResponse(boolean ok, String sessionId, String nonce, long nonceTtlMs, long sessionTtlMs) {
            this.ok = ok;
            this.sessionId = sessionId;
            this.nonce = nonce;
            this.nonceTtlMs = nonceTtlMs;
            this.sessionTtlMs = sessionTtlMs;
        }
    }

    public static final class VerifyRequest {
        public final String sessionId;
        public final String clientInstanceId;
        public final String nonce;
        public final String proof;
        public final long seq;
        public final long requestedAtMs;

        public VerifyRequest(
                String sessionId,
                String clientInstanceId,
                String nonce,
                String proof,
                long seq,
                long requestedAtMs
        ) {
            this.sessionId = sessionId;
            this.clientInstanceId = clientInstanceId;
            this.nonce = nonce;
            this.proof = proof;
            this.seq = seq;
            this.requestedAtMs = requestedAtMs;
        }
    }

    public static final class VerifyResponse {
        public final boolean ok;
        public final String authState;
        public final String sessionId;
        public final long nextSeq;
        public final long sessionExpiresAtMs;
        public final String errorCode;

        public VerifyResponse(
                boolean ok,
                String authState,
                String sessionId,
                long nextSeq,
                long sessionExpiresAtMs,
                String errorCode
        ) {
            this.ok = ok;
            this.authState = authState;
            this.sessionId = sessionId;
            this.nextSeq = nextSeq;
            this.sessionExpiresAtMs = sessionExpiresAtMs;
            this.errorCode = errorCode;
        }
    }

    public static final class RefreshRequest {
        public final String sessionId;
        public final long seq;
        public final long requestedAtMs;

        public RefreshRequest(String sessionId, long seq, long requestedAtMs) {
            this.sessionId = sessionId;
            this.seq = seq;
            this.requestedAtMs = requestedAtMs;
        }
    }

    public static final class RefreshResponse {
        public final boolean ok;
        public final String sessionId;
        public final long sessionExpiresAtMs;
        public final long nextSeq;
        public final String errorCode;

        public RefreshResponse(boolean ok, String sessionId, long sessionExpiresAtMs, long nextSeq, String errorCode) {
            this.ok = ok;
            this.sessionId = sessionId;
            this.sessionExpiresAtMs = sessionExpiresAtMs;
            this.nextSeq = nextSeq;
            this.errorCode = errorCode;
        }
    }
}
