package com.example.blackbox.core;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class RequestRouter {
    private final Map<String, ActionHandler> handlersByAction = new HashMap<>();

    public RequestRouter(List<ActionHandler> handlers) {
        if (handlers == null) {
            return;
        }

        for (ActionHandler handler : handlers) {
            // Ignorar entradas nulas hace más robusta la composición del servicio
            // sin obligar al router a conocer cada dependencia concreta.
            if (handler == null || handler.action() == null) {
                continue;
            }
            // Si dos handlers declaran la misma acción, el último gana; mantener acciones
            // únicas es parte del contrato de registro.
            handlersByAction.put(handler.action(), handler);
        }
    }

    public ActionHandler findHandler(String action) {
        if (action == null) {
            return null;
        }
        return handlersByAction.get(action);
    }
}
