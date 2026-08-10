package com.github.postyizhan.polymorph.integration.emi;

import com.github.postyizhan.polymorph.Polymorph;
import com.github.postyizhan.polymorph.core.ClientSelectionState;
import com.github.postyizhan.polymorph.core.RecipeCandidate;
import com.github.postyizhan.polymorph.network.PolymorphPackets;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.stack.EmiStack;
import net.minecraft.GuiContainer;
import net.minecraft.ItemStack;
import net.minecraft.MITEContainerCrafting;
import net.minecraft.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * EMI 填充配方后，按输出指纹在候选集里认领对应配方。
 *
 * <p>{@code @Pseudo} + 独立 mixin config（{@code required: false}）：EMI 是软依赖，缺席时
 * 本 mixin 静默跳过，不得让整个 mod 起不来。
 *
 * <p>**不做 id 映射**（与源 mod 的架构差异）：{@code EmiRecipe} 只有 {@code getId()}，
 * {@code EmiCraftingRecipe} 不持有 {@code IRecipe}，且 {@code VanillaPlugin.addRecipeSafe}
 * 的 IRecipe 参数只用于异常日志、配方表索引未编入 id —— 无反查路径。但也不需要：
 * TAIL 时矩阵已填好、{@code onCraftMatrixChanged} 已跑、候选集已是新矩阵的候选集，
 * 按输出指纹认领即可，也无需 JEI 那种握手包。详见 08-emi-integration.md §2.2。
 */
@Pseudo
@Mixin(targets = "dev.emi.emi.registry.EmiRecipeFiller", remap = false)
public abstract class EmiRecipeFillerMixin {
    /**
     * {@code action} 声明为 Object 而非 EmiFillAction：本方法只透传不使用它，
     * 少一个对 EMI 类型的编译期依赖。
     */
    @Inject(method = "performFill", at = @At("TAIL"), remap = false)
    private static void polymorph$claimFilledRecipe(EmiRecipe recipe, GuiContainer screen,
                                                    Object action, int amount,
                                                    CallbackInfoReturnable<Boolean> cir) {
        try {
            if (!Boolean.TRUE.equals(cir.getReturnValue()) || recipe == null) {
                return;
            }
            ItemStack target = polymorph$firstOutput(recipe);
            if (target == null) {
                return;
            }
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.thePlayer == null || mc.theWorld == null
                    || !(mc.thePlayer.openContainer instanceof MITEContainerCrafting container)) {
                return;
            }

            ClientSelectionState state = ClientSelectionState.get();
            state.refresh(container, mc.theWorld);
            List<RecipeCandidate> candidates = state.candidates();
            for (int i = 0; i < candidates.size(); i++) {
                ItemStack output = candidates.get(i).recipe().getRecipeOutput();
                if (output == null || output.itemID != target.itemID
                        || output.getItemSubtype() != target.getItemSubtype()) {
                    continue;
                }
                // 命中即认领。stackSize 不参与比对——EMI 展示的份数可能与配方定义不同。
                state.applyOptimistic(i);
                PolymorphPackets.sendSelect(container.windowId, candidates.get(i).globalIndex(),
                        output.itemID, output.getItemSubtype(), output.stackSize);
                return;
            }
            // 指纹无匹配（被 isRecipeForbidden 挡掉、或候选超上限被截断）→ 不发包、不改选择。
            // redirect 侧每次全量复验，选不中不构成安全问题；强行选择会造成两端分叉。
        } catch (Throwable throwable) {
            // EMI 的 performFill 由其 GUI 事件驱动，异常外泄会打断 EMI 自身的填充流程。
            // 认领失败只是少一次便利，不值得让 EMI 出错。
            Polymorph.LOGGER.error("Failed to claim EMI-filled recipe", throwable);
        }
    }

    private static ItemStack polymorph$firstOutput(EmiRecipe recipe) {
        List<EmiStack> outputs = recipe.getOutputs();
        if (outputs == null || outputs.isEmpty()) {
            return null;
        }
        EmiStack first = outputs.get(0);
        if (first == null || first.isEmpty()) {
            return null;
        }
        return first.getItemStack();
    }
}
