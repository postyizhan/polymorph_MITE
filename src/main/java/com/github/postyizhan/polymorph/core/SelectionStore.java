package com.github.postyizhan.polymorph.core;

import net.minecraft.EntityPlayer;

import java.util.HashMap;
import java.util.Map;

public final class SelectionStore {
    private static final Map<String, RecipeSelection> SERVER_SELECTIONS = new HashMap<>();
    private static RecipeSelection clientSelection;

    private SelectionStore() {
    }

    public static RecipeSelection get(EntityPlayer player, boolean isRemote) {
        return isRemote ? clientSelection : SERVER_SELECTIONS.get(player.getCommandSenderName());
    }

    public static void set(EntityPlayer player, boolean isRemote, RecipeSelection selection) {
        if (isRemote) {
            clientSelection = selection;
        } else {
            SERVER_SELECTIONS.put(player.getCommandSenderName(), selection);
        }
    }

    public static void clear(EntityPlayer player, boolean isRemote) {
        if (isRemote) {
            clientSelection = null;
        } else {
            SERVER_SELECTIONS.remove(player.getCommandSenderName());
        }
    }

    public static void clearClient() {
        clientSelection = null;
    }
}
