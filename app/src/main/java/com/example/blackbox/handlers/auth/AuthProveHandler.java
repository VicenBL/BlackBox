package com.example.blackbox.handlers.auth;

import com.example.blackbox.api.BlackBoxActions;
import com.example.blackbox.core.ActionHandler;
import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;
import com.example.blackbox.security.auth.AuthSessionService;

public class AuthProveHandler implements ActionHandler {
    private final AuthSessionService authSessionService;

    public AuthProveHandler(AuthSessionService authSessionService) {
        this.authSessionService = authSessionService;
    }

    @Override
    public String action() {
        return BlackBoxActions.AUTH_PROVE;
    }

    @Override
    public BlackBoxResult handle(BlackBoxRequest request) throws Exception {
        return authSessionService.prove(request);
    }
}
