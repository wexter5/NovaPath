package dev.novapath.process;

import dev.novapath.client.ClientRuntime;
import dev.novapath.pathing.PathingBehavior;
import dev.novapath.settings.Settings;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;

/** One long-running behaviour (goto, mine, follow, build, ...). */
public abstract class Process {
    protected final ClientRuntime rt;
    protected boolean finished;

    protected Process(ClientRuntime rt) {
        this.rt = rt;
    }

    public abstract String name();

    public abstract void tick();

    public void onStart() {
    }

    public void onStop() {
    }

    public boolean isFinished() {
        return finished;
    }

    protected void finish() {
        finished = true;
    }

    protected Minecraft mc() {
        return rt.mc();
    }

    protected Settings settings() {
        return rt.settings();
    }

    protected PathingBehavior pathing() {
        return rt.pathing();
    }

    protected void notify(String message) {
        rt.notify(message, ChatFormatting.GRAY);
    }
}
