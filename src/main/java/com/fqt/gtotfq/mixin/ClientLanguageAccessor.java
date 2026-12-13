package com.fqt.gtotfq.mixin;

import net.minecraft.client.resources.language.ClientLanguage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

@Mixin(ClientLanguage.class)
public interface ClientLanguageAccessor {
    @Invoker("<init>")
    static ClientLanguage gtotfq$create(Map<String, String> storage, boolean rightToLeft) {
        throw new AssertionError();
    }
}
