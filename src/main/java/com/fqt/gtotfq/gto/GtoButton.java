package com.fqt.gtotfq.gto;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** A button of the mod inside GTO's book. Its place is set every frame, because the book may move or resize. */
final class GtoButton {
    static final int SIZE = 16;
    /** Above the book and its quest window. */
    private static final int DEPTH = 600;
    /** Visible on GTO's light and dark themes alike. */
    private static final int HOVER = 0x40808080;
    private static final int TOOLTIP_WIDTH = 200;

    /** Draws the icon into the given square. */
    interface Painter {
        void draw(GuiGraphics graphics, int x, int y, int size, boolean usable);
    }

    private final Painter painter;
    private final Supplier<List<Component>> tooltip;
    private final Runnable action;
    private int x, y;

    GtoButton(Painter painter, Supplier<List<Component>> tooltip, Runnable action) {
        this.painter = painter;
        this.tooltip = tooltip;
        this.action = action;
    }

    GtoButton at(int x, int y) {
        this.x = x;
        this.y = y;
        return this;
    }

    boolean isOver(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + SIZE && mouseY >= y && mouseY < y + SIZE;
    }

    /** @param usable false while a window of the book covers the button, like GTO's own ones */
    void draw(GuiGraphics graphics, int mouseX, int mouseY, boolean usable) {
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, DEPTH);
        if (usable && isOver(mouseX, mouseY)) graphics.fill(x, y, x + SIZE, y + SIZE, HOVER);
        painter.draw(graphics, x + 1, y + 1, SIZE - 2, usable);
        graphics.pose().popPose();
    }

    void drawTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!isOver(mouseX, mouseY)) return;
        Font font = Minecraft.getInstance().font;
        List<FormattedCharSequence> lines = new ArrayList<>();
        tooltip.get().forEach(line -> lines.addAll(font.split(line, TOOLTIP_WIDTH)));
        if (lines.isEmpty()) return;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, DEPTH);
        graphics.renderTooltip(font, lines, mouseX, mouseY);
        graphics.pose().popPose();
    }

    /** True if the click was meant for this button; the book must not see it then. The side buttons always belong to the book. */
    boolean click(double mouseX, double mouseY, int button) {
        if (button > 1 || !isOver(mouseX, mouseY)) return false;
        if (button == 0) {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
            action.run();
        }
        return true;
    }
}
