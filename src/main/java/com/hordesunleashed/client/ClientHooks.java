package com.hordesunleashed.client;

import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** Solo cliente: registra el botón "Config" del mod (lista de mods de NeoForge / Mod Menu) y recibe datos del servidor. */
public final class ClientHooks {
    private ClientHooks() {}

    public static void init(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> HordeScreen.open(parent));
        // ambiente de la raid en el cliente: niebla del color de la raid; se apaga al salir del mundo
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(ClientSky::onFog);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(ClientSky::onTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(ClientMusic::onTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(ClientMusic::onSelectMusic);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(SpawnGlow::onRender);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut e) -> ClientSky.reset());
    }

    public static void onData(CompoundTag t) {
        if (Minecraft.getInstance().screen instanceof HordeScreen s) s.onData(t);
    }
}
