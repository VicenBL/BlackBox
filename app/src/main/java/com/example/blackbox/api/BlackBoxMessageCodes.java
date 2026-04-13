package com.example.blackbox.api;

public final class BlackBoxMessageCodes {
    public static final int REQUEST_EXECUTE = 100;
    public static final int REQUEST_CANCEL = 101;
    public static final int REQUEST_PING = 102;

    public static final int RESPONSE_RESULT = 200;
    public static final int RESPONSE_ERROR = 201;
    public static final int RESPONSE_ACK = 202;

    public static final int EVENT_PROGRESS = 300;

    private BlackBoxMessageCodes() {
    }
}
