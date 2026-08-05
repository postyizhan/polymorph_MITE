package com.github.postyizhan.polymorph.mixin;

import net.minecraft.GuiContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiContainer.class)
public abstract class GuiContainerMixin {

    @Inject(method = "drawScreen", at = @At("TAIL"))
    private void onDrawScreenTail(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        // Phase C: delegate to SelectorRenderer
    }
}
