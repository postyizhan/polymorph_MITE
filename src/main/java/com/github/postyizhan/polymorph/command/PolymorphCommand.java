package com.github.postyizhan.polymorph.command;

import com.github.postyizhan.polymorph.core.CandidateSnapshot;
import com.github.postyizhan.polymorph.core.RecipeCandidate;
import com.github.postyizhan.polymorph.core.RecipeCandidateFinder;
import com.github.postyizhan.polymorph.core.SelectionStore;
import com.github.postyizhan.polymorph.network.RecipeSelectionHandler;
import net.minecraft.ChatMessageComponent;
import net.minecraft.CommandBase;
import net.minecraft.EntityPlayer;
import net.minecraft.ICommandSender;
import net.minecraft.MITEContainerCrafting;
import net.minecraft.ServerPlayer;
import net.minecraft.World;

import java.util.List;

public final class PolymorphCommand extends CommandBase {
    @Override
    public String getCommandName() {
        return "polymorph";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/polymorph <conflicts|select> [index]";
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        ServerPlayer player = getCommandSenderAsPlayer(sender);
        if (!(player.openContainer instanceof MITEContainerCrafting container)) {
            sender.sendChatToPlayer(ChatMessageComponent.createFromText("No crafting container is open."));
            return;
        }
        if (args.length == 0 || args[0].equals("conflicts")) {
            List<RecipeCandidate> candidates = resolveCandidates(player, container);
            if (candidates.isEmpty()) {
                sender.sendChatToPlayer(ChatMessageComponent.createFromText("No matching recipes."));
                return;
            }
            for (int i = 0; i < candidates.size(); i++) {
                RecipeCandidate candidate = candidates.get(i);
                sender.sendChatToPlayer(ChatMessageComponent.createFromText(i + ": "
                        + candidate.result().item_stack + " quality=" + candidate.result().quality_override
                        + " difficulty=" + candidate.result().getUnmodifiedDifficulty()));
            }
            return;
        }
        if (args[0].equals("select") && args.length >= 2) {
            int ordinal = parseIntBounded(sender, args[1], 0, RecipeCandidateFinder.MAX_CANDIDATES - 1);
            List<RecipeCandidate> candidates = resolveCandidates(player, container);
            if (ordinal >= candidates.size()) {
                sender.sendChatToPlayer(ChatMessageComponent.createFromText("Recipe index out of range."));
                return;
            }
            RecipeCandidate candidate = candidates.get(ordinal);
            RecipeSelectionHandler.select(player, container.windowId, candidate.globalIndex(),
                    candidate.recipe().getRecipeOutput().itemID,
                    candidate.recipe().getRecipeOutput().getItemSubtype(),
                    candidate.recipe().getRecipeOutput().stackSize);
            return;
        }
        sender.sendChatToPlayer(ChatMessageComponent.createFromText(getCommandUsage(sender)));
    }

    /**
     * 活矩阵优先，为空则回落到快照。
     *
     * <p>回落是必需的，不是便利：聊天框只能在无 GUI 时打开，而
     * MITEContainerCrafting.onContainerClosed 会 clearCrafting() 并把 craft_matrix 全部槽位
     * dropPlayerItem 掉（ContainerPlayer 不 override，2x2 同此），所以能打字的时候矩阵必然是空的。
     * 只读活矩阵会让两个子命令恒为空转，阶段 B 无法行为验收。快照由 redirect 在服务端写入，
     * 详见 CandidateSnapshot。
     */
    private static List<RecipeCandidate> resolveCandidates(EntityPlayer player,
                                                           MITEContainerCrafting container) {
        List<RecipeCandidate> live = RecipeCandidateFinder.find(container, player.worldObj,
                SelectionStore.get(player, false));
        return live.isEmpty() ? CandidateSnapshot.get(player) : live;
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }
}
