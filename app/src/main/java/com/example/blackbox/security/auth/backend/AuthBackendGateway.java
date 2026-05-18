package com.example.blackbox.security.auth.backend;

import java.io.IOException;

public interface AuthBackendGateway {
    AuthBackendModels.ChallengeResponse challenge(AuthBackendModels.ChallengeRequest request) throws IOException;

    AuthBackendModels.VerifyResponse verify(AuthBackendModels.VerifyRequest request) throws IOException;

    AuthBackendModels.RefreshResponse refresh(AuthBackendModels.RefreshRequest request) throws IOException;
}
