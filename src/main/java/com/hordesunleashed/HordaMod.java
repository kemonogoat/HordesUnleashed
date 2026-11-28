package com.hordesunleashed;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;

@Mod(HordaMod.ID)
public final class HordaMod {
    public static final String ID = "hordesunleashed";

    public HordaMod(IEventBus modBus, ModContainer container) {
        HordaConfig.load();
        SkyFx.writePack();
        modBus.addListener(SkyFx::onAddPacks);
        modBus.addListener(HordaNet::register);
        NeoForge.EVENT_BUS.register(new HordaEvents());
        // editor de la horda (Mods -> Hordes Unleashed -> Config / Mod Menu). Solo se carga en el cliente.
        if (FMLEnvironment.dist.isClient()) com.hordesunleashed.client.ClientHooks.init(container);
    }
}
