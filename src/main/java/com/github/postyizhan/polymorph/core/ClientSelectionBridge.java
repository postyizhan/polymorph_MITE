package com.github.postyizhan.polymorph.core;

/**
 * 共通侧到客户端侧的单向桥。
 *
 * <p>存在理由是侧别隔离：{@code S2CConfirmSelection.apply()} 是共通类（两端都注册包
 * reader），但收到确认包后需要同步客户端 UI 状态（清空乐观值、复位分页等）。若它直接
 * 引用 {@code ClientSelectionState}（内部持有 GuiContainer 相关类型），dedicated server
 * 上 JVM 校验 {@code S2CConfirmSelection} 时可能触发解析并抛 NoClassDefFoundError。
 *
 * <p>故：共通侧只认这个接口，实现由 {@code PolymorphClient} 在客户端初始化时注册。
 * 服务端 {@link #get()} 恒返回 null，调用方须判空。
 */
public interface ClientSelectionBridge {
    /** 用数组持有可变状态——接口字段隐式 final，无法直接放可变静态字段。 */
    ClientSelectionBridge[] HOLDER = new ClientSelectionBridge[1];

    /** 客户端侧调用，仅在 ClientModInitializer 内注册一次。 */
    static void register(ClientSelectionBridge bridge) {
        HOLDER[0] = bridge;
    }

    /** 服务端恒为 null——共通调用方必须判空，不得假定非空。 */
    static ClientSelectionBridge get() {
        return HOLDER[0];
    }

    /**
     * 服务端确认了某个选择。
     *
     * @param cleared true 表示服务端下发的是清除哨兵（recipeIndex == -1），
     *                客户端应丢弃乐观值并回到「无选择」
     */
    void onSelectionConfirmed(boolean cleared);
}
