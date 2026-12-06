package dev.novapath.client;

import dev.novapath.core.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Draws a compact Baritone-style status panel. */
public final class HudRenderer {
    private final ClientRuntime rt;

    public HudRenderer(ClientRuntime rt) {
        this.rt = rt;
    }

    public void render(GuiGraphicsExtractor g) {
        Minecraft mc = rt.mc();
        if (!rt.settings().renderHud || mc.player == null || mc.level == null) {
            return;
        }
        List<String> lines = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        lines.add("NovaPath " + dev.novapath.NovaPath.VERSION);
        colors.add(0xFF5FE7FF);

        String proc = rt.processes().status();
        lines.add("proc: " + proc + (rt.processes().queued() > 0 ? " (+" + rt.processes().queued() + ")" : ""));
        colors.add(0xFFE8E8E8);

        lines.add("path: " + rt.pathing().status());
        colors.add(0xFFF5D76E);

        var goal = rt.pathing().goal();
        if (goal != null) {
            lines.add("goal: " + goal.describe());
            colors.add(0xFFB8B8B8);
        }
        Path path = rt.pathing().currentPath();
        if (path != null) {
            lines.add(String.format(Locale.ROOT, "nodes: %d  cost: %.1f", path.size(), path.totalCost()));
            colors.add(0xFFB8B8B8);
        }

        var p = mc.player;
        lines.add(String.format(Locale.ROOT, "pos: %d %d %d", p.getBlockX(), p.getBlockY(), p.getBlockZ()));
        colors.add(0xFF8FB7FF);

        var vitals = rt.vitals();
        if (vitals != null) {
            lines.add(String.format(Locale.ROOT, "HP %.0f/%.0f  Armor %d  Food %d  %.1f b/s",
                    vitals.health(), vitals.maxHealth(), vitals.armor(), vitals.food(), vitals.speed()));
            colors.add(vitals.criticalHealth() ? 0xFFFF7676 : 0xFFD8E5EF);
            if (vitals.submerged() || vitals.air() < vitals.maxAir() || vitals.onFire() || vitals.freezing()) {
                lines.add(String.format(Locale.ROOT, "Air %d/%d%s%s", vitals.air(), vitals.maxAir(),
                        vitals.onFire() ? "  Burning" : "", vitals.freezing() ? "  Freezing" : ""));
                colors.add(vitals.lowAir() || vitals.onFire() ? 0xFFFF7676 : 0xFF8FB7FF);
            }
        }

        if (rt.pathing().hasFailed()) {
            lines.add("last error: " + rt.pathing().failReason());
            colors.add(0xFFFF7676);
        }

        int x = 4;
        int y = 4;
        int lineHeight = 10;
        int width = 80;
        for (String line : lines) {
            width = Math.max(width, mc.font.width(line));
        }
        int height = lines.size() * lineHeight + 6;
        g.fill(x - 2, y - 2, x + width + 8, y + height, 0x8C000000);
        g.fill(x - 2, y - 2, x + 2, y + height, 0xFF3FC7E8);
        for (int i = 0; i < lines.size(); i++) {
            g.text(mc.font, lines.get(i), x + 4, y + 2 + i * lineHeight, colors.get(i), true);
        }
    }
}
