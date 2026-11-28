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
    }

    public static void onData(CompoundTag t) {
        if (Minecraft.getInstance().screen instanceof HordeScreen s) s.onData(t);
    }
}
