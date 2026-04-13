package com.example.blackbox.core;

import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;

public interface ActionHandler {
    String action();

    BlackBoxResult handle(BlackBoxRequest request) throws Exception;
}
