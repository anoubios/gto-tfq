package com.fqt.gtotfq.client.ui;

import dev.ftb.mods.ftblibrary.icon.Color4I;
import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftblibrary.ui.Button;
import dev.ftb.mods.ftblibrary.ui.Panel;
import dev.ftb.mods.ftblibrary.ui.Theme;
import dev.ftb.mods.ftblibrary.ui.Widget;
import dev.ftb.mods.ftblibrary.ui.WidgetType;
import dev.ftb.mods.ftblibrary.ui.input.MouseButton;
import dev.ftb.mods.ftblibrary.util.TooltipList;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/** Controls of the translation menus, drawn with the quest book's FTB theme. */
final class MenuWidgets {
    static final int ROW = 16;

    private MenuWidgets() {}
    enum Style { BUTTON, PRIMARY, TAB, DROPDOWN, SWITCH, CHECK, ROW, ICON }

    /** One clickable control; its look follows the active quest book theme. */
    static final class Control extends Button {
        private final Style style;
        private final Supplier<Component> label;
        private final Runnable action;
        private Supplier<Component> tooltipTitle = Component::empty, tooltipText;
        private BooleanSupplier enabled = () -> true, checked = () -> false, active = () -> true;
        private Supplier<Icon> icon;
        private Supplier<Component> value;
        private Supplier<Color4I> valueColor = () -> FtbStyle.MUTED;
        private Icon dimmedSource, dimmed;

        Control(Panel parent, Style style, Supplier<Component> label, Runnable action) {
            super(parent, Component.empty(), Icon.empty());
            this.style = style;
            this.label = label;
            this.action = action;
            setHeight(ROW);
        }

        Control enabled(BooleanSupplier value) { enabled = value; return this; }
        Control checked(BooleanSupplier value) { checked = value; return this; }
        /** A ticked box stays grey while its setting has no visible effect. */
        Control active(BooleanSupplier value) { active = value; return this; }
        Control icon(Icon value) { icon = () -> value; return this; }
        Control icon(Supplier<Icon> value) { icon = value; return this; }
        Control height(int value) { setHeight(value); return this; }
        Control value(Supplier<Component> text, Supplier<Color4I> color) { value = text; valueColor = color; return this; }
        Control tooltip(Supplier<Component> title, Supplier<Component> text) { tooltipTitle = title; tooltipText = text; return this; }

        @Override public Component getTitle() { return label.get(); }
        @Override public boolean isEnabled() { return enabled.getAsBoolean(); }
        @Override public WidgetType getWidgetType() { return isEnabled() ? WidgetType.mouseOver(isMouseOver()) : WidgetType.DISABLED; }
        // Disabled controls still explain why they are disabled.
        @Override public boolean shouldAddMouseOverText() { return isMouseOver(); }
        @Override public void addMouseOverText(TooltipList list) {
            FtbStyle.tooltip(list, tooltipTitle.get(), tooltipText == null ? null : tooltipText.get());
        }
        @Override public void onClicked(MouseButton button) {
            if (!button.isLeft() || !isEnabled()) return;
            playClickSound();
            action.run();
        }

        @Override public void draw(GuiGraphics g, Theme theme, int x, int y, int w, int h) {
            boolean on = isEnabled(), hovered = on && isMouseOver(), isChecked = checked.getAsBoolean();
            WidgetType type = !on ? WidgetType.DISABLED : WidgetType.mouseOver(hovered);
            Color4I color = theme.getContentColor(type);
            Component title = label.get();
            Icon currentIcon = icon == null ? null : icon.get();
            int textY = FtbStyle.textY(y, h);
            switch (style) {
                case ICON -> {
                    if (hovered) FtbStyle.hover(g, x, y, w, h);
                    int size = Math.max(4, Math.min(12, Math.min(w, h) - 2));
                    if (currentIcon != null) iconFor(currentIcon, on).draw(g, x + (w - size) / 2, y + (h - size) / 2, size, size);
                }
                case TAB -> {
                    if (isChecked) {
                        FtbStyle.shade().draw(g, x, y, w, h);
                        Color4I.WHITE.withAlpha(40).draw(g, x, y, w, h);
                        Color4I.WHITE.withAlpha(170).draw(g, x, y + h - 1, w, 1);
                        color = theme.getContentColor(WidgetType.NORMAL);
                    } else {
                        theme.drawButton(g, x, y, w, h, type);
                        if (!hovered) color = FtbStyle.MUTED;
                    }
                    FtbStyle.textCentered(g, theme, title, x + 2, textY, w - 4, color);
                }
                case PRIMARY -> {
                    theme.drawButton(g, x, y, w, h, type);
                    if (on) FtbStyle.ON.withAlpha(hovered ? 170 : 120).draw(g, x + 1, y + 1, w - 2, h - 2);
                    FtbStyle.textCentered(g, theme, title, x + 4, textY, w - 8, on ? Color4I.WHITE : color);
                }
                case BUTTON -> {
                    theme.drawButton(g, x, y, w, h, type);
                    FtbStyle.textCentered(g, theme, title, x + 3, textY, w - 6, color);
                }
                case DROPDOWN -> {
                    theme.drawButton(g, x, y, w, h, type);
                    int left = x + 4;
                    if (currentIcon != null) {
                        iconFor(currentIcon, on).draw(g, left, y + (h - 12) / 2, 12, 12);
                        left += 16;
                    }
                    int right = x + w - 4 - FtbStyle.textRight(g, theme, Component.literal("▼"), x + w - 4, textY, 10, FtbStyle.MUTED) - 5;
                    if (value != null) right -= FtbStyle.textRight(g, theme, value.get(), right, textY, (right - left) / 3, FtbStyle.MUTED) + 6;
                    FtbStyle.text(g, theme, title, left, textY, right - left, color);
                }
                case SWITCH -> {
                    theme.drawButton(g, x, y, w, h, type);
                    if (isChecked) FtbStyle.ON.withAlpha(hovered ? 70 : 45).draw(g, x + 1, y + 1, w - 2, h - 2);
                    if (currentIcon != null) currentIcon.draw(g, x + 4, y + (h - 12) / 2, 12, 12);
                    int valueWidth = value == null ? 0 : FtbStyle.textRight(g, theme, value.get().copy().withStyle(ChatFormatting.BOLD),
                            x + w - 6, textY, w / 3, valueColor.get()) + 8;
                    FtbStyle.text(g, theme, title, x + 20, textY, w - 26 - valueWidth, color);
                }
                case CHECK -> {
                    if (hovered) FtbStyle.hover(g, x, y, w, h);
                    FtbStyle.checkbox(g, x + 2, y + (h - 10) / 2, 10, isChecked, on && active.getAsBoolean());
                    FtbStyle.text(g, theme, title, x + 16, textY, w - 18, color);
                }
                case ROW -> {
                    if (hovered) FtbStyle.hover(g, x, y, w, h);
                    int valueWidth = value == null ? 0 : FtbStyle.textRight(g, theme, value.get(), x + w - 4, textY, w / 3,
                            on ? valueColor.get() : FtbStyle.MUTED) + 8;
                    FtbStyle.text(g, theme, title, x + 4, textY, w - 8 - valueWidth, color);
                }
            }
        }

        private Icon iconFor(Icon source, boolean enabled) {
            if (enabled) return source;
            if (dimmedSource != source) {
                dimmedSource = source;
                dimmed = source.withTint(Color4I.GRAY.withAlpha(150));
            }
            return dimmed;
        }
    }

    /** "Label   [control]" form row; labels share one column so the controls line up. */
    static final class FieldRow extends Panel {
        private final int labelWidth;
        private final Supplier<Component> label;
        private final Function<Panel, Control> factory;
        private Control control;

        FieldRow(Panel parent, int labelWidth, Supplier<Component> label, Function<Panel, Control> factory) {
            super(parent);
            this.labelWidth = labelWidth;
            this.label = label;
            this.factory = factory;
            setHeight(ROW);
        }

        @Override public void addWidgets() {
            control = factory.apply(this);
            add(control);
        }
        @Override public void alignWidgets() { control.setPosAndSize(labelWidth, 0, width - labelWidth, height); }
        @Override public void drawBackground(GuiGraphics g, Theme theme, int x, int y, int w, int h) {
            FtbStyle.text(g, theme, label.get(), x + 2, FtbStyle.textY(y, h), labelWidth - 6, theme.getContentColor(WidgetType.NORMAL));
        }
    }

    /** Yellow group title, as in FTB config screens. */
    static final class SectionHeader extends Widget {
        private final Component label;
        SectionHeader(Panel parent, Component label) { super(parent); this.label = label; setHeight(14); }
        @Override public void draw(GuiGraphics g, Theme theme, int x, int y, int w, int h) {
            int textWidth = FtbStyle.text(g, theme, label, x + 2, y + 5, w - 4, FtbStyle.HEADER);
            if (w - textWidth - 10 > 0) FtbStyle.separator().draw(g, x + textWidth + 8, y + 9, w - textWidth - 10, 1);
        }
    }
}
