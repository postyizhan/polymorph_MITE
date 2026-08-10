package com.github.postyizhan.polymorph;

import com.github.postyizhan.polymorph.core.ClientSelectionBridge;
import com.github.postyizhan.polymorph.core.ClientSelectionState;
import com.github.postyizhan.polymorph.core.SelectionStore;
import com.github.postyizhan.polymorph.network.PolymorphPackets;
import moddedmite.rustedironcore.api.event.Handlers;
import moddedmite.rustedironcore.api.event.listener.IConnectionListener;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.NetClientHandler;
import net.minecraft.Packet255KickDisconnect;

public class PolymorphClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // 资源域 "polymorph" 由共通入口 Polymorph.onInitialize() 注册（main 入口在客户端
        // JVM 同样执行），此处不重复注册。
        PolymorphPackets.registerClientReaders();
        // 共通侧的 S2CConfirmSelection.apply() 经此接口影响 UI，不直接引用客户端类型。
        ClientSelectionBridge.register(ClientSelectionState.get());
        // 注册必须放在客户端入口：IConnectionListener 的参数是客户端类型 NetClientHandler，
        // 放共通入口会让 dedicated server 加载时解析不到该类。四个方法均为 default，
        // 只 override 需要的那个。
        Handlers.Connection.register(new IConnectionListener() {
            @Override
            public void onClientQuit(NetClientHandler handler, Packet255KickDisconnect packet) {
                SelectionStore.clearClient();
                ClientSelectionState.get().resetForNewScreen();
            }
        });
        Polymorph.LOGGER.info("Polymorph client initialized");
    }
}
