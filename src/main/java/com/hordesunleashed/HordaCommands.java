package com.hordesunleashed;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** /horda iniciar | apocalipsis | detener | oleada | info  (nivel OP 2). La horda se edita desde el juego: Mods > Hordes Unleashed > Config. */
public final class HordaCommands {
    private HordaCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("horda").requires(s -> s.hasPermission(2))
                .then(Commands.literal("iniciar").executes(c -> {
                    if (HordeManager.data.active) return fail(c.getSource(), "Ya hay una horda activa.");
                    HordeManager.forceStart();
                    return ok(c.getSource(), "Horda iniciada.");
                }))
                .then(Commands.literal("apocalipsis").executes(c -> {
                    if (HordeManager.data.active) return fail(c.getSource(), "Ya hay una horda activa.");
                    return HordeManager.forceStart(true) ? ok(c.getSource(), "Apocalipsis iniciado.")
                            : fail(c.getSource(), "No hay ningún apocalipsis aplicado.");
                }))
                .then(Commands.literal("detener").executes(c -> {
                    if (!HordeManager.data.active) return fail(c.getSource(), "No hay horda activa.");
                    HordeManager.finish();
                    return ok(c.getSource(), "Horda detenida y bloques regenerados.");
                }))
                .then(Commands.literal("oleada").executes(c -> {
                    if (!HordeManager.data.active) return fail(c.getSource(), "No hay horda activa.");
                    if (!HordeManager.spawnWave(HordaConfig.C))
                        return fail(c.getSource(), "maxspawn alcanzado: no cabe otra oleada hasta que mueran mobs.");
                    return ok(c.getSource(), "Oleada lanzada.");
                }))
                .then(Commands.literal("info").executes(c -> ok(c.getSource(), HordeManager.info()))));

    }

    private static int ok(CommandSourceStack s, String msg) {
        s.sendSuccess(() -> Component.literal("[Hordes Unleashed] " + msg), true);
        return 1;
    }

    private static int fail(CommandSourceStack s, String msg) {
        s.sendFailure(Component.literal("[Hordes Unleashed] " + msg));
        return 0;
    }
}
