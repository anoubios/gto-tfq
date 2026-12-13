package com.fqt.gtotfq.client.ui;

import net.minecraft.client.gui.GuiGraphics;

/** The pulse around the translate and read-aloud buttons: yellow while working, green when done, red on errors. */
public final class StatusRings {
    public static final int WORKING = 0xFFCC00;
    public static final int DONE = 0x00B850;
    public static final int ERROR = 0xCC0000;

    private StatusRings() {}

    public static void draw(GuiGraphics graphics, int centerX, int centerY, int color) {
        float time = (System.currentTimeMillis() % 1500) / 1500f;
        for (int ring = 0; ring < 3; ring++) {
            float progress = (time + ring / 3f) % 1f;
            // Buttons sit close to each other, so the pulse stays near the icon.
            ring(graphics, centerX, centerY, 3 + (int) (progress * 8) * 5 / 8, color, (int) ((1f - progress) * 120));
        }
    }

    private static void ring(GuiGraphics graphics, int cx, int cy, int radius, int color, int alpha) {
        if (alpha <= 0) return;
        int argb = (Math.min(alpha, 255) << 24) | (color & 0xFFFFFF);
        int outer = radius + 1;
        int inner = Math.max(0, radius - 1);
        for (int dy = -outer; dy <= outer; dy++) {
            int outerDx = (int) Math.sqrt((double) outer * outer - (double) dy * dy);
            if (Math.abs(dy) < inner) {
                int innerDx = (int) Math.sqrt((double) inner * inner - (double) dy * dy);
                graphics.fill(cx - outerDx, cy + dy, cx - innerDx, cy + dy + 1, argb);
                graphics.fill(cx + innerDx + 1, cy + dy, cx + outerDx + 1, cy + dy + 1, argb);
            } else {
                graphics.fill(cx - outerDx, cy + dy, cx + outerDx + 1, cy + dy + 1, argb);
            }
        }
    }
}
