package dev.novapath.extras;

import dev.novapath.client.ClientRuntime;
import net.minecraft.ChatFormatting;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Records and replays NovaPath commands. */
public final class MacroManager {
    private final ClientRuntime rt;
    private final Map<String, List<String>> macros = new LinkedHashMap<>();
    private String recording;
    private List<String> buffer;
    private final Deque<String> playback = new ArrayDeque<>();
    private int delay;
    private int tickDelay = 3;

    public MacroManager(ClientRuntime rt) {
        this.rt = rt;
    }

    public boolean isRecording() {
        return recording != null;
    }

    public void startRecording(String name) {
        recording = name;
        buffer = new ArrayList<>();
        rt.notify("recording macro '" + name + "'", ChatFormatting.YELLOW);
    }

    public void stopRecording() {
        if (recording == null) {
            rt.notify("not recording", ChatFormatting.RED);
            return;
        }
        macros.put(recording, buffer);
        rt.notify("saved macro '" + recording + "' (" + buffer.size() + " commands)", ChatFormatting.GREEN);
        recording = null;
        buffer = null;
    }

    public void record(String command) {
        if (recording != null && buffer != null) {
            buffer.add(command);
        }
    }

    public void play(String name) {
        List<String> list = macros.get(name);
        if (list == null || list.isEmpty()) {
            rt.notify("unknown or empty macro '" + name + "'", ChatFormatting.RED);
            return;
        }
        playback.clear();
        playback.addAll(list);
        delay = 0;
        rt.notify("playing macro '" + name + "' (" + list.size() + " commands)", ChatFormatting.YELLOW);
    }

    public List<String> names() {
        return new ArrayList<>(macros.keySet());
    }

    public boolean delete(String name) {
        return macros.remove(name) != null;
    }

    public void setTickDelay(int ticks) {
        this.tickDelay = Math.max(1, ticks);
    }

    public void cancelPlayback() {
        playback.clear();
    }

    public void tick() {
        if (playback.isEmpty()) {
            return;
        }
        if (delay > 0) {
            delay--;
            return;
        }
        String next = playback.poll();
        delay = tickDelay;
        if (next != null) {
            rt.commands().dispatch(next);
        }
    }

    public String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append(recording != null ? "recording " + recording : "idle");
        sb.append(", macros: ");
        if (macros.isEmpty()) {
            sb.append("none");
        } else {
            sb.append(String.join(", ", macros.keySet()));
        }
        return sb.toString();
    }

    public String normalize(String name) {
        return name.toLowerCase(Locale.ROOT).trim();
    }
}
