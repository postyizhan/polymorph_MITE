package com.github.postyizhan.polymorph.mixin;

import com.github.postyizhan.polymorph.core.CandidateSnapshot;
import com.github.postyizhan.polymorph.core.CraftingContainerAccess;
import com.github.postyizhan.polymorph.core.RecipeCandidate;
import com.github.postyizhan.polymorph.core.RecipeCandidateFinder;
import com.github.postyizhan.polymorph.core.RecipeSelection;
import com.github.postyizhan.polymorph.core.SelectionStore;
import net.minecraft.CraftingManager;
import net.minecraft.CraftingResult;
import net.minecraft.EntityPlayer;
import net.minecraft.IRecipe;
import net.minecraft.InventoryCrafting;
import net.minecraft.MITEContainerCrafting;
import net.minecraft.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

@Mixin(MITEContainerCrafting.class)
public abstract class MITEContainerCraftingMixin implements CraftingContainerAccess {
    @Shadow private CraftingResult previous_crafting_result;

    @Redirect(
            method = "onCraftMatrixChanged",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/CraftingManager;findMatchingRecipe(Lnet/minecraft/InventoryCrafting;Lnet/minecraft/World;Lnet/minecraft/EntityPlayer;)Lnet/minecraft/CraftingResult;")
    )
    private CraftingResult polymorph$selectRecipe(CraftingManager manager, InventoryCrafting matrix,
                                                  World world, EntityPlayer player) {
        CraftingResult vanillaResult = manager.findMatchingRecipe(matrix, world, player);
        if (vanillaResult != null && vanillaResult.recipe == null) {
            return vanillaResult;
        }

        MITEContainerCrafting container = (MITEContainerCrafting) (Object) this;
        RecipeSelection selection = SelectionStore.get(player, world.isRemote);
        List<RecipeCandidate> candidates = RecipeCandidateFinder.find(container, world, selection);
        // 仅服务端记快照：命令在服务端执行，且客户端也跑本方法（§2.1 两端各自枚举），
        // 单人模式下两端共享同一 JVM，若客户端也写会互相污染。空候选不覆盖，理由见
        // CandidateSnapshot 类注释（关界面必然清空矩阵）。
        if (!world.isRemote) {
            CandidateSnapshot.record(player, candidates);
        }
        if (candidates.isEmpty()) {
            return vanillaResult;
        }

        RecipeCandidate selected = candidates.stream()
                .filter(candidate -> RecipeCandidateFinder.matches(candidate, selection))
                .findFirst()
                .orElse(candidates.get(0));
        if (!RecipeCandidateFinder.matches(selected, selection)) {
            SelectionStore.set(player, world.isRemote, RecipeCandidateFinder.selectionOf(selected));
        }

        IRecipe recipe = selected.recipe();
        if (!recipe.matches(matrix, world) || container.isRecipeForbidden(recipe)) {
            return vanillaResult;
        }
        CraftingResult result = recipe.getCraftingResult(matrix);
        if (result == null || result.item_stack == null || container.isCraftingResultForbidden(result)) {
            return vanillaResult;
        }
        return result;
    }

    @Override
    public void polymorph$forceRefresh() {
        this.previous_crafting_result = null;
    }
}
