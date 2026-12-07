package com.hordesunleashed;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/** Equipo, encantamientos y efectos de los mobs de la horda. */
public final class HordeEquip {
    private static final Set<String> WARNED = new HashSet<>();
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private HordeEquip() {}

    static void warn(String what) {
        if (WARNED.add(what)) HordaConfig.LOG.warn("[Hordes Unleashed] ID no encontrado en hordesunleashed.toml: {}", what);
    }

    public static void resetWarnings() { WARNED.clear(); }

    static void warnOnce(String what) {
        if (WARNED.add(what)) HordaConfig.LOG.warn("[Hordes Unleashed] No se pudo sacar un mob: {}", what);
    }

    /**
     * null = no definido o "*" (equipo normal), EMPTY = "" (vacío), o el ítem.
     * Acepta componentes como /give: "minecraft:bow[enchantments={levels:{'minecraft:power':2}}]".
     */
    @Nullable
    public static ItemStack item(net.minecraft.core.HolderLookup.Provider reg, @Nullable String id) {
        if (id == null || id.trim().equals("*")) return null;
        if (id.isBlank()) return ItemStack.EMPTY;
        try {
            var res = new net.minecraft.commands.arguments.item.ItemParser(reg)
                    .parse(new com.mojang.brigadier.StringReader(id.trim()));
            if (res.item().value() == Items.AIR) return ItemStack.EMPTY;
            return new ItemStack(res.item(), 1, res.components());
        } catch (Exception e) {
            ResourceLocation rl = ResourceLocation.tryParse(id.trim());
            Optional<Item> it = rl == null ? Optional.empty() : BuiltInRegistries.ITEM.getOptional(rl);
            if (it.isEmpty() || it.get() == Items.AIR) {
                warn("item " + id);
                return null;
            }
            return new ItemStack(it.get());
        }
    }

    /** Ítem -> texto para el toml (id + componentes modificados, formato /give). */
    public static String itemText(net.minecraft.core.HolderLookup.Provider reg, ItemStack st) {
        if (st.isEmpty()) return "";
        String id = BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
        StringBuilder b = new StringBuilder();
        var ops = reg.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        for (var en : st.getComponentsPatch().entrySet()) {
            if (en.getValue().isEmpty()) continue;
            @SuppressWarnings("unchecked")
            var type = (net.minecraft.core.component.DataComponentType<Object>) en.getKey();
            if (type.isTransient() || (Object) type == net.minecraft.core.component.DataComponents.DAMAGE) continue;
            var tag = type.codec().encodeStart(ops, en.getValue().get()).result();
            if (tag.isEmpty()) continue;
            b.append(b.length() == 0 ? "" : ",")
                    .append(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type)).append('=').append(tag.get());
        }
        return b.length() == 0 ? id : id + "[" + b + "]";
    }

    public static void equip(ServerLevel l, Mob m, HordaConfig.MobCfg c) {
        for (int k = 0; k < 4 && k < c.armadura.size(); k++) {
            ItemStack s = item(l.registryAccess(), c.armadura.get(k));
            if (s != null) m.setItemSlot(ARMOR[k], s);
        }
        ItemStack w = item(l.registryAccess(), c.arma);
        if (w != null) m.setItemSlot(EquipmentSlot.MAINHAND, w);
        ItemStack o = item(l.registryAccess(), c.izq);
        if (o != null) m.setItemSlot(EquipmentSlot.OFFHAND, o);

        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack st = m.getItemBySlot(slot);
            if (!st.isEmpty()) enchant(l, st, c);
            m.setDropChance(slot, 0f);
        }
    }

    // ---------------- equipo al azar (opción de la raid) ----------------

    private static java.util.List<Item>[] ARMOR_POOL;
    private static java.util.List<Item> WEAPON_POOL;

    @SuppressWarnings("unchecked")
    private static void pools() {
        if (WEAPON_POOL != null) return;
        ARMOR_POOL = new java.util.List[4];
        for (int k = 0; k < 4; k++) ARMOR_POOL[k] = new java.util.ArrayList<>();
        WEAPON_POOL = new java.util.ArrayList<>();
        for (Item it : BuiltInRegistries.ITEM) {
            ItemStack st = new ItemStack(it);
            if (st.getRarity() == net.minecraft.world.item.Rarity.EPIC) continue;   // nada de armas de jefe
            if (it instanceof net.minecraft.world.item.ArmorItem a) {
                for (int k = 0; k < 4; k++) if (a.getEquipmentSlot() == ARMOR[k]) ARMOR_POOL[k].add(it);
            } else if (it instanceof net.minecraft.world.item.SwordItem || it instanceof net.minecraft.world.item.AxeItem
                    || it instanceof net.minecraft.world.item.TridentItem || it instanceof net.minecraft.world.item.MaceItem) {
                WEAPON_POOL.add(it);
            }
        }
    }

    /** Elige al azar, con preferencia (70 %) por lo que añaden otros mods. */
    @Nullable
    private static Item pickPrefModded(java.util.List<Item> pool, RandomSource r) {
        if (pool.isEmpty()) return null;
        java.util.List<Item> mod = new java.util.ArrayList<>();
        for (Item it : pool) if (!BuiltInRegistries.ITEM.getKey(it).getNamespace().equals("minecraft")) mod.add(it);
        java.util.List<Item> from = !mod.isEmpty() && r.nextFloat() < 0.7f ? mod : pool;
        return from.get(r.nextInt(from.size()));
    }

    /**
     * Raid con "equipo al azar": cada pieza de armadura (40 %) y el arma cuerpo a cuerpo (45 %) se cambian por una
     * al azar de cualquier mod, y todo lo que lleva recibe encantamientos al azar (como en una mesa, nivel 5-30).
     * Los que llevan arco o ballesta lo conservan.
     */
    public static void randomGear(ServerLevel l, Mob m, RandomSource r) {
        pools();
        for (int k = 0; k < 4; k++) {
            if (r.nextFloat() >= 0.4f) continue;
            Item it = pickPrefModded(ARMOR_POOL[k], r);
            if (it != null) m.setItemSlot(ARMOR[k], new ItemStack(it));
        }
        ItemStack hand = m.getMainHandItem();
        boolean ranged = hand.getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem;
        if (!ranged && r.nextFloat() < 0.45f) {
            Item it = pickPrefModded(WEAPON_POOL, r);
            if (it != null && !(m instanceof net.minecraft.world.entity.monster.Drowned && !(it instanceof net.minecraft.world.item.TridentItem)))
                m.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(it));
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack st = m.getItemBySlot(slot);
            if (st.isEmpty()) continue;
            if (r.nextFloat() < 0.6f) {
                ItemStack en = EnchantmentHelper.enchantItem(r, st.copy(), 5 + r.nextInt(26), l.registryAccess(), Optional.empty());
                if (!en.isEmpty()) { st = en; m.setItemSlot(slot, st); }
            }
            vanish(l, st);
            m.setDropChance(slot, 0f);
        }
    }

    /** Encantamientos del bloque [[mob]] (siempre, en las piezas compatibles) + Maldicion de desaparicion siempre. */
    public static void enchant(ServerLevel l, ItemStack st, HordaConfig.MobCfg c) {
        Registry<Enchantment> reg = l.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (HordaConfig.Ench e : c.encant) {
            ResourceLocation rl = ResourceLocation.tryParse(e.id());
            Holder.Reference<Enchantment> h = rl == null ? null
                    : reg.getHolder(ResourceKey.create(Registries.ENCHANTMENT, rl)).orElse(null);
            if (h == null) { warn("encantamiento " + e.id()); continue; }
            if (!h.value().canEnchant(st)) continue;
            st.enchant(h, e.nivel() > 0 ? e.nivel() : h.value().getMaxLevel());
        }
        reg.getHolder(Enchantments.VANISHING_CURSE).ifPresent(v -> st.enchant(v, 1));
    }

    public static ItemStack vanish(ServerLevel l, ItemStack st) {
        l.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(Enchantments.VANISHING_CURSE).ifPresent(v -> st.enchant(v, 1));
        return st;
    }

    public static void effects(LivingEntity e, HordaConfig.MobCfg c) {
        for (String s : c.efectos) {
            String[] p = s.trim().split("\\s+");
            if (p.length == 0 || p[0].isBlank()) continue;
            ResourceLocation rl = ResourceLocation.tryParse(p[0]);
            Optional<Holder.Reference<MobEffect>> h = rl == null ? Optional.empty()
                    : BuiltInRegistries.MOB_EFFECT.getHolder(ResourceKey.create(Registries.MOB_EFFECT, rl));
            if (h.isEmpty()) { warn("efecto " + p[0]); continue; }
            int lvl = p.length > 1 ? Math.max(1, HordaConfig.roman(p[1])) : 1;
            e.addEffect(new MobEffectInstance(h.get(), MobEffectInstance.INFINITE_DURATION, lvl - 1, false, false));
        }
    }
}
