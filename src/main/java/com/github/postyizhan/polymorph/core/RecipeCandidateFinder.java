package com.github.postyizhan.polymorph.core;

import net.minecraft.CraftingManager;
import net.minecraft.CraftingResult;
import net.minecraft.EnumQuality;
import net.minecraft.IRecipe;
import net.minecraft.ItemStack;
import net.minecraft.MITEContainerCrafting;
import net.minecraft.World;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class RecipeCandidateFinder {
    public static final int MAX_CANDIDATES = 15;

    private RecipeCandidateFinder() {
    }

    public static List<RecipeCandidate> find(MITEContainerCrafting container, World world, RecipeSelection currentSelection) {
        List recipes = CraftingManager.getInstance().getRecipeList();
        List<RecipeCandidate> all = new ArrayList<>();
        Set<CandidateKey> seen = new HashSet<>();

        for (int i = 0; i < recipes.size(); i++) {
            IRecipe recipe = (IRecipe) recipes.get(i);
            // getRecipeOutput() 无非空契约（ShapedRecipes 直接返回字段），且它与下方过滤所查的
            // getCraftingResult().item_stack 是两个不同字段。输出为 null 的配方根本无法表达为选择指纹,
            // 跨端既选不中也确认不了，故在此跳过；否则 selectionOf() 会在 redirect 内 NPE,
            // 而那条路径无 try/catch，异常将传播进 onCraftMatrixChanged。
            if (recipe.getRecipeOutput() == null) {
                continue;
            }
            if (!recipe.matches(container.craft_matrix, world) || container.isRecipeForbidden(recipe)) {
                continue;
            }
            CraftingResult result = recipe.getCraftingResult(container.craft_matrix);
            if (result == null || result.item_stack == null || container.isCraftingResultForbidden(result)) {
                continue;
            }
            CandidateKey key = CandidateKey.of(result);
            RecipeCandidate candidate = new RecipeCandidate(i, recipe, result);
            if (seen.add(key)) {
                all.add(candidate);
            } else if (currentSelection != null && matches(candidate, currentSelection)) {
                for (int candidateIndex = 0; candidateIndex < all.size(); candidateIndex++) {
                    if (CandidateKey.of(all.get(candidateIndex).result()).equals(key)) {
                        all.set(candidateIndex, candidate);
                        break;
                    }
                }
            }
        }

        all.sort(Comparator
                .comparingInt((RecipeCandidate candidate) -> candidate.result().item_stack.itemID)
                .thenComparingInt(candidate -> candidate.result().item_stack.stackSize)
                .thenComparingInt(candidate -> qualityOrder(candidate.result().quality_override)));

        if (all.size() <= MAX_CANDIDATES) {
            return all;
        }
        List<RecipeCandidate> limited = new ArrayList<>(all.subList(0, MAX_CANDIDATES));
        if (currentSelection != null && limited.stream().noneMatch(candidate -> matches(candidate, currentSelection))) {
            all.stream().filter(candidate -> matches(candidate, currentSelection)).findFirst()
                    .ifPresent(candidate -> limited.set(MAX_CANDIDATES - 1, candidate));
        }
        return limited;
    }

    public static RecipeSelection selectionOf(RecipeCandidate candidate) {
        ItemStack output = candidate.recipe().getRecipeOutput();
        return new RecipeSelection(candidate.globalIndex(), output.itemID, output.getItemSubtype(), output.stackSize);
    }

    public static boolean matches(RecipeCandidate candidate, RecipeSelection selection) {
        if (selection == null || candidate.globalIndex() != selection.globalIndex()) {
            return false;
        }
        ItemStack output = candidate.recipe().getRecipeOutput();
        return output != null
                && output.itemID == selection.outItemId()
                && output.getItemSubtype() == selection.outSubtype()
                && output.stackSize == selection.outStackSize();
    }

    private static int qualityOrder(EnumQuality quality) {
        return quality == null ? -1 : quality.ordinal();
    }

    private record CandidateKey(int itemId, int subtype, int stackSize, EnumQuality quality,
                                int[] skillsets, int difficultyBits, int consumption) {
        private static CandidateKey of(CraftingResult result) {
            ItemStack stack = result.item_stack;
            int[] skillsets = result.applicable_skillsets == null ? null : result.applicable_skillsets.clone();
            return new CandidateKey(stack.itemID, stack.getItemSubtype(), stack.stackSize,
                    result.quality_override, skillsets, Float.floatToIntBits(result.getUnmodifiedDifficulty()),
                    result.consumption);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof CandidateKey key)) return false;
            return itemId == key.itemId && subtype == key.subtype && stackSize == key.stackSize
                    && difficultyBits == key.difficultyBits && consumption == key.consumption
                    && quality == key.quality && Arrays.equals(skillsets, key.skillsets);
        }

        @Override
        public int hashCode() {
            int result = Integer.hashCode(itemId);
            result = 31 * result + Integer.hashCode(subtype);
            result = 31 * result + Integer.hashCode(stackSize);
            result = 31 * result + (quality == null ? 0 : quality.hashCode());
            result = 31 * result + Arrays.hashCode(skillsets);
            result = 31 * result + Integer.hashCode(difficultyBits);
            return 31 * result + Integer.hashCode(consumption);
        }
    }
}
