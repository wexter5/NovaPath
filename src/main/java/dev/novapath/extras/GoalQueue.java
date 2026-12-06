package dev.novapath.extras;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** FIFO of chat commands executed after the current process ends. */
public final class GoalQueue {
    private final Deque<String> commands = new ArrayDeque<>();

    public void add(String command) {
        commands.add(command);
    }

    public String poll() {
        return commands.poll();
    }

    public boolean isEmpty() {
        return commands.isEmpty();
    }

    public int size() {
        return commands.size();
    }

    public List<String> list() {
        return new ArrayList<>(commands);
    }

    public void clear() {
        commands.clear();
    }
}
