package com.github.postyizhan.polymorph.mixin;

import net.minecraft.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(GuiScreen.class)
public abstract class GuiScreenMixin {
    // Phase C: handleMouseInput HEAD for scroll wheel
}
