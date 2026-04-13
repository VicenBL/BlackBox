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

    public static final Set<String> DEFAULT_ALLOWED_CALLERS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "com.example.devicelink",
                    "com.example.blackboxclient"
            ))
    );

    private BlackBoxSecurity() {
    }
}
