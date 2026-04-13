package com.example.blackbox.api;

public final class BlackBoxStatusCodes {
    public static final int SUCCESS = 0;

    public static final int ERR_PROTOCOL_VERSION_UNSUPPORTED = 1000;
    public static final int ERR_REQUEST_ID_MISSING = 1001;
    public static final int ERR_REPLY_TO_MISSING = 1002;
    public static final int ERR_ACTION_MISSING = 1003;
    public static final int ERR_ACTION_UNKNOWN = 1004;
    public static final int ERR_PAYLOAD_INVALID_JSON = 1005;
    public static final int ERR_TIMEOUT_INVALID = 1006;

    public static final int ERR_CALLER_UNAUTHORIZED = 2000;
    public static final int ERR_PERMISSION_DENIED = 2001;

    public static final int ERR_HANDLER_NOT_AVAILABLE = 3000;
    public static final int ERR_EXECUTION_FAILED = 3001;
    public static final int ERR_REQUEST_TIMEOUT = 3002;
    public static final int ERR_REQUEST_CANCELED = 3003;
    public static final int ERR_REQUEST_NOT_FOUND = 3004;

    public static final int ERR_INTERNAL = 9000;

    private BlackBoxStatusCodes() {
    }
}
