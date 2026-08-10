package com.github.postyizhan.polymorph.core;

import net.minecraft.CraftingResult;
import net.minecraft.IRecipe;

public record RecipeCandidate(int globalIndex, IRecipe recipe, CraftingResult result) {
}
