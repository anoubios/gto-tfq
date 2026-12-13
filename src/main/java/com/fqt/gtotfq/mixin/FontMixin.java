package com.fqt.gtotfq.mixin;

import com.fqt.gtotfq.gto.ScreenText;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Notes what is drawn while GTO's book is being read, see {@link ScreenText}. ModernUI, a part of
 * the pack, replaces these three methods; the higher priority lets the notes be added to its
 * versions. Without them the mod only loses the buttons that depend on the open quest.
 */
@Mixin(value = Font.class, priority = 3000)
public abstract class FontMixin {
    @Inject(method = "drawInBatch(Ljava/lang/String;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;IIZ)I",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void gtotfq$noteString(String text, float x, float y, int color, boolean shadow, Matrix4f matrix, MultiBufferSource buffers,
                                   Font.DisplayMode mode, int background, int light, boolean bidirectional, CallbackInfoReturnable<Integer> cir) {
        if (!ScreenText.isRecording()) return;
        ScreenText.Title title = ScreenText.add(text, x, y, matrix);
        if (title != null) cir.setReturnValue(gtotfq$draw(title, Style.EMPTY, x, y, color, shadow, matrix, buffers, mode, background, light));
    }

    @Inject(method = "drawInBatch(Lnet/minecraft/network/chat/Component;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)I",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void gtotfq$noteComponent(Component text, float x, float y, int color, boolean shadow, Matrix4f matrix, MultiBufferSource buffers,
                                      Font.DisplayMode mode, int background, int light, CallbackInfoReturnable<Integer> cir) {
        if (!ScreenText.isRecording()) return;
        ScreenText.Title title = ScreenText.add(text.getString(), x, y, matrix);
        if (title != null) cir.setReturnValue(gtotfq$draw(title, text.getStyle(), x, y, color, shadow, matrix, buffers, mode, background, light));
    }

    @Inject(method = "drawInBatch(Lnet/minecraft/util/FormattedCharSequence;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)I",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void gtotfq$noteSequence(FormattedCharSequence text, float x, float y, int color, boolean shadow, Matrix4f matrix, MultiBufferSource buffers,
                                     Font.DisplayMode mode, int background, int light, CallbackInfoReturnable<Integer> cir) {
        if (!ScreenText.isRecording()) return;
        ScreenText.Title title = ScreenText.add(text, x, y, matrix);
        if (title == null) return;
        Style[] style = {Style.EMPTY};
        text.accept((index, first, codePoint) -> {
            style[0] = first;
            return false;
        });
        cir.setReturnValue(gtotfq$draw(title, style[0], x, y, color, shadow, matrix, buffers, mode, background, light));
    }

    @Unique
    private int gtotfq$draw(ScreenText.Title title, Style style, float x, float y, int color, boolean shadow, Matrix4f matrix,
                            MultiBufferSource buffers, Font.DisplayMode mode, int background, int light) {
        Font font = (Font) (Object) this;
        return ScreenText.unnoted(() -> font.drawInBatch(title.styled(style), x + title.shift(font), y, color, shadow, matrix, buffers, mode, background, light));
    }
}
