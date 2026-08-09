package com.github.postyizhan.polymorph.core;

import net.minecraft.EntityPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 每玩家的最近一次非空候选集快照，仅服务端写入。
 *
 * <p>存在理由是验收入口：MITEContainerCrafting.onContainerClosed 会 clearCrafting() 并把
 * craft_matrix 全部槽位 dropPlayerItem 掉，随后 setInventorySlotContents 又会触发一次
 * onCraftMatrixChanged。因此关掉界面的瞬间矩阵必然为空，而聊天框只能在无 GUI 时打开
 * —— 若命令直接读活矩阵，/polymorph conflicts 恒报「无冲突」，阶段 B 无法行为验收。
 *
 * <p>故：**候选为空时不覆盖快照**，保留最后一次非空结果。这样流程为
 * 「摆冲突材料 → 关界面 → conflicts 看列表 → select → 重新摆一次 → 观察结果槽」，
 * 并顺带验证了 PLAN.md §2.2c 的「选择持久化 + 每次重新解析」。
 */
public final class CandidateSnapshot {
    private static final Map<String, List<RecipeCandidate>> SNAPSHOTS = new HashMap<>();

    private CandidateSnapshot() {
    }

    /** 仅在候选非空时覆盖，理由见类注释。 */
    public static void record(EntityPlayer player, List<RecipeCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return;
        }
        SNAPSHOTS.put(player.getCommandSenderName(), List.copyOf(candidates));
    }

    /** 无快照时返回空列表，调用方无需判 null。 */
    public static List<RecipeCandidate> get(EntityPlayer player) {
        return SNAPSHOTS.getOrDefault(player.getCommandSenderName(), List.of());
    }

    public static void clear(EntityPlayer player) {
        SNAPSHOTS.remove(player.getCommandSenderName());
    }
}
