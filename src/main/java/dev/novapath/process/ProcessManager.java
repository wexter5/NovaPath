package dev.novapath.process;

import dev.novapath.client.ClientRuntime;

import java.util.ArrayDeque;
import java.util.Deque;

/** Runs one process at a time, with a FIFO backlog. */
public final class ProcessManager {
    private final ClientRuntime rt;
    private final Deque<Process> queue = new ArrayDeque<>();
    private Process current;
    private String lastFailure;

    public ProcessManager(ClientRuntime rt) {
        this.rt = rt;
    }

    public void start(Process process) {
        cancel();
        current = process;
        current.onStart();
    }

    public void enqueue(Process process) {
        if (current == null) {
            start(process);
        } else {
            queue.add(process);
        }
    }

    public void tick() {
        if (current == null) {
            return;
        }
        if (current.isFinished()) {
            advance();
            return;
        }
        current.tick();
        if (current.isFinished()) {
            advance();
        }
    }

    private void advance() {
        lastFailure = rt.pathing().hasFailed() ? rt.pathing().failReason() : null;
        if (current != null) {
            current.onStop();
        }
        rt.pathing().stop();
        Process next = queue.poll();
        current = next;
        if (next != null) {
            next.onStart();
        }
    }

    public void cancel() {
        lastFailure = null;
        if (current != null) {
            current.onStop();
        }
        current = null;
        queue.clear();
        rt.pathing().stop();
    }

    public void cancelCurrent() {
        if (current != null) {
            current.onStop();
        }
        current = null;
        rt.pathing().stop();
        Process next = queue.poll();
        if (next != null) {
            current = next;
            next.onStart();
        }
    }

    public String lastFailure() {
        return lastFailure;
    }

    public boolean isBusy() {
        return current != null;
    }

    public Process current() {
        return current;
    }

    public int queued() {
        return queue.size();
    }

    public String status() {
        return current == null ? "idle" : current.name();
    }
}
