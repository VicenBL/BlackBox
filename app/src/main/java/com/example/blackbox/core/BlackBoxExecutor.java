package com.example.blackbox.core;

import android.os.SystemClock;

import com.example.blackbox.api.BlackBoxStatusCodes;
import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class BlackBoxExecutor {
    public interface CompletionCallback {
        void onCompleted(BlackBoxResult result);
    }

    private final ExecutorService workerExecutor = Executors.newFixedThreadPool(2);
    private final ScheduledExecutorService timeoutExecutor = Executors.newSingleThreadScheduledExecutor();
    private final ConcurrentHashMap<String, TaskState> runningTasks = new ConcurrentHashMap<>();

    public void submit(BlackBoxRequest request, ActionHandler handler, CompletionCallback callback) {
        String requestId = request.getRequestId();
        TaskState state = new TaskState();

        if (runningTasks.putIfAbsent(requestId, state) != null) {
            callback.onCompleted(
                    BlackBoxResult.error(requestId, BlackBoxStatusCodes.ERR_EXECUTION_FAILED, "El request_id está duplicado")
            );
            return;
        }

        long startedAt = SystemClock.elapsedRealtime();

        state.future = workerExecutor.submit(() -> {
            try {
                BlackBoxResult handlerResult = handler.handle(request);
                if (handlerResult == null) {
                    complete(
                            requestId,
                            state,
                            callback,
                            BlackBoxResult.error(
                                    requestId,
                                    BlackBoxStatusCodes.ERR_EXECUTION_FAILED,
                                    "El handler devolvió un resultado nulo"
                            ).withElapsedMs(SystemClock.elapsedRealtime() - startedAt)
                    );
                    return;
                }

                complete(
                        requestId,
                        state,
                        callback,
                        handlerResult.withElapsedMs(SystemClock.elapsedRealtime() - startedAt)
                );
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                complete(
                        requestId,
                        state,
                        callback,
                        BlackBoxResult.canceled(
                                requestId,
                                BlackBoxStatusCodes.ERR_REQUEST_CANCELED,
                                "Solicitud cancelada",
                                SystemClock.elapsedRealtime() - startedAt
                        )
                );
            } catch (Exception exception) {
                complete(
                        requestId,
                        state,
                        callback,
                        BlackBoxResult.error(
                                requestId,
                                BlackBoxStatusCodes.ERR_EXECUTION_FAILED,
                                "La ejecución ha fallado"
                        ).withElapsedMs(SystemClock.elapsedRealtime() - startedAt)
                );
            }
        });

        state.timeoutFuture = timeoutExecutor.schedule(() -> {
            if (!state.responded.compareAndSet(false, true)) {
                return;
            }
            Future<?> future = state.future;
            if (future != null) {
                future.cancel(true);
            }
            runningTasks.remove(requestId);
            callback.onCompleted(
                    BlackBoxResult.timeout(
                            requestId,
                            BlackBoxStatusCodes.ERR_REQUEST_TIMEOUT,
                            "Se ha agotado el tiempo de espera",
                            SystemClock.elapsedRealtime() - startedAt
                    )
            );
        }, request.getTimeoutMs(), TimeUnit.MILLISECONDS);
    }

    public boolean cancel(String requestId) {
        TaskState state = runningTasks.get(requestId);
        if (state == null) {
            return false;
        }

        if (!state.responded.compareAndSet(false, true)) {
            return false;
        }

        if (state.timeoutFuture != null) {
            state.timeoutFuture.cancel(true);
        }

        if (state.future != null) {
            state.future.cancel(true);
        }

        runningTasks.remove(requestId);
        return true;
    }

    public void shutdown() {
        for (TaskState state : runningTasks.values()) {
            if (state.future != null) {
                state.future.cancel(true);
            }
            if (state.timeoutFuture != null) {
                state.timeoutFuture.cancel(true);
            }
        }
        runningTasks.clear();
        workerExecutor.shutdownNow();
        timeoutExecutor.shutdownNow();
    }

    private void complete(String requestId, TaskState state, CompletionCallback callback, BlackBoxResult result) {
        if (!state.responded.compareAndSet(false, true)) {
            return;
        }

        if (state.timeoutFuture != null) {
            state.timeoutFuture.cancel(true);
        }

        runningTasks.remove(requestId);
        callback.onCompleted(result);
    }

    private static final class TaskState {
        private final AtomicBoolean responded = new AtomicBoolean(false);
        private volatile Future<?> future;
        private volatile ScheduledFuture<?> timeoutFuture;
    }
}
