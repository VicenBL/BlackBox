package com.example.blackbox.api;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class BlackBoxSecurity {
    public static final String PERMISSION_BIND_BLACKBOX_SERVICE =
            "com.example.blackbox.permission.BIND_BLACKBOX_SERVICE";
    public static final String ACTION_BIND_BLACKBOX =
            "com.example.blackbox.action.BIND_BLACKBOX";
    public static final String ACTION_SET_AUTH_BACKEND_URL =
            "com.example.blackbox.action.SET_AUTH_BACKEND_URL";
    public static final String EXTRA_AUTH_BACKEND_URL = "auth_backend_url";

    public static final boolean AUTH_BACKEND_ENABLED = true;
    public static final String AUTH_BACKEND_BASE_URL = "http://blackbox-mock.local:8080";
    public static final String AUTH_BACKEND_EMULATOR_BASE_URL = "http://10.0.2.2:8080";
    public static final String AUTH_BACKEND_LOCALHOST_BASE_URL = "http://localhost:8080";
    public static final int AUTH_BACKEND_CONNECT_TIMEOUT_MS = 2_000;
    public static final int AUTH_BACKEND_READ_TIMEOUT_MS = 3_000;
    public static final String AUTH_BACKEND_PREFS = "blackbox_auth_backend_prefs";
    public static final String AUTH_BACKEND_PREFS_URL_KEY = "auth_backend_url";

    public static final Set<String> DEFAULT_ALLOWED_CALLERS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "com.example.devicelink",
                    "com.example.blackboxclient"
            ))
    );

    private BlackBoxSecurity() {
    }
}
