package com.example.blackbox.handlers.ping;

import com.example.blackbox.api.BlackBoxActions;
import com.example.blackbox.api.ProtocolVersion;
import com.example.blackbox.core.ActionHandler;
import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;

import org.json.JSONObject;

public class PingHandler implements ActionHandler {
    @Override
    public String action() {
        return BlackBoxActions.BLACKBOX_PING;
    }

    @Override
    public BlackBoxResult handle(BlackBoxRequest request) throws Exception {
        JSONObject data = new JSONObject();
        data.put("service", "blackbox");
        data.put("protocol_version", ProtocolVersion.CURRENT);
        data.put("server_time_ms", System.currentTimeMillis());

        return BlackBoxResult.success(
                request.getRequestId(),
                "PONG",
                data.toString(),
                0L
        );
    }
}
