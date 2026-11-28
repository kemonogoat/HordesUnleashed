package com.hordesunleashed.client;

import com.hordesunleashed.HordaConfig;
import com.hordesunleashed.HordaConfig.MobCfg;
import com.hordesunleashed.HordaConfig.Stage;
import com.hordesunleashed.HordaNet;
import com.hordesunleashed.HordaStore;
import com.hordesunleashed.HordeEquip;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Editor de hordas (estilo Sodium: oscuro y transparente, sin botones vanilla). Idioma = el del jugador (en_us / es_*).
 * Pestañas:
 *  - Horda activa: izquierda = hordas individuales y orquestadas guardadas (se marca UNA y se pulsa Aplicar);
 *    derecha = creador de hordas orquestadas (tramos "horda X, de la oleada A a la B").
 *  - Editor: los mobs de una horda (la aplicada ★ o un preset).
 *  - Opciones: arriba las de cada horda (con selector), abajo las globales.
 * Al cerrar, el menú se queda como estaba (y con lo no guardado) para la próxima vez que lo abras en este mundo.
 * Lo que falta de un mod se marca con ⚠ (y el servidor lo ignora). Solo operadores (lo comprueba el servidor).
 * GUI en modo inmediato con capas de clic: 0 normal · 1 selector de entidad · 2 lista desplegable · 3 menú contextual · 4 diálogo.
 */
public final class HordeScreen extends Screen {
    private static final int BG = 0xB0101014, PANEL = 0x70000000, CARD = 0x88141418, FIELD = 0xC0000000,
            LINE = 0x40FFFFFF, HOVER = 0x30FFFFFF, TEXT = 0xFFE8E8E8, DIM = 0xFF9A9AA0, ACCENT = 0xFFE04848,
            GOOD = 0xFF5BD46B, BAD = 0xFFFF5A5A, BLUE = 0xFF7C8CFF, GREEN = 0xFF3E9E4C, ORANGE = 0xFFD08848,
            WARN = 0xFFFFC83C;
    private static final String[] TABS = {"tab.active", "tab.editor", "tab.options"};
    private static final int ACTIVE = 0, EDITOR = 1, OPTIONS = 2;
    private static final int CH = 148, ROW = 20, CELL_W = 150, CELL_H = 24, BW = 58, PROW = 13, SLOTS_H = 50;
    private static final String H = "", O = "orch";

    /** El menú se guarda al cerrarlo y se recupera al volver a abrirlo en el mismo mundo/servidor. */
    private static HordeScreen last;
    private static String lastKey;

    public static Screen open(Screen parent) {
        String key = worldKey();
        if (last != null && key.equals(lastKey)) {
            last.parent = parent;
            last.requested = false;
            last.reopened = true;
            return last;
        }
        return new HordeScreen(parent);
    }

    private static String worldKey() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return "menu";
        if (mc.getSingleplayerServer() != null) return "sp:" + mc.getSingleplayerServer().getWorldData().getLevelName();
        return mc.getConnection() == null ? "?" : "mp:" + mc.getConnection().getConnection().getRemoteAddress();
    }

    private enum State { LOADING, NO_SERVER, DENIED, READY }

    private Screen parent;
    private State state = State.LOADING;
    private HordaConfig doc;               // config principal (globales + horda aplicada)
    private String saved = "";
    private Map<String, String> presets = new LinkedHashMap<>(), orchs = new LinkedHashMap<>();
    private final Map<String, String> presetNorm = new HashMap<>();
    private final Map<String, HordaConfig> parsed = new HashMap<>();
    private boolean requested, reopened, replaceDocOnData = true;
    private String status = "";
    private int statusColor = DIM;

    // horda que se edita (Editor y opciones de horda): null = la aplicada (doc); si no, un preset (edDoc)
    private String editing, pendingEdit;
    private HordaConfig edDoc;
    // creador de orquestas (derecha de "Horda activa"): null = orquesta nueva sin guardar
    private String orchName;
    private List<Stage> draft = new ArrayList<>();
    private boolean draftMega;           // ☠ apocalipsis
    private int draftIni = 18000, draftFin = 0;
    private String draftSaved = HordaConfig.orchToml(List.of(), false, -1, -1);

    private int tab = ACTIVE, scroll, maxScroll, pscroll, pmax;
    private int cx, cy, cw, ch, invY;
    private ItemStack cursor = ItemStack.EMPTY;
    private final Map<MobCfg, Integer> effScroll = new IdentityHashMap<>();
    private final Map<MobCfg, Object[]> previews = new IdentityHashMap<>();
    private final Map<String, ItemStack> itemCache = new HashMap<>();
    private final Set<String> selH = new LinkedHashSet<>(), selO = new LinkedHashSet<>();
    private int anchorH = -1, anchorO = -1;
    private List<ResourceLocation> effectIds;
    private List<EntityType<?>> entityTypes;

    private MobCfg picker;
    private EditBox pickerSearch, renameBox, blockSearch, nameBox;
    private int pickerScroll;
    private String blockQuery = "", renaming, renamingKind = H, lastClick, blockKey;
    private List<Block> blockRes = List.of();
    private long lastClickTime;
    // lista desplegable genérica (capa 2)
    private List<String> ddItems;
    private List<Integer> ddColors;
    private IntConsumer ddPick;
    private int ddX, ddY, ddW;
    // menú contextual (capa 3)
    private boolean ctxMenu;
    private int menuX, menuY;
    private String ctxKind = H;
    // diálogo (capa 4): confirmación o pedir nombre
    private String dlgText, dlgYes, dlgNo, nameValue;
    private Runnable dlgOnYes, dlgOnNo;
    private Consumer<String> dlgName;

    private record Hit(int x, int y, int w, int h, int layer, int[] clip, Runnable left, Runnable right) {
        boolean in(double mx, double my) { return mx >= x && my >= y && mx < x + w && my < y + h; }
    }

    private record Scroller(int x, int y, int w, int h, MobCfg mob) {}

    private final List<Hit> hits = new ArrayList<>();
    private final List<Scroller> scrollers = new ArrayList<>();
    private int[] clip;
    private int layer, mouseX, mouseY;
    private List<Component> tooltip;
    private ItemStack tooltipItem = ItemStack.EMPTY;
    private String hoverDesc;
    private int descX, descY, descW;

    private HordeScreen(Screen parent) {
        super(Component.literal(tr("title")));
        this.parent = parent;
    }

    static String tr(String k, Object... a) { return fmt("hordesunleashed.gui." + k, a); }

    private static String fmt(String key, Object... a) {
        String raw = Language.getInstance().getOrDefault(key);
        if (a.length == 0) return raw;
        try { return String.format(Locale.ROOT, raw, a); } catch (Exception e) { return raw; }
    }

    private static MutableComponent trc(String k, Object... a) { return Component.literal(tr(k, a)); }

    // ======================================================================== datos

    private boolean local() { return minecraft.level == null; }

    @SuppressWarnings("ConstantConditions")
    private void request() {
        requested = true;
        replaceDocOnData = !(reopened && mainDirty());   // al volver, lo no guardado se conserva
        reopened = false;
        if (local()) { onData(HordaNet.state(true, true, "")); return; }
        if (minecraft.getConnection() == null || !minecraft.getConnection().hasChannel(HordaNet.Open.TYPE)) {
            state = State.NO_SERVER;
            return;
        }
        if (!minecraft.player.hasPermissions(2)) {
            state = State.DENIED;
            status = fmt("hordesunleashed.msg.only_ops");
            return;
        }
        if (doc == null) state = State.LOADING;
        PacketDistributor.sendToServer(new HordaNet.Open());
    }

    private void act(String action, String... kv) {
        CompoundTag a = new CompoundTag();
        a.putString("action", action);
        for (int i = 0; i + 1 < kv.length; i += 2) a.putString(kv[i], kv[i + 1]);
        if (local()) onData(HordaNet.run(a));
        else PacketDistributor.sendToServer(new HordaNet.Action(HordaNet.pack(a)));
    }

    private static String msg(CompoundTag t) {
        String k = t.getString("msg");
        if (k.isEmpty()) return "";
        List<Object> args = new ArrayList<>();
        for (Tag x : t.getList("args", Tag.TAG_STRING)) args.add(x.getAsString());
        return fmt("hordesunleashed.msg." + k, args.toArray());
    }

    private static Map<String, String> sorted(CompoundTag c) {
        Map<String, String> out = new LinkedHashMap<>();
        List<String> keys = new ArrayList<>(c.getAllKeys());
        keys.sort(String.CASE_INSENSITIVE_ORDER);
        for (String k : keys) out.put(k, c.getString(k));
        return out;
    }

    public void onData(CompoundTag t) {
        if (!t.getBoolean("allowed")) {
            state = State.DENIED;
            setStatus(msg(t), BAD);
            rebuild();
            return;
        }
        presets = sorted(t.getCompound("presets"));
        orchs = sorted(t.getCompound("orchs"));
        presetNorm.clear();
        parsed.clear();
        selH.retainAll(presets.keySet());
        selO.retainAll(orchs.keySet());
        try {
            HordaConfig server = HordaConfig.parse(t.getString("toml"));
            saved = server.toToml();
            if (replaceDocOnData || doc == null) {
                doc = server;
                if (editing == null) resetMobView();
            }
        } catch (Exception e) {
            if (doc == null) doc = HordaConfig.C.copy();
            setStatus(tr("st.server_toml_bad", e.getMessage()), BAD);
        }
        replaceDocOnData = false;
        renaming = null;
        state = State.READY;
        if (pendingEdit != null && presets.containsKey(pendingEdit)) { openEditor(pendingEdit); pendingEdit = null; }
        else if (editing != null && !presets.containsKey(editing)) openEditor(null);
        else if (editing != null && !edDirty()) openEditor(editing);
        if (orchName != null && !orchs.containsKey(orchName)) orchName = null;
        else if (orchName != null && !draftDirty()) openOrch(orchName);
        String m = msg(t);
        if (!m.isEmpty()) setStatus(m, t.getBoolean("ok") ? GOOD : BAD);
        rebuild();
    }

    private HordaConfig parsedPreset(Map<String, String> map, String name) {
        return parsed.computeIfAbsent((map == orchs ? "O/" : "H/") + name, k -> {
            try { return HordaConfig.parse(map.get(name)); } catch (Exception e) { return null; }
        });
    }

    private String norm(String preset) {
        return presetNorm.computeIfAbsent(preset, k -> {
            try { return HordaConfig.parse(presets.get(k)).toToml(); } catch (Exception e) { return ""; }
        });
    }

    // cache por fotograma de las comprobaciones de cambios sin guardar (serializar el toml es lo más caro del GUI)
    private int frame;
    private int fMain = -1, fEd = -1, fDraft = -1;
    private boolean cMain, cEd, cDraft;

    private boolean mainDirty() {
        if (fMain != frame) { fMain = frame; cMain = doc != null && !doc.toToml().equals(saved); }
        return cMain;
    }

    private boolean edDirty() {
        if (editing == null) return mainDirty();
        if (fEd != frame) { fEd = frame; cEd = edDoc != null && !edDoc.toToml().equals(norm(editing)); }
        return cEd;
    }

    private String draftToml() { return HordaConfig.orchToml(draft, draftMega, draftIni, draftMega ? -1 : draftFin); }

    private boolean draftDirty() {
        if (fDraft != frame) { fDraft = frame; cDraft = !draftToml().equals(draftSaved); }
        return cDraft;
    }

    /** Invalida la cache al cambiar algo fuera del dibujado (clics, teclas). */
    private void touch() { frame++; }

    private HordaConfig hd() { return editing == null || edDoc == null ? doc : edDoc; }

    private String loadedName() {
        String n = doc == null || doc.cargada.isBlank() ? tr("loaded.unnamed") : doc.cargada;
        return doc != null && doc.orquesta ? n + " " + tr("loaded.orch_tag") : n;
    }

    private String editingName() { return editing == null ? "★ " + (doc.cargada.isBlank() ? tr("loaded.unnamed") : doc.cargada) : editing; }

    private void setStatus(String s, int color) { status = s; statusColor = color; }

    /** "horde", "horde (2)", "horde (3)"... */
    private static String freeName(Map<String, String> in, String base) {
        if (!in.containsKey(base)) return base;
        for (int n = 2; ; n++) if (!in.containsKey(base + " (" + n + ")")) return base + " (" + n + ")";
    }

    private int dur() { return doc == null ? 6000 : doc.duracion(); }

    private int segLen(Stage st) {
        HordaConfig h = st.preset.isBlank() ? null : parsedPreset(presets, st.preset);
        int last = st.to > 0 ? st.to : (h == null ? doc.oleadasEn(dur()) : h.oleadasEn(dur()));
        return Math.max(1, last - st.from + 1);
    }

    private int orchWaves(List<Stage> et) {
        int n = 0;
        for (Stage s : et) n += segLen(s);
        return n;
    }

    private void resetMobView() {
        previews.clear();
        effScroll.clear();
    }

    private void openEditor(String name) {
        if (name == null || !presets.containsKey(name)) {
            editing = null;
            edDoc = null;
        } else {
            try {
                edDoc = HordaConfig.parse(presets.get(name));
                editing = name;
            } catch (Exception e) {
                setStatus(tr("st.preset_bad", e.getMessage()), BAD);
                return;
            }
        }
        resetMobView();
        if (tab == EDITOR) scroll = 0;
        rebuild();
    }

    private void switchEditor(String name) {
        ddItems = null;
        if (!edDirty()) { openEditor(name); return; }
        confirm(tr("confirm.unsaved", editingName()), tr("confirm.save"), tr("confirm.discard"),
                () -> { saveEditor(); pendingEdit = name; if (name == null) openEditor(null); },
                () -> { if (editing == null) doc = HordaConfig.parse(saved); openEditor(name); });
    }

    private void saveEditor() {
        if (editing == null) { replaceDocOnData = true; act("apply", "toml", doc.toToml()); }
        else act("preset_save", "kind", H, "name", editing, "toml", edDoc.toToml());
    }

    private void openOrch(String name) {
        draft = new ArrayList<>();
        draftMega = false;
        draftIni = doc == null ? 18000 : doc.inicioTick;
        draftFin = doc == null ? 0 : doc.finTick;
        orchName = null;
        if (name != null && orchs.containsKey(name)) {
            HordaConfig o = parsedPreset(orchs, name);
            if (o != null) {
                for (Stage s : o.etapas) draft.add(new Stage(s.from, s.to, s.preset));
                draftMega = o.mega;
                if (o.orqInicio >= 0) draftIni = o.orqInicio;
                if (o.orqFin >= 0) draftFin = o.orqFin;
            }
            orchName = name;
        }
        draftSaved = draftToml();
        rebuild();
    }

    private void switchOrch(String name) {
        if (!draftDirty()) { openOrch(name); return; }
        confirm(tr("confirm.unsaved", orchName == null ? tr("orch.new_name") : orchName), tr("confirm.save"), tr("confirm.discard"),
                () -> saveOrch(() -> openOrch(name)), () -> openOrch(name));
    }

    /** Guarda la orquesta del creador (si es nueva, pide el nombre). */
    private void saveOrch(Runnable after) {
        if (orchName != null) {
            act("preset_save", "kind", O, "name", orchName, "toml", draftToml());
            draftSaved = draftToml();
            if (after != null) after.run();
        } else askName(tr("name.orch"), freeName(orchs, tr("base.orch")), n -> {
            act("preset_save", "kind", O, "name", n, "toml", draftToml());
            orchName = n;
            draftSaved = draftToml();
            if (after != null) after.run();
        });
    }

    private void confirm(String text, String yes, String no, Runnable onYes, Runnable onNo) {
        dlgText = text;
        dlgYes = yes;
        dlgNo = no;
        dlgOnYes = onYes;
        dlgOnNo = onNo;
        dlgName = null;
        rebuild();
    }

    private void askName(String text, String def, Consumer<String> ok) {
        dlgText = text;
        dlgName = ok;
        nameValue = def;
        rebuild();
    }

    // ======================================================================== layout / widgets

    @Override
    protected void init() {
        if (!requested) request();
        rebuild();
    }

    private void layout() {
        cx = 8;
        cy = tab == EDITOR ? 60 : 40;
        cw = width - 16;
        invY = height - 4 - (4 * 18 + 10);
        int bottom = tab == EDITOR && !local() ? invY - 4 : height - 40;
        ch = Math.max(40, bottom - cy);
    }

    private int pw() { return Math.min(240, cw * 2 / 5); }

    private int listX() { return tab == ACTIVE ? cx + pw() + 10 : cx + (cw - listW()) / 2; }

    private int listW() { return tab == ACTIVE ? cw - pw() - 18 : Math.min(cw - 16, 640); }

    private int[] mainClip() { return tab == ACTIVE ? new int[]{cx + pw() + 6, cy, cw - pw() - 6, ch} : new int[]{cx, cy, cw, ch}; }

    private int[] leftClip() { return new int[]{cx, cy, pw(), ch - SLOTS_H - 4}; }

    private void rebuild() {
        boolean keepSearch = blockSearch != null && blockSearch.isFocused();
        clearWidgets();
        layout();
        renameBox = blockSearch = pickerSearch = nameBox = null;
        if (state != State.READY || doc == null) return;
        if (dlgText != null) {
            if (dlgName != null) {
                // misma posición que el recuadro que dibuja drawDialog (y + 22 .. y + 37)
                int w = Math.min(320, width - 40), dy = (height - 74) / 2;
                nameBox = box((width - w) / 2 + 12, dy + 25, w - 24, nameValue, s -> nameValue = s);
                nameBox.setMaxLength(48);
                setFocused(nameBox);
                nameBox.setFocused(true);
                nameBox.moveCursorToEnd(false);
                nameBox.setHighlightPos(0);
            }
            return;
        }
        if (picker != null) {
            int pw = Math.min(300, width - 40), px = (width - pw) / 2;
            pickerSearch = box(px + 6, 50, pw - 12, "", s -> pickerScroll = 0);
            setFocused(pickerSearch);
            return;
        }
        if (tab == EDITOR) {
            List<MobCfg> ms = hd().mobs;
            maxScroll = Math.max(0, rows(ms) * (CH + 8) + 4 - ch);
            scroll = clamp(scroll, maxScroll);
            int cols = cols(), w = cardW();
            for (int i = 0; i < ms.size(); i++) {
                MobCfg m = ms.get(i);
                int x = cardX(i, cols, w), y = cardY(i, cols);
                fieldIfVisible(x + 46, y + 111, w - 50, HordaConfig.enchText(m.encant), s -> {
                    m.encant.clear();
                    for (String tok : s.split(",")) if (!tok.isBlank()) m.encant.add(HordaConfig.parseEnchPublic(tok.trim()));
                });
                fieldIfVisible(x + 34, y + 129, w / 2 - 38, m.peso == null ? "" : num(m.peso), s -> {
                    try { m.peso = s.isBlank() ? null : Math.max(0, Double.parseDouble(s.trim())); } catch (NumberFormatException ignored) {}
                }).setFilter(v -> v.matches("[0-9]*\\.?[0-9]*"));
                fieldIfVisible(x + w / 2 + 26, y + 129, w / 2 - 30, num(m.evolucion), s -> {
                    try { m.evolucion = s.isBlank() || s.equals("-") ? 0 : Double.parseDouble(s.trim()); } catch (NumberFormatException ignored) {}
                }).setFilter(HordeScreen::isNumber);
            }
            return;
        }
        if (tab == ACTIVE) {
            pmax = Math.max(0, leftHeight() - (ch - SLOTS_H - 4));
            pscroll = clamp(pscroll, pmax);
            if (renaming != null) {
                int y = presetRowY(renamingKind, renaming);
                if (y >= cy + 2 && y <= cy + ch - SLOTS_H - 4 - PROW) {
                    renameBox = box(cx + 8, y + 2, pw() - 70, renaming, s -> {});
                    setFocused(renameBox);
                    renameBox.setFocused(true);
                } else renaming = null;
            }
        }
        List<El> els = elements();
        int total = els.isEmpty() ? 0 : els.get(els.size() - 1).y + els.get(els.size() - 1).h;
        maxScroll = Math.max(0, total + 8 - ch);
        scroll = clamp(scroll, maxScroll);
        int lx = listX(), lw = listW();
        for (El e : els) {
            int y = cy + e.y - scroll;
            if (y < cy || y + 16 > cy + ch) continue;
            if (e.k == EK.OPT) {
                Opt o = (Opt) e.o;
                if (o.kind == Kind.BOOL) continue;
                EditBox b = box(lx + lw - 182, y + 3, 176, o.get.get(), o.set);
                if (o.kind == Kind.NUM) b.setFilter(HordeScreen::isNumber);
            } else if (e.k == EK.STAGE) {
                Stage st = (Stage) e.o;
                int[] fx = stageFields(lx);
                EditBox a = box(fx[0] + 3, y + 3, 20, String.valueOf(st.from), s -> {
                    try { if (!s.isBlank()) st.from = Math.max(1, Integer.parseInt(s.trim())); } catch (NumberFormatException ignored) {}
                });
                a.setMaxLength(3);
                a.setFilter(v -> v.matches("[0-9]{0,3}"));
                EditBox b = box(fx[1] + 3, y + 3, 20, st.to <= 0 ? "" : String.valueOf(st.to), s -> {
                    try { st.to = s.isBlank() ? 0 : Math.max(0, Integer.parseInt(s.trim())); } catch (NumberFormatException ignored) {}
                });
                b.setMaxLength(3);
                b.setFilter(v -> v.matches("[0-9]{0,3}"));
            } else if (e.k == EK.TIMES) {
                int[] tx = timeFields(lx);
                box(tx[0] + 3, y + 3, 40, String.valueOf(draftIni), s -> {
                    try { if (!s.isBlank()) draftIni = Math.floorMod(Integer.parseInt(s.trim()), 24000); } catch (NumberFormatException ignored) {}
                }).setFilter(v -> v.matches("[0-9]{0,5}"));
                if (!draftMega) box(tx[1] + 3, y + 3, 40, String.valueOf(draftFin), s -> {
                    try { if (!s.isBlank()) draftFin = Math.floorMod(Integer.parseInt(s.trim()), 24000); } catch (NumberFormatException ignored) {}
                }).setFilter(v -> v.matches("[0-9]{0,5}"));
            } else if (e.k == EK.SEARCH) {
                blockSearch = box(lx + 6, y + 3, Math.min(300, lw - 12), blockQuery, s -> blockQuery = s);
                if (keepSearch) { setFocused(blockSearch); blockSearch.setFocused(true); }
            }
        }
    }

    private static int clamp(int v, int max) { return Math.max(0, Math.min(v, max)); }

    private EditBox fieldIfVisible(int x, int y, int w, String value, Consumer<String> set) {
        if (y < cy || y + 14 > cy + ch) return new EditBox(font, 0, 0, 0, 0, Component.empty());
        return box(x + 3, y + 3, w - 6, value, set);
    }

    private EditBox box(int x, int y, int w, String value, Consumer<String> set) {
        EditBox b = new EditBox(font, x, y, Math.max(10, w), 10, Component.empty());
        b.setBordered(false);
        b.setMaxLength(4096);
        b.setTextColor(TEXT);
        b.setValue(value == null ? "" : value);
        b.setResponder(set);
        addRenderableWidget(b);
        return b;
    }

    private static boolean isNumber(String s) { return s.matches("-?[0-9]*\\.?[0-9]*"); }

    private static String num(double d) { return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d); }

    private int cols() { return Math.max(1, Math.min(3, cw / 208)); }

    private int cardW() { return Math.min(300, (cw - 8 - (cols() - 1) * 8) / cols()); }

    private int rows(List<MobCfg> ms) { return (ms.size() + 1 + cols() - 1) / cols(); }

    private int cardX(int i, int cols, int w) {
        int total = cols * w + (cols - 1) * 8;
        return cx + (cw - total) / 2 + (i % cols) * (w + 8);
    }

    private int cardY(int i, int cols) { return cy + 4 + (i / cols) * (CH + 8) - scroll; }

    // ======================================================================== render

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        if (minecraft.level == null) super.renderBackground(g, mx, my, pt);
        g.fill(0, 0, width, height, BG);
        frame++;
        hits.clear();
        scrollers.clear();
        tooltip = null;
        tooltipItem = ItemStack.EMPTY;
        hoverDesc = null;
        mouseX = mx;
        mouseY = my;
        layer = 0;
        clip = null;
        drawFrame(g, mx, my);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        if (state == State.READY) {
            if (hoverDesc != null && topLayer() == 0) drawDesc(g);
            if (picker != null) drawPicker(g, mx, my);
            else {
                if (tab == OPTIONS) drawBlockResults(g, mx, my);
                if (ddItems != null) drawDropdown(g, mx, my);
                if (ctxMenu) drawCtxMenu(g, mx, my);
            }
            if (dlgText != null) drawDialog(g, mx, my);
        }
        if (!cursor.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            g.renderItem(cursor, mx - 8, my - 8);
            g.pose().popPose();
        } else if (!tooltipItem.isEmpty() && topLayer() == 0) {
            g.renderTooltip(font, tooltipItem, mx, my);
        }
        if (tooltip != null && topLayer() == 0) g.renderComponentTooltip(font, tooltip, mx, my);
    }

    private void drawDesc(GuiGraphics g) {
        List<net.minecraft.util.FormattedCharSequence> ls = font.split(Component.literal(hoverDesc), descW - 14);
        int n = Math.min(3, ls.size()), h = n * 10 + 8, y = descY - h;
        g.pose().pushPose();
        g.pose().translate(0, 0, 350);
        g.fill(descX, y, descX + descW, descY, 0xF4060608);
        g.fill(descX, y, descX + descW, y + 1, BLUE);
        for (int k = 0; k < n; k++) g.drawString(font, ls.get(k), descX + 7, y + 5 + k * 10, TEXT, false);
        g.pose().popPose();
    }

    private int topLayer() {
        if (dlgText != null) return 4;
        if (picker != null) return 1;
        if (ctxMenu) return 3;
        if (ddItems != null) return 2;
        return 0;
    }

    private void drawFrame(GuiGraphics g, int mx, int my) {
        layout();
        boolean d = mainDirty() || (editing != null && edDirty()) || draftDirty();
        g.drawCenteredString(font, title.getString() + (d ? "  *" : ""), width / 2, 8, TEXT);
        g.fill(width / 2 - 90, 19, width / 2 + 90, 20, ACCENT);
        if (state != State.READY) {
            String m = switch (state) {
                case LOADING -> tr("loading");
                case NO_SERVER -> tr("no_server");
                case DENIED -> status.isEmpty() ? fmt("hordesunleashed.msg.only_ops") : status;
                default -> "";
            };
            g.drawCenteredString(font, m, width / 2, height / 2 - 10, state == State.LOADING ? DIM : BAD);
            button(g, width / 2 - 40, height / 2 + 8, 80, 14, tr("btn.close"), true, this::onClose, null);
            return;
        }
        int tw = 0;
        for (String t : TABS) tw += font.width(tr(t)) + 24;
        int tx = (width - tw - (TABS.length - 1) * 3) / 2;
        for (int i = 0; i < TABS.length; i++) {
            String lab = tr(TABS[i]);
            int w = font.width(lab) + 24;
            boolean sel = i == tab, hov = in(mx, my, tx, 23, w, 14);
            g.fill(tx, 23, tx + w, 37, sel ? 0xC0283060 : hov ? 0x80202840 : PANEL);
            g.fill(tx, 36, tx + w, 37, sel ? BLUE : 0x607C8CFF);
            g.drawCenteredString(font, lab, tx + w / 2, 26, sel ? TEXT : DIM);
            final int idx = i;
            hit(tx, 23, w, 14, () -> { tab = idx; scroll = 0; renaming = null; ddItems = null; ctxMenu = false; rebuild(); }, null);
            tx += w + 3;
        }
        if (tab == EDITOR) drawEditorBar(g, mx, my);
        if (tab == ACTIVE) {
            int[] lc = leftClip();
            g.fill(lc[0], lc[1], lc[0] + lc[2], lc[1] + lc[3], PANEL);
            g.enableScissor(lc[0], lc[1], lc[0] + lc[2], lc[1] + lc[3]);
            clip = lc;
            drawPresetPanel(g, mx, my);
            clip = null;
            g.disableScissor();
            scrollbar(g, lc, pscroll, pmax);
            drawSlots(g, mx, my);
        }
        int[] mc = mainClip();
        g.fill(mc[0], mc[1], mc[0] + mc[2], mc[1] + mc[3], PANEL);
        g.enableScissor(mc[0], mc[1], mc[0] + mc[2], mc[1] + mc[3]);
        clip = mc;
        if (tab == EDITOR) drawMobs(g, mx, my);
        else drawElements(g, mx, my);
        clip = null;
        g.disableScissor();
        scrollbar(g, mc, scroll, maxScroll);
        if (tab == ACTIVE && draftMega) {   // marco rojo: esta orquesta es un apocalipsis
            g.fill(mc[0], mc[1], mc[0] + mc[2], mc[1] + 1, ACCENT);
            g.fill(mc[0], mc[1] + mc[3] - 1, mc[0] + mc[2], mc[1] + mc[3], ACCENT);
            g.fill(mc[0], mc[1], mc[0] + 1, mc[1] + mc[3], ACCENT);
            g.fill(mc[0] + mc[2] - 1, mc[1], mc[0] + mc[2], mc[1] + mc[3], ACCENT);
        }
        if (tab == EDITOR && !local()) drawInventory(g, mx, my);
        drawFooter(g, mx, my);
    }

    private void scrollbar(GuiGraphics g, int[] r, int s, int max) {
        if (max <= 0) return;
        int bh = Math.max(16, r[3] * r[3] / (r[3] + max));
        int by = r[1] + (int) ((r[3] - bh) * (s / (double) max));
        g.fill(r[0] + r[2] - 3, by, r[0] + r[2] - 1, by + bh, 0x90FFFFFF);
    }

    // ---------------------------------------------------------------- lista desplegable genérica

    private void dropdown(int x, int y, int w, List<String> items, List<Integer> colors, IntConsumer pick) {
        ddX = x;
        ddY = y;
        ddW = w;
        ddItems = items;
        ddColors = colors;
        ddPick = pick;
    }

    private void drawDropdown(GuiGraphics g, int mx, int my) {
        layer = 2;
        int rowsMax = Math.max(3, (height - ddY - 8) / 13);
        int n = Math.min(ddItems.size(), rowsMax), h = n * 13 + 4;
        int x = Math.min(ddX, width - ddW - 4), y = ddY;
        g.pose().pushPose();
        g.pose().translate(0, 0, 450);
        g.fill(x, y, x + ddW, y + h, 0xF4141418);
        g.fill(x, y, x + ddW, y + 1, BLUE);
        for (int i = 0; i < n; i++) {
            int ry = y + 2 + i * 13;
            if (in(mx, my, x, ry, ddW, 13)) g.fill(x, ry, x + ddW, ry + 13, HOVER);
            g.drawString(font, font.plainSubstrByWidth(ddItems.get(i), ddW - 12), x + 6, ry + 3, ddColors.get(i), false);
            final int idx = i;
            hit(x, ry, ddW, 13, () -> { IntConsumer p = ddPick; ddItems = null; p.accept(idx); }, null);
        }
        g.pose().popPose();
        layer = 0;
    }

    /** Selector de la horda que se edita (Editor y opciones de horda). */
    private void hordeSelector(GuiGraphics g, int mx, int my, int x, int y, int w) {
        button(g, x, y, w, 14, editingName() + "  ▼", true, () -> {
            List<String> items = new ArrayList<>();
            List<Integer> cols = new ArrayList<>();
            List<String> keys = new ArrayList<>();
            items.add("★ " + (doc.cargada.isBlank() ? tr("loaded.unnamed") : doc.cargada) + "  " + tr("editor.loaded_tag"));
            cols.add(editing == null ? BLUE : GOOD);
            keys.add(null);
            for (String n : presets.keySet()) { items.add(n); cols.add(n.equals(editing) ? BLUE : TEXT); keys.add(n); }
            dropdown(x, y + 15, Math.max(w, 160), items, cols, i -> {
                switchEditor(keys.get(i));
            });
        }, null);
    }

    private void newHorde() {
        askName(tr("name.horde"), freeName(presets, tr("base.horde")), n -> {
            HordaConfig c = doc.copy();
            c.mobs.clear();
            MobCfg z = new MobCfg();
            z.entidad = "minecraft:zombie";
            z.peso = 10.0;
            c.mobs.add(z);
            c.etapas.clear();
            c.orquesta = false;
            pendingEdit = n;
            act("preset_save", "kind", H, "name", n, "toml", c.toToml());
        });
    }

    private void drawEditorBar(GuiGraphics g, int mx, int my) {
        int y = 42, x = cx;
        g.drawString(font, tr("editor.editing"), x + 2, y + 3, DIM, false);
        int lx = x + 6 + font.width(tr("editor.editing"));
        int sw = Math.min(200, cw / 3);
        hordeSelector(g, mx, my, lx, y, sw);
        saveHordeButtons(g, mx, my, lx + sw + 6, y);
    }

    /** Nueva · Guardar · Guardar como... (igual que en el creador de orquestas). */
    private void saveHordeButtons(GuiGraphics g, int mx, int my, int bx, int y) {
        button(g, bx, y, 60, 14, tr("orch.new"), true, this::newHorde, null);
        bx += 64;
        boolean ed = edDirty();
        button(g, bx, y, 64, 14, tr("editor.save"), ed, this::saveEditor, null);
        if (ed) g.fill(bx, y + 13, bx + 64, y + 14, ACCENT);
        button(g, bx + 68, y, 110, 14, tr("editor.save_new"), true, () ->
                askName(tr("name.horde"), freeName(presets, editing == null ? tr("base.horde") : editing), n -> {
                    pendingEdit = n;
                    act("preset_save", "kind", H, "name", n, "toml", hd().toToml());
                }), null);
        if (editing != null) g.drawString(font, tr("editor.not_loaded"), bx + 184, y + 3, DIM, false);
    }

    // ---------------------------------------------------------------- Editor (tarjetas)

    private void drawMobs(GuiGraphics g, int mx, int my) {
        List<MobCfg> ms = hd().mobs;
        int cols = cols(), w = cardW();
        for (int i = 0; i <= ms.size(); i++) {
            int x = cardX(i, cols, w), y = cardY(i, cols);
            if (y + CH < cy || y > cy + ch) continue;
            if (i == ms.size()) drawAddCard(g, mx, my, x, y, w, ms);
            else drawCard(g, mx, my, ms, ms.get(i), i, x, y, w);
        }
    }

    private void drawAddCard(GuiGraphics g, int mx, int my, int x, int y, int w, List<MobCfg> ms) {
        boolean hov = hovered(mx, my, x, y, w, CH);
        g.fill(x, y, x + w, y + CH, hov ? 0x50143018 : 0x30000000);
        int c = hov ? GOOD : GREEN, mxc = x + w / 2, myc = y + CH / 2;
        g.fill(mxc - 14, myc - 3, mxc + 14, myc + 3, c);
        g.fill(mxc - 3, myc - 14, mxc + 3, myc + 14, c);
        g.drawCenteredString(font, tr("add_mob"), mxc, myc + 20, hov ? TEXT : DIM);
        hit(x, y, w, CH, () -> {
            MobCfg m = new MobCfg();
            m.entidad = "minecraft:zombie";
            m.peso = 10.0;
            ms.add(m);
            scroll = Integer.MAX_VALUE;
            rebuild();
        }, null);
    }

    private void drawCard(GuiGraphics g, int mx, int my, List<MobCfg> ms, MobCfg m, int idx, int x, int y, int w) {
        g.fill(x, y, x + w, y + CH, CARD);
        g.fill(x, y, x + w, y + 1, GREEN);
        boolean known = EntityType.byString(m.entidad.trim()).isPresent();
        button(g, x + 4, y + 4, w - 40, 12, (known ? "" : "     ") + entityName(m.entidad), true, () -> { picker = m; pickerScroll = 0; rebuild(); }, null);
        if (!known) {
            drawWarn(g, x + 8, y + 6);
            tip(mx, my, x + 4, y + 4, w - 40, 12, List.of(trc("missing.mod", ns(m.entidad)).withColor(WARN), trc("missing.ignored").withColor(DIM)));
        } else tip(mx, my, x + 4, y + 4, w - 40, 12, List.of(trc("entity.change")));
        button(g, x + w - 34, y + 4, 14, 12, "⧉", true, () -> {
            ms.add(idx + 1, HordaConfig.parse("[mob]\n" + mobToml(m)).mobs.get(0));
            rebuild();
        }, null);
        tip(mx, my, x + w - 34, y + 4, 14, 12, List.of(trc("dup")));
        redButton(g, x + w - 18, y + 4, 14, 12, () -> { ms.remove(m); rebuild(); });
        tip(mx, my, x + w - 18, y + 4, 14, 12, List.of(trc("remove").withColor(BAD)));

        g.fill(x + 4, y + 20, x + 44, y + 108, 0x50000000);
        LivingEntity e = preview(m);
        if (e != null) {
            float h = Math.max(0.5f, e.getBbHeight()), wd = Math.max(0.5f, e.getBbWidth());
            int scale = (int) Math.max(6, Math.min(32, Math.min(76 / h, 34 / wd)));
            try {
                InventoryScreen.renderEntityInInventoryFollowsMouse(g, x + 4, y + 20, x + 44, y + 108, scale, 0.0625f, mx, my, e);
            } catch (Exception ignored) {}
        } else if (!known) {
            drawWarn(g, x + 20, y + 58);
        } else {
            g.drawCenteredString(font, local() ? tr("no_world1") : "?", x + 24, y + 54, DIM);
            if (local()) g.drawCenteredString(font, tr("no_world2"), x + 24, y + 64, DIM);
        }
        ResourceLocation[] icons = {InventoryMenu.EMPTY_ARMOR_SLOT_HELMET, InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE,
                InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS, InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS};
        String[] names = {"slot.head", "slot.chest", "slot.legs", "slot.feet"};
        while (m.armadura.size() < 4) m.armadura.add("*");
        for (int k = 0; k < 4; k++) {
            final int kk = k;
            slot(g, mx, my, x + 48, y + 20 + k * 18, m.armadura.get(k), icons[k], names[k], true, v -> m.armadura.set(kk, v));
        }
        slot(g, mx, my, x + 68, y + 38, m.arma, null, "slot.main", false, v -> m.arma = v);
        slot(g, mx, my, x + 68, y + 56, m.izq, InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD, "slot.off", false, v -> m.izq = v);
        drawEffects(g, mx, my, m, x + 90, y + 20, w - 94, 88);

        g.drawString(font, tr("ench"), x + 4, y + 114, DIM, false);
        field(g, x + 46, y + 111, w - 50);
        List<String> missingEnch = new ArrayList<>();
        for (HordaConfig.Ench en : m.encant) {
            ResourceLocation rl = ResourceLocation.tryParse(en.id());
            if (rl != null && !rl.getNamespace().equals("minecraft") && !ModList.get().isLoaded(rl.getNamespace())) missingEnch.add(rl.getNamespace());
        }
        if (!missingEnch.isEmpty()) {
            drawWarn(g, x + w - 14, y + 114);
            tip(mx, my, x + w - 16, y + 111, 12, 14, List.of(trc("missing.mod", String.join(", ", missingEnch)).withColor(WARN), trc("missing.ignored").withColor(DIM)));
        }
        tip(mx, my, x + 4, y + 111, w - 20, 14, List.of(trc("ench.tip1"), trc("ench.tip2").withColor(DIM)));
        g.drawString(font, tr("weight"), x + 4, y + 132, 0xFF7FDC8A, false);
        field(g, x + 34, y + 129, w / 2 - 38);
        tip(mx, my, x + 4, y + 129, w / 2 - 8, 14, List.of(trc("weight.tip1"), trc("weight.tip2").withColor(DIM)));
        g.drawString(font, tr("evo"), x + w / 2 + 4, y + 132, 0xFF7FDC8A, false);
        field(g, x + w / 2 + 26, y + 129, w / 2 - 30);
        tip(mx, my, x + w / 2 + 4, y + 129, w / 2 - 8, 14, List.of(trc("evo.tip1"), trc("evo.tip2").withColor(DIM)));
    }

    private static String ns(String id) {
        int k = id.indexOf(':');
        return k > 0 ? id.substring(0, k).trim() : "minecraft";
    }

    private void slot(GuiGraphics g, int mx, int my, int x, int y, String v, ResourceLocation icon, String label,
                      boolean armor, Consumer<String> set) {
        boolean hov = hovered(mx, my, x, y, 18, 18);
        g.fill(x, y, x + 18, y + 18, 0xFF2A2A30);
        g.fill(x + 1, y + 1, x + 17, y + 17, hov ? 0xFF4A4A55 : 0xFF17171B);
        boolean def = v == null || v.trim().equals("*");
        boolean empty = !def && v.isBlank();
        ItemStack st = def || empty ? ItemStack.EMPTY : item(v);
        boolean missing = !def && !empty && st.isEmpty() && minecraft.level != null;
        if (!st.isEmpty()) g.renderItem(st, x + 1, y + 1);
        else if (missing) drawWarn(g, x + 4, y + 5);
        else if (empty) g.drawCenteredString(font, "∅", x + 9, y + 5, BAD);
        else if (icon != null) {
            TextureAtlasSprite sp = minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(icon);
            g.setColor(1f, 1f, 1f, 0.45f);
            g.blit(x + 1, y + 1, 0, 16, 16, sp);
            g.setColor(1f, 1f, 1f, 1f);
        } else g.drawCenteredString(font, "·", x + 9, y + 5, DIM);
        hit(x, y, 18, 18, () -> {
            if (!cursor.isEmpty()) set.accept(HordeEquip.itemText(reg(), cursor));
            else if (!st.isEmpty()) cursor = st.copyWithCount(1);
        }, () -> {
            if (def) set.accept("");
            else set.accept(armor ? "*" : null);
        });
        if (hov) {
            if (!st.isEmpty() && cursor.isEmpty()) tooltipItem = st;
            else if (missing) tooltip = List.of(trc("missing.mod", ns(v)).withColor(WARN), trc("missing.ignored").withColor(DIM));
            else tooltip = List.of(trc(label).append(Component.literal(": " + tr(def ? "slot.default" : "slot.empty")).withColor(DIM)), trc("slot.hint").withColor(DIM));
        }
    }

    private void drawEffects(GuiGraphics g, int mx, int my, MobCfg m, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0x50000000);
        g.fill(x, y, x + w, y + 1, ORANGE);
        scrollers.add(new Scroller(x, y, w, h, m));
        Map<String, Integer> on = effMap(m);
        List<ResourceLocation> order = new ArrayList<>();
        for (String id : on.keySet()) {   // primero lo que falta (mods no instalados) y lo activo
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl != null && (!BuiltInRegistries.MOB_EFFECT.containsKey(rl) || !effects().contains(rl))) order.add(rl);
        }
        for (ResourceLocation id : effects()) if (on.containsKey(id.toString())) order.add(id);
        for (ResourceLocation id : effects()) if (!on.containsKey(id.toString())) order.add(id);
        int rows = (h - 2) / 10;
        int sc = Math.max(0, Math.min(effScroll.getOrDefault(m, 0), Math.max(0, order.size() - rows)));
        effScroll.put(m, sc);
        for (int r = 0; r < rows && sc + r < order.size(); r++) {
            ResourceLocation id = order.get(sc + r);
            int ry = y + 2 + r * 10;
            boolean act = on.containsKey(id.toString());
            boolean missing = !BuiltInRegistries.MOB_EFFECT.containsKey(id);
            int lvl = act ? on.get(id.toString()) : 1;
            boolean hov = hovered(mx, my, x, ry, w, 10);
            if (hov) g.fill(x, ry, x + w, ry + 10, HOVER);
            if (missing) drawWarn(g, x + 1, ry + 1);
            else {
                g.fill(x + 2, ry + 1, x + 9, ry + 8, act ? ORANGE : 0xFF3A3A40);
                if (act) g.fill(x + 3, ry + 2, x + 8, ry + 7, 0xFFFFC890);
            }
            String nm = missing ? id.toString() : name(id);
            g.drawString(font, font.plainSubstrByWidth(nm, w - 30), x + 12, ry + 1, missing ? WARN : act ? TEXT : DIM, false);
            String lv = HordaConfig.toRoman(lvl);
            g.drawString(font, lv, x + w - 4 - font.width(lv), ry + 1, act ? 0xFFFFC890 : 0xFF55555C, false);
            hit(x, ry, w - 20, 10, () -> setEff(m, id.toString(), act ? 0 : lvl), null);
            hit(x + w - 20, ry, 20, 10, () -> setEff(m, id.toString(), act ? Math.min(10, lvl + 1) : 1),
                    () -> setEff(m, id.toString(), act ? Math.max(1, lvl - 1) : 0));
            if (hov) tooltip = missing
                    ? List.of(trc("missing.mod", id.getNamespace()).withColor(WARN), trc("missing.ignored").withColor(DIM))
                    : List.of(Component.literal(nm), trc("eff.hint").withColor(DIM));
        }
        if (order.size() > rows) {
            int bh = Math.max(6, h * rows / order.size()), by = y + (h - bh) * sc / Math.max(1, order.size() - rows);
            g.fill(x + w - 2, by, x + w - 1, by + bh, 0x80FFFFFF);
        }
    }

    private static Map<String, Integer> effMap(MobCfg m) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String s : m.efectos) {
            String[] p = s.trim().split("\\s+");
            if (p.length == 0 || p[0].isBlank()) continue;
            String id = p[0].contains(":") ? p[0] : "minecraft:" + p[0];
            out.put(id, p.length > 1 ? Math.max(1, HordaConfig.roman(p[1])) : 1);
        }
        return out;
    }

    private void setEff(MobCfg m, String id, int lvl) {
        Map<String, Integer> on = effMap(m);
        if (lvl <= 0) on.remove(id); else on.put(id, lvl);
        m.efectos.clear();
        for (var e : on.entrySet()) m.efectos.add(e.getKey() + " " + HordaConfig.toRoman(e.getValue()));
    }

    /** Efectos que se ofrecen: de vanilla solo los beneficiosos (para potenciar al mob); de mods, todos. */
    private List<ResourceLocation> effects() {
        if (effectIds == null) {
            effectIds = new ArrayList<>();
            for (ResourceLocation id : BuiltInRegistries.MOB_EFFECT.keySet()) {
                MobEffect e = BuiltInRegistries.MOB_EFFECT.get(id);
                if (e == null) continue;
                if (id.getNamespace().equals("minecraft") && e.getCategory() != MobEffectCategory.BENEFICIAL) continue;
                effectIds.add(id);
            }
            effectIds.sort((a, b) -> name(a).compareToIgnoreCase(name(b)));
        }
        return effectIds;
    }

    private static String name(ResourceLocation id) {
        MobEffect e = BuiltInRegistries.MOB_EFFECT.get(id);
        return e == null ? id.toString() : e.getDisplayName().getString();
    }

    private HolderLookup.Provider reg() {
        return minecraft.level != null ? minecraft.level.registryAccess() : net.minecraft.core.RegistryAccess.EMPTY;
    }

    private ItemStack item(String s) {
        if (s == null || s.isBlank() || minecraft.level == null) return ItemStack.EMPTY;
        return itemCache.computeIfAbsent(s, k -> {
            ItemStack st = HordeEquip.item(reg(), k);
            return st == null ? ItemStack.EMPTY : st;
        });
    }

    private LivingEntity preview(MobCfg m) {
        if (minecraft.level == null) return null;
        Object[] c = previews.get(m);
        if (c == null || !m.entidad.equals(c[0])) {
            LivingEntity le = null;
            try {
                var type = EntityType.byString(m.entidad.trim());
                if (type.isPresent()) {
                    Entity e = type.get().create(minecraft.level);
                    if (e instanceof LivingEntity l) le = l;
                }
            } catch (Exception ignored) {}
            c = new Object[]{m.entidad, le};
            previews.put(m, c);
        }
        LivingEntity le = (LivingEntity) c[1];
        if (le == null) return null;
        EquipmentSlot[] sl = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int k = 0; k < 4; k++) le.setItemSlot(sl[k], k < m.armadura.size() ? item(m.armadura.get(k)) : ItemStack.EMPTY);
        le.setItemSlot(EquipmentSlot.MAINHAND, item(m.arma));
        le.setItemSlot(EquipmentSlot.OFFHAND, item(m.izq));
        return le;
    }

    private String entityName(String id) {
        return EntityType.byString(id.trim()).map(et -> et.getDescription().getString()).orElse(id);
    }

    private static String mobToml(MobCfg m) {
        HordaConfig tmp = new HordaConfig();
        tmp.mobs.add(m);
        String all = tmp.toToml();
        return all.substring(all.lastIndexOf("[mob]") + 6);
    }

    private void drawInventory(GuiGraphics g, int mx, int my) {
        var p = minecraft.player;
        if (p == null) return;
        int x = width / 2 - 85, y = invY;
        g.fill(x, y, x + 170, y + 4 * 18 + 10, PANEL);
        for (int r = 0; r < 4; r++)
            for (int c = 0; c < 9; c++) {
                int idx = r < 3 ? 9 + r * 9 + c : c;
                int sx = x + 4 + c * 18, sy = y + 3 + r * 18 + (r == 3 ? 2 : 0);
                ItemStack st = p.getInventory().getItem(idx);
                boolean hov = in(mx, my, sx, sy, 18, 18) && topLayer() == 0;
                g.fill(sx, sy, sx + 18, sy + 18, 0xFF2A2A30);
                g.fill(sx + 1, sy + 1, sx + 17, sy + 17, hov ? 0xFF4A4A55 : 0xFF17171B);
                if (!st.isEmpty()) {
                    g.renderItem(st, sx + 1, sy + 1);
                    g.renderItemDecorations(font, st, sx + 1, sy + 1);
                    if (hov && cursor.isEmpty()) tooltipItem = st;
                }
                hit(sx, sy, 18, 18, () -> { if (!st.isEmpty()) cursor = st.copyWithCount(1); }, () -> cursor = ItemStack.EMPTY);
            }
    }

    // ---------------------------------------------------------------- Horda activa: listas (izquierda)

    private int leftHeight() { return 22 + Math.max(1, presets.size()) * PROW + 10 + 22 + Math.max(1, orchs.size()) * PROW + 30; }

    private int presetRowY(String kind, String name) {
        int y0 = cy + 4 - pscroll;
        if (H.equals(kind)) return y0 + 16 + new ArrayList<>(presets.keySet()).indexOf(name) * PROW;
        int oy = y0 + 16 + Math.max(1, presets.size()) * PROW + 10;
        return oy + 16 + new ArrayList<>(orchs.keySet()).indexOf(name) * PROW;
    }

    private void drawPresetPanel(GuiGraphics g, int mx, int my) {
        int x = cx + 4, w = pw() - 10, y = cy + 4 - pscroll;
        y = drawPresetList(g, mx, my, H, presets, selH, x, y, w);
        y += 10;
        y = drawPresetList(g, mx, my, O, orchs, selO, x, y, w);
        g.drawString(font, font.plainSubstrByWidth(tr("presets.hint"), w), x + 2, y + 6, 0xFF6A6A72, false);
    }

    private int drawPresetList(GuiGraphics g, int mx, int my, String kind, Map<String, String> map, Set<String> sel, int x, int y, int w) {
        g.drawString(font, tr(H.equals(kind) ? "presets.individual" : "presets.orchestrated"), x + 2, y + 2, BLUE, false);
        g.fill(x, y + 12, x + w, y + 13, 0x607C8CFF);
        y += 16;
        List<String> names = new ArrayList<>(map.keySet());
        if (names.isEmpty()) {
            g.drawString(font, font.plainSubstrByWidth(tr(H.equals(kind) ? "presets.none" : "presets.none_orch"), w - 4), x + 4, y + 2, DIM, false);
            y += PROW;
        }
        for (int i = 0; i < names.size(); i++) {
            String nm = names.get(i);
            boolean s = sel.contains(nm), hov = hovered(mx, my, x, y, w, PROW - 1);
            boolean applied = (nm.equals(doc.cargada) && (H.equals(kind) != doc.orquesta)) || (O.equals(kind) && nm.equals(doc.apocNombre));
            g.fill(x, y, x + w, y + PROW - 1, s ? 0x6028306A : hov ? HOVER : 0x30000000);
            if (s) g.fill(x, y, x + 2, y + PROW - 1, BLUE);
            HordaConfig p = parsedPreset(map, nm);
            String info = p == null ? "?" : H.equals(kind)
                    ? tr("presets.info", p.mobs.size(), p.oleadasEn(dur()))
                    : (p.mega ? "☠ " : "") + tr(p.etapas.size() == 1 ? "presets.info_orch1" : "presets.info_orch", p.etapas.size(), orchWaves(p.etapas));
            String pre = applied ? "★ " : "";
            int avail = w - 14 - font.width(info) - font.width(pre);
            if (avail < 50 && p != null) {   // panel estrecho: solo "N oleadas" a la derecha
                info = (p.mega ? "☠ " : "") + tr("presets.waves", H.equals(kind) ? p.oleadasEn(dur()) : orchWaves(p.etapas));
                avail = w - 14 - font.width(info) - font.width(pre);
            }
            if (!(nm.equals(renaming) && kind.equals(renamingKind)))
                g.drawString(font, pre + font.plainSubstrByWidth(nm, Math.max(10, avail)), x + 5, y + 2,
                        p != null && p.mega ? BAD : applied ? GOOD : TEXT, false);
            else g.fill(x + 3, y, x + w - font.width(info) - 8, y + PROW - 1, FIELD);
            g.drawString(font, info, x + w - 3 - font.width(info), y + 2, DIM, false);
            final int idx = i;
            hit(x, y, w, PROW - 1, () -> clickPreset(kind, names, idx), () -> {
                if (!sel.contains(nm)) { selH.clear(); selO.clear(); sel.add(nm); setAnchor(kind, idx); }
                ctxKind = kind;
                ctxMenu = true;
                menuX = mouseX;
                menuY = mouseY;
            });
            y += PROW;
        }
        return y;
    }

    private void setAnchor(String kind, int idx) { if (H.equals(kind)) anchorH = idx; else anchorO = idx; }

    private void clickPreset(String kind, List<String> names, int idx) {
        Set<String> sel = H.equals(kind) ? selH : selO;
        int anchor = H.equals(kind) ? anchorH : anchorO;
        String nm = names.get(idx), key = kind + "/" + nm;
        long now = Util.getMillis();
        if (!hasShiftDown() && !hasControlDown() && key.equals(lastClick) && now - lastClickTime < 350) {
            renaming = nm;
            renamingKind = kind;
            lastClick = null;
            rebuild();
            return;
        }
        lastClick = key;
        lastClickTime = now;
        if (hasShiftDown() && anchor >= 0 && anchor < names.size()) {
            if (!hasControlDown()) { selH.clear(); selO.clear(); }
            for (int k = Math.min(anchor, idx); k <= Math.max(anchor, idx); k++) sel.add(names.get(k));
        } else if (hasControlDown()) {
            (H.equals(kind) ? selO : selH).clear();
            if (!sel.remove(nm)) sel.add(nm);
            setAnchor(kind, idx);
        } else {
            selH.clear();
            selO.clear();
            sel.add(nm);
            setAnchor(kind, idx);
        }
    }

    /** Lo marcado para Aplicar: exactamente una horda (individual u orquestada). */
    private String[] applyTarget() {
        if (selH.size() == 1 && selO.isEmpty()) return new String[]{H, selH.iterator().next()};
        if (selO.size() == 1 && selH.isEmpty()) return new String[]{O, selO.iterator().next()};
        return null;
    }

    private void applySelected() {
        String[] t = applyTarget();
        if (t == null) return;
        replaceDocOnData = true;
        act("preset_apply", "kind", t[0], "name", t[1]);
    }

    private void drawCtxMenu(GuiGraphics g, int mx, int my) {
        layer = 3;
        boolean hk = H.equals(ctxKind);
        Set<String> sel = hk ? selH : selO;
        Map<String, String> map = hk ? presets : orchs;
        int n = sel.size();
        String one = n == 1 ? sel.iterator().next() : null;
        String kind = ctxKind;
        List<Object[]> items = new ArrayList<>();
        items.add(new Object[]{tr("ctx.apply"), one != null, (Runnable) this::applySelected, GOOD});
        items.add(new Object[]{tr("ctx.edit"), one != null, (Runnable) () -> {
            if (hk) { tab = EDITOR; switchEditor(one); } else switchOrch(one);
        }, TEXT});
        items.add(new Object[]{tr("ctx.rename"), one != null, (Runnable) () -> { renaming = one; renamingKind = kind; rebuild(); }, TEXT});
        items.add(new Object[]{tr("ctx.export"), one != null, (Runnable) () -> exportText(map.get(one), one), TEXT});
        if (hk) items.add(new Object[]{tr("ctx.merge", n), n >= 2, (Runnable) this::mergeSelected, TEXT});
        items.add(new Object[]{tr("ctx.delete", n), n >= 1, (Runnable) () -> {
            List<String> del = new ArrayList<>(sel);
            confirm(tr("confirm.delete", del.size()), tr("confirm.delete_yes"), tr("confirm.cancel"), () -> {
                for (String d : del) act("preset_delete", "kind", kind, "name", d);
                sel.clear();
            }, () -> {});
        }, BAD});
        int w = 0;
        for (Object[] it : items) w = Math.max(w, font.width((String) it[0]) + 16);
        int h = items.size() * 13 + 4, x = Math.min(menuX, width - w - 4), y = Math.min(menuY, height - h - 4);
        g.pose().pushPose();
        g.pose().translate(0, 0, 460);
        g.fill(x, y, x + w, y + h, 0xF0141418);
        g.fill(x, y, x + w, y + 1, BLUE);
        for (int i = 0; i < items.size(); i++) {
            Object[] it = items.get(i);
            boolean en = (Boolean) it[1];
            int ry = y + 2 + i * 13;
            if (en && in(mx, my, x, ry, w, 13)) g.fill(x, ry, x + w, ry + 13, HOVER);
            g.drawString(font, (String) it[0], x + 8, ry + 3, en ? (Integer) it[3] : 0xFF55555C, false);
            if (en) hit(x, ry, w, 13, () -> { ctxMenu = false; ((Runnable) it[2]).run(); }, null);
        }
        g.pose().popPose();
        layer = 0;
    }

    private void mergeSelected() {
        try {
            HordaConfig merged = null;
            for (String n : selH) {
                HordaConfig p = HordaConfig.parse(presets.get(n));   // copias: los originales no se tocan
                if (merged == null) merged = p; else merged.mobs.addAll(p.mobs);
            }
            HordaConfig m = merged;
            askName(tr("name.horde"), freeName(presets, tr("base.fusion")), n -> act("preset_save", "kind", H, "name", n, "toml", m.toToml()));
        } catch (Exception e) { setStatus(tr("st.merge_bad", e.getMessage()), BAD); }
    }

    // ---------------------------------------------------------------- opciones / creador de orquestas

    private enum Kind { BOOL, NUM, TEXT, COLOR }

    private record Opt(String id, Kind kind, Supplier<String> get, Consumer<String> set) {}

    private enum EK { HEAD, SUB, NOTE, OPT, GRID, SEARCH, OBAR, TIMES, STAGE, ADD_STAGE, OTOTAL, HBAR, GSAVE, APOC }

    private record El(EK k, int y, int h, Object o) {}

    private static Opt b(String id, Supplier<Boolean> g, Consumer<Boolean> s) {
        return new Opt(id, Kind.BOOL, () -> String.valueOf(g.get()), v -> s.accept(Boolean.parseBoolean(v)));
    }

    private static Opt n(String id, Supplier<Number> g, Consumer<Double> s) {
        return new Opt(id, Kind.NUM, () -> num(g.get().doubleValue()), v -> {
            try { if (!v.isBlank() && !v.equals("-")) s.accept(Double.parseDouble(v)); } catch (NumberFormatException ignored) {}
        });
    }

    private static Opt t(String id, Supplier<String> g, Consumer<String> s) { return new Opt(id, Kind.TEXT, g, s); }

    private static Opt col(String id, Supplier<Integer> g, Consumer<Integer> s) {
        return new Opt(id, Kind.COLOR, () -> String.format(Locale.ROOT, "#%06X", g.get() & 0xFFFFFF), v -> {
            try { s.accept(Integer.parseInt(v.trim().replace("#", ""), 16) & 0xFFFFFF); } catch (NumberFormatException ignored) {}
        });
    }

    private static Opt lst(String id, Supplier<java.util.Collection<String>> g, Consumer<List<String>> s) {
        return new Opt(id, Kind.TEXT, () -> String.join(", ", g.get()), v -> {
            List<String> out = new ArrayList<>();
            for (String x : v.split(",")) if (!x.isBlank()) out.add(x.trim());
            s.accept(out);
        });
    }

    private List<El> elements() {
        HordaConfig c = doc, h = hd();
        List<El> out = new ArrayList<>();
        int[] y = {4};
        Consumer<Opt> opt = o -> { out.add(new El(EK.OPT, y[0], ROW, o)); y[0] += ROW; };
        Consumer<String> head = k -> { int gap = y[0] > 4 ? 10 : 0; out.add(new El(EK.HEAD, y[0] + gap, 18, k)); y[0] += 18 + gap; };
        Consumer<String> sub = k -> { out.add(new El(EK.SUB, y[0] + 2, 14, k)); y[0] += 16; };
        if (tab == ACTIVE) {
            out.add(new El(EK.OBAR, y[0], ROW + 2, null));
            y[0] += ROW + 6;
            out.add(new El(EK.TIMES, y[0], ROW, null));
            y[0] += ROW + 4;
            for (Stage st : draft) { out.add(new El(EK.STAGE, y[0], ROW, st)); y[0] += ROW; }
            out.add(new El(EK.ADD_STAGE, y[0], ROW, null));
            y[0] += ROW + 2;
            out.add(new El(EK.OTOTAL, y[0], 14, null));
            y[0] += 14;
        } else if (tab == OPTIONS) {
            head.accept("sec.per_horde");
            out.add(new El(EK.HBAR, y[0], ROW, null));
            y[0] += ROW + 2;
            sub.accept("sec.waves");
            opt.accept(n("intervalo", () -> h.intervalo, v -> h.intervalo = Math.max(20, v.intValue())));
            opt.accept(n("mobs_inicio", () -> h.mobsInicio, v -> h.mobsInicio = Math.max(0, v.intValue())));
            opt.accept(n("mobs_final", () -> h.mobsFinal, v -> h.mobsFinal = Math.max(0, v.intValue())));
            opt.accept(n("maxspawn", () -> h.maxSpawn, v -> h.maxSpawn = Math.max(1, v.intValue())));
            opt.accept(n("descanso", () -> h.descanso, v -> h.descanso = Math.max(0, v.intValue())));
            opt.accept(n("distancia", () -> h.distancia, v -> h.distancia = Math.max(16, v)));
            opt.accept(b("romper", () -> h.romper, v -> h.romper = v));
            sub.accept("sec.notices");
            opt.accept(b("oscurecer", () -> h.oscurecer, v -> h.oscurecer = v));
            opt.accept(t("aviso", () -> h.tituloAviso, v -> h.tituloAviso = v));
            opt.accept(col("color", () -> h.colorTitulo, v -> h.colorTitulo = v));
            opt.accept(n("segundos", () -> h.avisoSegundos, v -> h.avisoSegundos = Math.max(0, v.intValue())));
            opt.accept(t("bossbar", () -> h.tituloBossbar, v -> h.tituloBossbar = v));
            opt.accept(lst("snd_inicio", () -> h.sonidoInicio, v -> h.sonidoInicio = v));
            opt.accept(t("snd_oleada", () -> h.sonidoOleada, v -> h.sonidoOleada = v));
            opt.accept(t("victoria", () -> h.tituloVictoria, v -> h.tituloVictoria = v));
            opt.accept(t("snd_victoria", () -> h.sonidoVictoria, v -> h.sonidoVictoria = v));
            opt.accept(n("volumen", () -> h.volumen, v -> h.volumen = v.floatValue()));
            head.accept("sec.global");
            out.add(new El(EK.GSAVE, y[0], ROW, null));
            y[0] += ROW + 2;
            sub.accept("sec.horde");
            opt.accept(b("on", () -> c.activar, v -> c.activar = v));
            opt.accept(n("cada", () -> c.cadaDias, v -> c.cadaDias = Math.max(1, v.intValue())));
            opt.accept(n("primer", () -> c.primerDia, v -> c.primerDia = Math.max(0, v.intValue())));
            opt.accept(n("inicio", () -> c.inicioTick, v -> c.inicioTick = Math.floorMod(v.intValue(), 24000)));
            opt.accept(n("fin", () -> c.finTick, v -> c.finTick = Math.floorMod(v.intValue(), 24000)));
            opt.accept(b("dormir", () -> c.dormir, v -> c.dormir = v));
            sub.accept("sec.apoc");
            if (apocNames().isEmpty()) { out.add(new El(EK.NOTE, y[0], 14, "apoc.none")); y[0] += 16; }
            else {
                out.add(new El(EK.APOC, y[0], ROW, null));
                y[0] += ROW;
                opt.accept(n("apoc_cada", () -> c.apocCada, v -> c.apocCada = Math.max(1, v.intValue())));
                opt.accept(n("apoc_primer", () -> c.apocPrimer, v -> c.apocPrimer = Math.max(0, v.intValue())));
            }
            sub.accept("sec.ambient");
            opt.accept(b("ambiente", () -> c.ambiente, v -> c.ambiente = v));
            opt.accept(col("cielo", () -> c.cielo, v -> c.cielo = v));
            opt.accept(col("niebla", () -> c.niebla, v -> c.niebla = v));
            opt.accept(col("agua", () -> c.agua, v -> c.agua = v));
            opt.accept(col("plantas", () -> c.plantas, v -> c.plantas = v));
            opt.accept(t("particulas", () -> c.particulas, v -> c.particulas = v));
            opt.accept(n("transicion", () -> c.transicion, v -> c.transicion = Math.max(1, v.intValue())));
            opt.accept(n("pasos", () -> c.pasos, v -> c.pasos = Math.max(1, Math.min(50, v.intValue()))));
            sub.accept("sec.blocks");
            opt.accept(n("por_tick", () -> c.bloquesPorTick, v -> c.bloquesPorTick = Math.max(1, v.intValue())));
            int gh = gridRows() * (CELL_H + 4) + 18;
            out.add(new El(EK.GRID, y[0] + 2, gh, null));
            y[0] += gh + 4;
            out.add(new El(EK.SEARCH, y[0], ROW, null));
            y[0] += ROW;
        }
        return out;
    }

    private int gridCols() { return Math.max(1, (listW() - 8) / (CELL_W + 4)); }

    private int gridRows() { return Math.max(1, (doc.irrompibles.size() + gridCols() - 1) / gridCols()); }

    private void drawElements(GuiGraphics g, int mx, int my) {
        int lx = listX(), lw = listW();
        descX = lx;
        descW = lw;
        descY = cy + ch - 2;
        for (El e : elements()) {
            int y = cy + e.y - scroll;
            if (y + e.h < cy || y > cy + ch) continue;
            switch (e.k) {
                case HEAD -> {
                    g.drawString(font, tr((String) e.o), lx + 2, y + 4, BLUE, false);
                    g.fill(lx, y + 15, lx + lw, y + 16, 0x607C8CFF);
                }
                case SUB -> g.drawString(font, tr((String) e.o), lx + 4, y + 3, 0xFFB8C0FF, false);
                case NOTE -> g.drawString(font, font.plainSubstrByWidth(tr((String) e.o), lw - 8), lx + 4, y + 1, DIM, false);
                case OPT -> drawOpt(g, mx, my, (Opt) e.o, lx, y, lw);
                case GRID -> drawGrid(g, mx, my, lx, y, lw);
                case SEARCH -> {
                    field(g, lx + 3, y + 1, Math.min(300, lw - 12) + 6);
                    if (blockQuery.isEmpty() && (blockSearch == null || !blockSearch.isFocused()))
                        g.drawString(font, tr("unbreakable.search"), lx + 6, y + 4, 0xFF66666C, false);
                }
                case HBAR -> {
                    g.drawString(font, tr("editor.editing"), lx + 4, y + 5, DIM, false);
                    int sx = lx + 8 + font.width(tr("editor.editing")), sw = Math.min(180, lw / 3);
                    hordeSelector(g, mx, my, sx, y + 2, sw);
                    saveHordeButtons(g, mx, my, sx + sw + 6, y + 2);
                }
                case GSAVE -> {
                    g.drawString(font, font.plainSubstrByWidth(tr("sec.global.note"), lw - 150), lx + 4, y + 5, DIM, false);
                    boolean dd = mainDirty();
                    button(g, lx + lw - 140, y + 2, 136, 14, tr("global.save"), dd, () -> { replaceDocOnData = true; act("apply", "toml", doc.toToml()); }, null);
                    if (dd) g.fill(lx + lw - 140, y + 15, lx + lw - 4, y + 16, ACCENT);
                }
                case OBAR -> drawOrchBar(g, mx, my, lx, y, lw);
                case TIMES -> {
                    int[] tx = timeFields(lx);
                    g.drawString(font, tr("orch.start"), lx + 4, y + 6, TEXT, false);
                    field(g, tx[0], y + 1, 46);
                    if (draftMega) g.drawString(font, tr("orch.no_end"), tx[1] - font.width(tr("orch.end")) - 4, y + 6, BAD, false);
                    else {
                        g.drawString(font, tr("orch.end"), tx[1] - font.width(tr("orch.end")) - 4, y + 6, TEXT, false);
                        field(g, tx[1], y + 1, 46);
                    }
                    tip(mx, my, lx, y, lw, ROW, List.of(trc(draftMega ? "orch.times.apoc" : "orch.times")));
                }
                case APOC -> drawApocRow(g, mx, my, lx, y, lw);
                case STAGE -> drawStage(g, mx, my, (Stage) e.o, lx, y, lw);
                case ADD_STAGE -> {
                    g.fill(lx + 13, y, lx + 15, y + 6, 0xFF505060);
                    button(g, lx + 30, y + 3, 140, 13, tr("timeline.add"), true, () -> {
                        String p = presets.isEmpty() ? "" : presets.keySet().iterator().next();
                        draft.add(new Stage(1, 0, p));
                        rebuild();
                    }, null);
                }
                case OTOTAL -> g.drawString(font, font.plainSubstrByWidth(tr("orch.total", orchWaves(draft)), lw - 34), lx + 30, y + 2, DIM, false);
            }
        }
    }

    private int[] timeFields(int lx) {
        int a = lx + 8 + font.width(tr("orch.start"));
        int b = a + 60 + Math.max(font.width(tr("orch.end")), font.width(tr("orch.no_end"))) + 4;
        return new int[]{a, b};
    }

    /** Orquestas marcadas como apocalipsis. */
    private List<String> apocNames() {
        List<String> out = new ArrayList<>();
        for (String n : orchs.keySet()) {
            HordaConfig o = parsedPreset(orchs, n);
            if (o != null && o.mega) out.add(n);
        }
        return out;
    }

    private void drawApocRow(GuiGraphics g, int mx, int my, int lx, int y, int lw) {
        g.drawString(font, tr("apoc.pick"), lx + 8, y + 5, TEXT, false);
        String cur = doc.apocNombre.isBlank() ? tr("slot.none") : doc.apocNombre;
        int bx = lx + lw - 182;
        button(g, bx, y + 2, 176, 14, "☠ " + cur + "  ▼", true, () -> {
            List<String> names = apocNames(), items = new ArrayList<>();
            List<Integer> cols = new ArrayList<>();
            items.add(tr("slot.none"));
            cols.add(DIM);
            for (String n : names) { items.add("☠ " + n); cols.add(n.equals(doc.apocNombre) ? BAD : TEXT); }
            dropdown(bx, y + 17, 176, items, cols, i -> doc.apocNombre = i == 0 ? "" : names.get(i - 1));
        }, null);
    }

    /** Los dos espacios fijos de abajo a la izquierda: horda activa y apocalipsis activo. */
    private void drawSlots(GuiGraphics g, int mx, int my) {
        int x = cx, w = pw(), y = cy + ch - SLOTS_H;
        g.fill(x, y, x + w, y + SLOTS_H, PANEL);
        // horda activa
        int by = y + 3;
        g.fill(x + 4, by, x + w - 4, by + 21, 0x50000000);
        g.fill(x + 4, by, x + 6, by + 21, GREEN);
        g.drawString(font, tr("slot.active"), x + 10, by + 2, DIM, false);
        String every = tr("slot.every", doc.cadaDias);
        g.drawString(font, every, x + w - 8 - font.width(every), by + 2, DIM, false);
        g.drawString(font, font.plainSubstrByWidth(loadedName(), w - 20), x + 10, by + 11, GOOD, false);
        // apocalipsis
        by += 24;
        boolean has = !doc.apocNombre.isBlank();
        g.fill(x + 4, by, x + w - 4, by + 21, has ? 0x50300000 : 0x50000000);
        g.fill(x + 4, by, x + 6, by + 21, has ? ACCENT : 0xFF503030);
        g.drawString(font, "☠ " + tr("slot.apoc"), x + 10, by + 2, has ? BAD : DIM, false);
        if (has) {
            String ev = tr("slot.every", doc.apocCada);
            g.drawString(font, ev, x + w - 24 - font.width(ev), by + 2, DIM, false);
            g.drawString(font, font.plainSubstrByWidth(doc.apocNombre, w - 30), x + 10, by + 11, TEXT, false);
            redButton(g, x + w - 19, by + 3, 13, 13, () -> { doc.apocNombre = ""; replaceDocOnData = true; act("apply", "toml", doc.toToml()); });
            tip(mx, my, x + w - 19, by + 3, 13, 13, List.of(trc("slot.apoc_clear")));
        } else g.drawString(font, font.plainSubstrByWidth(tr(apocNames().isEmpty() ? "slot.apoc_none" : "slot.none"), w - 20), x + 10, by + 11, DIM, false);
    }

    /** Cabecera del creador de orquestas: nombre + Nueva + Guardar + Guardar como. */
    private void drawOrchBar(GuiGraphics g, int mx, int my, int lx, int y, int lw) {
        int bx = lx + lw - 3 * 86, sk = bx - 20;
        // ☠ megahorda: no termina al amanecer, sigue hasta acabar todas las hordas de la orquesta
        boolean skHov = hovered(mx, my, sk, y + 2, 16, 14);
        g.fill(sk, y + 2, sk + 16, y + 16, draftMega ? (skHov ? 0xF0D04040 : 0xE0A02828) : (skHov ? 0xC0303848 : 0xA0202028));
        g.drawCenteredString(font, "☠", sk + 8, y + 5, draftMega ? 0xFFFFFFFF : 0xFF77777C);
        tip(mx, my, sk, y + 2, 16, 14, List.of(trc(draftMega ? "mega.on" : "mega.off").withColor(draftMega ? BAD : TEXT), trc("mega.tip").withColor(DIM)));
        hit(sk, y + 2, 16, 14, () -> { draftMega = !draftMega; rebuild(); }, null);
        bx = sk + 20;
        String nm = orchName == null ? tr("orch.new_name") : orchName;
        String star = draftDirty() ? "  *" : "";
        g.drawString(font, font.plainSubstrByWidth(nm, Math.max(20, sk - lx - 10 - font.width(star))) + star, lx + 2, y + 5,
                orchName == null ? DIM : BLUE, false);
        button(g, bx, y + 2, 82, 14, tr("orch.new"), true, () -> switchOrch(null), null);
        boolean dd = draftDirty();
        button(g, bx + 86, y + 2, 82, 14, tr("orch.save"), !draft.isEmpty() && (dd || orchName == null), () -> saveOrch(null), null);
        if (dd && !draft.isEmpty()) g.fill(bx + 86, y + 15, bx + 168, y + 16, ACCENT);
        button(g, bx + 172, y + 2, 82, 14, tr("orch.save_as"), !draft.isEmpty(), () ->
                askName(tr("name.orch"), freeName(orchs, orchName == null ? tr("base.orch") : orchName), n -> {
                    act("preset_save", "kind", O, "name", n, "toml", draftToml());
                    orchName = n;
                    draftSaved = draftToml();
                }), null);
        g.fill(lx, y + 20, lx + lw, y + 21, 0x607C8CFF);
    }

    private void drawOpt(GuiGraphics g, int mx, int my, Opt o, int lx, int y, int lw) {
        boolean hov = hovered(mx, my, lx, y, lw, ROW - 2);
        g.fill(lx, y, lx + lw, y + ROW - 2, hov ? 0x40283060 : 0x30000000);
        g.drawString(font, tr("opt." + o.id + ".l"), lx + 8, y + 5, TEXT, false);
        if (o.kind == Kind.BOOL) {
            boolean v = Boolean.parseBoolean(o.get.get());
            int bx = lx + lw - 182;
            g.fill(bx, y + 2, bx + 176, y + 16, FIELD);
            g.fill(v ? bx + 88 : bx, y + 2, v ? bx + 176 : bx + 88, y + 16, v ? 0xA02E8B3E : 0xA08B2E2E);
            g.drawCenteredString(font, tr("false"), bx + 44, y + 5, v ? DIM : TEXT);
            g.drawCenteredString(font, tr("true"), bx + 132, y + 5, v ? TEXT : DIM);
            hit(bx, y + 2, 176, 14, () -> o.set.accept(String.valueOf(!v)), null);
        } else {
            field(g, lx + lw - 185, y + 1, 182);
            if (o.kind == Kind.COLOR) {
                try {
                    int c = Integer.parseInt(o.get.get().replace("#", ""), 16);
                    g.fill(lx + lw - 200, y + 3, lx + lw - 189, y + 14, 0xFF000000 | c);
                } catch (NumberFormatException ignored) {}
            }
        }
        if (hov) hoverDesc = tr("opt." + o.id + ".d", hd().oleadasEn(dur()));
    }

    private void drawGrid(GuiGraphics g, int mx, int my, int lx, int y, int lw) {
        g.drawString(font, tr("opt.irrompibles.l") + "  (" + doc.irrompibles.size() + ")", lx + 8, y + 2, TEXT, false);
        if (doc.irrompibles.isEmpty()) g.drawString(font, tr("unbreakable.empty"), lx + 8, y + 18, DIM, false);
        int cols = gridCols(), i = 0;
        for (String id : new ArrayList<>(doc.irrompibles)) {
            int x = lx + 4 + (i % cols) * (CELL_W + 4), cy0 = y + 14 + (i / cols) * (CELL_H + 4);
            i++;
            boolean hov = hovered(mx, my, x, cy0, CELL_W, CELL_H);
            g.fill(x, cy0, x + CELL_W, cy0 + CELL_H, hov ? 0x60283060 : 0x50000000);
            ResourceLocation rl = ResourceLocation.tryParse(id);
            Block bl = rl == null ? null : BuiltInRegistries.BLOCK.getOptional(rl).orElse(null);
            if (bl != null) {
                ItemStack ic = new ItemStack(bl.asItem());
                if (ic.isEmpty() || ic.is(Items.AIR)) ic = new ItemStack(Items.BARRIER);
                g.renderItem(ic, x + 4, cy0 + 4);
                g.drawString(font, font.plainSubstrByWidth(bl.getName().getString(), CELL_W - 40), x + 24, cy0 + 3, TEXT, false);
                g.drawString(font, font.plainSubstrByWidth(modName(rl.getNamespace()), CELL_W - 40), x + 24, cy0 + 13, DIM, false);
            } else {
                drawWarn(g, x + 7, cy0 + 8);
                g.drawString(font, font.plainSubstrByWidth(id, CELL_W - 40), x + 24, cy0 + 3, WARN, false);
                g.drawString(font, font.plainSubstrByWidth(tr("missing.mod", rl == null ? "?" : rl.getNamespace()), CELL_W - 40), x + 24, cy0 + 13, DIM, false);
            }
            redButton(g, x + CELL_W - 15, cy0 + 2, 13, 11, () -> { doc.irrompibles.remove(id); rebuild(); });
            if (hov) tooltip = List.of(Component.literal(id).withColor(DIM), trc("unbreakable.remove"));
        }
    }

    private static String modName(String ns) {
        return ModList.get().getModContainerById(ns).map(c -> c.getModInfo().getDisplayName()).orElse(ns);
    }

    private void drawBlockResults(GuiGraphics g, int mx, int my) {
        if (blockSearch == null || blockQuery.isBlank()) return;
        layer = 2;
        String q = blockQuery.toLowerCase(Locale.ROOT).trim();
        String key = q + "|" + doc.irrompibles.size();
        if (!key.equals(blockKey)) {   // recorrer todos los bloques solo cuando cambia la búsqueda
            blockKey = key;
            blockRes = new ArrayList<>();
            for (Block bl : BuiltInRegistries.BLOCK) {
                String id = BuiltInRegistries.BLOCK.getKey(bl).toString();
                if (bl.defaultBlockState().isAir() || doc.irrompibles.contains(id)) continue;
                if (id.contains(q) || bl.getName().getString().toLowerCase(Locale.ROOT).contains(q)) blockRes.add(bl);
                if (blockRes.size() >= 8) break;
            }
        }
        List<Block> res = blockRes;
        int x = blockSearch.getX() - 3, y = blockSearch.getY() + 12, w = Math.max(240, blockSearch.getWidth() + 6);
        g.pose().pushPose();
        g.pose().translate(0, 0, 450);
        g.fill(x, y, x + w, y + Math.max(1, res.size()) * 18 + 4, 0xF0141418);
        if (res.isEmpty()) g.drawString(font, "—", x + 6, y + 5, DIM, false);
        for (int i = 0; i < res.size(); i++) {
            Block bl = res.get(i);
            ResourceLocation rl = BuiltInRegistries.BLOCK.getKey(bl);
            int ry = y + 2 + i * 18;
            if (in(mx, my, x, ry, w, 18)) g.fill(x, ry, x + w, ry + 18, HOVER);
            ItemStack ic = new ItemStack(bl.asItem());
            if (!ic.isEmpty()) g.renderItem(ic, x + 3, ry + 1);
            g.drawString(font, font.plainSubstrByWidth(bl.getName().getString(), w - 110), x + 23, ry + 5, TEXT, false);
            String mod = modName(rl.getNamespace());
            g.drawString(font, font.plainSubstrByWidth(mod, 80), x + w - 4 - Math.min(80, font.width(mod)), ry + 5, DIM, false);
            hit(x, ry, w, 18, () -> { doc.irrompibles.add(rl.toString()); rebuild(); }, null);
        }
        g.pose().popPose();
        layer = 0;
    }

    private void node(GuiGraphics g, int lx, int y, boolean first, boolean last) {
        g.fill(lx + 13, first ? y + 9 : y, lx + 15, last ? y + 10 : y + ROW, 0xFF505060);
        g.fill(lx + 9, y + 5, lx + 19, y + 15, first ? GREEN : BLUE);
        g.fill(lx + 11, y + 7, lx + 17, y + 13, 0xFF141418);
    }

    /** Posición de las cajas "desde" y "hasta" de un tramo. */
    private int[] stageFields(int lx) {
        int hx = lx + 28 + 132;   // tras el selector de horda
        int f1 = hx + font.width(tr("timeline.from")) + 4;
        int f2 = f1 + 30 + font.width(tr("timeline.to")) + 4;
        return new int[]{f1, f2, hx};
    }

    /** Tramo: "[horda ▼]  desde la oleada [###]  hasta la oleada [###]  (n)  ▲ ▼ ✕". */
    private void drawStage(GuiGraphics g, int mx, int my, Stage st, int lx, int y, int lw) {
        int i = draft.indexOf(st);
        node(g, lx, y, i == 0, false);
        int[] f = stageFields(lx);
        boolean missing = !st.preset.isBlank() && !presets.containsKey(st.preset);
        String lab = st.preset.isBlank() ? tr("timeline.pick") : st.preset;
        int bx = lx + 28;
        button(g, bx, y + 2, 128, 14, (missing ? "    " : "") + lab + "  ▼", true, () -> {
            List<String> items = new ArrayList<>(presets.keySet());
            List<Integer> cols = new ArrayList<>();
            for (String n : items) cols.add(n.equals(st.preset) ? BLUE : TEXT);
            if (items.isEmpty()) { items.add(tr("presets.none")); cols.add(DIM); }
            List<String> keys = new ArrayList<>(presets.keySet());
            dropdown(bx, y + 17, 160, items, cols, k -> { if (k < keys.size()) st.preset = keys.get(k); });
        }, null);
        if (missing) drawWarn(g, bx + 4, y + 5);
        g.drawString(font, tr("timeline.from"), f[2], y + 6, TEXT, false);
        field(g, f[0], y + 1, 26);
        g.drawString(font, tr("timeline.to"), f[0] + 30, y + 6, TEXT, false);
        field(g, f[1], y + 1, 26);
        if (st.to <= 0) g.drawString(font, "∞", f[1] + 4, y + 4, 0xFF66666C, false);
        String cnt = tr("timeline.count", segLen(st));
        g.drawString(font, cnt, f[1] + 30, y + 6, DIM, false);
        int ax = Math.max(f[1] + 34 + font.width(cnt), lx + lw - 48);
        button(g, ax, y + 2, 13, 14, "▲", i > 0, () -> { draft.add(i - 1, draft.remove(i)); rebuild(); }, null);
        button(g, ax + 15, y + 2, 13, 14, "▼", i < draft.size() - 1, () -> { draft.add(i + 1, draft.remove(i)); rebuild(); }, null);
        redButton(g, ax + 31, y + 2, 14, 14, () -> { draft.remove(st); rebuild(); });
        if (missing) tip(mx, my, bx, y + 2, 128, 14, List.of(trc("timeline.missing").withColor(WARN)));
    }

    private void drawDialog(GuiGraphics g, int mx, int my) {
        layer = 4;
        int w = Math.min(320, width - 40), h = dlgName != null ? 74 : 64, x = (width - w) / 2, y = (height - h) / 2;
        g.pose().pushPose();
        g.pose().translate(0, 0, 600);
        g.fill(0, 0, width, height, 0x90000000);
        g.fill(x, y, x + w, y + h, 0xF8141418);
        g.fill(x, y, x + w, y + 1, ACCENT);
        if (dlgName != null) {
            g.drawCenteredString(font, dlgText, x + w / 2, y + 8, TEXT);
            g.fill(x + 8, y + 22, x + w - 8, y + 37, FIELD);
            if (nameBox != null) nameBox.render(g, mx, my, 0);
            int bw = (w - 24) / 2, by = y + h - 20;
            String n = HordaStore.clean(nameValue);
            button(g, x + 8, by, bw, 14, tr("name.ok"), !n.isEmpty(), this::commitName, null);
            button(g, x + 16 + bw, by, bw, 14, tr("confirm.cancel"), true, () -> { dlgText = null; dlgName = null; rebuild(); }, null);
        } else {
            List<net.minecraft.util.FormattedCharSequence> ls = font.split(Component.literal(dlgText), w - 16);
            for (int k = 0; k < Math.min(2, ls.size()); k++) g.drawCenteredString(font, ls.get(k), x + w / 2, y + 8 + k * 10, TEXT);
            int bw = (w - 32) / 3, by = y + h - 20;
            button(g, x + 8, by, bw, 14, dlgYes, true, () -> { Runnable r = dlgOnYes; dlgText = null; rebuild(); r.run(); }, null);
            button(g, x + 16 + bw, by, bw, 14, dlgNo, true, () -> { Runnable r = dlgOnNo; dlgText = null; rebuild(); r.run(); }, null);
            button(g, x + 24 + 2 * bw, by, bw, 14, tr("confirm.cancel"), true, () -> { dlgText = null; rebuild(); }, null);
        }
        g.pose().popPose();
        layer = 0;
    }

    private void commitName() {
        String n = HordaStore.clean(nameValue);
        if (n.isEmpty() || dlgName == null) return;
        Consumer<String> ok = dlgName;
        dlgText = null;
        dlgName = null;
        rebuild();
        ok.accept(n);
    }

    // ---------------------------------------------------------------- pie

    private void drawFooter(GuiGraphics g, int mx, int my) {
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        List<String> tips = new ArrayList<>();
        List<Boolean> en = new ArrayList<>();
        if (tab == ACTIVE) {   // "Aplicar" solo aquí: la horda (individual u orquestada) marcada en la lista
            labels.add("btn.apply"); acts.add(this::applySelected); tips.add("btn.apply.tip"); en.add(applyTarget() != null);
        }
        labels.add("btn.export"); acts.add(() -> exportText(doc.toToml(), "horda")); tips.add("btn.export.tip"); en.add(true);
        labels.add("btn.import"); acts.add(this::importClip); tips.add("btn.import.tip"); en.add(true);
        labels.add("btn.folder"); acts.add(() -> {
            try { Files.createDirectories(HordaStore.exportDir()); Util.getPlatform().openPath(HordaStore.exportDir()); }
            catch (Exception e) { setStatus(tr("st.folder_bad"), BAD); }
        }); tips.add("btn.folder.tip"); en.add(true);
        labels.add("btn.reload"); acts.add(() -> { if (editing != null) openEditor(editing); request(); }); tips.add("btn.reload.tip"); en.add(true);
        labels.add("btn.close"); acts.add(this::onClose); tips.add(null); en.add(true);
        int x0 = width - 6 - 3 * BW - 2 * 3, y0 = height - 36;
        for (int i = 0; i < labels.size(); i++) {
            int k = labels.size() == 6 || i < 3 ? i : i + 1;   // 5 botones: 3 arriba y 2 abajo a la derecha
            int x = x0 + (k % 3) * (BW + 3), y = y0 + (k / 3) * 16;
            button(g, x, y, BW, 14, tr(labels.get(i)), en.get(i), acts.get(i), null);
            if (labels.get(i).equals("btn.apply") && en.get(i)) g.fill(x, y + 13, x + BW, y + 14, GOOD);
        }
        int maxW = (tab == EDITOR && !local() ? width / 2 - 85 : x0) - 14;
        g.drawString(font, font.plainSubstrByWidth(tr("loaded", loadedName()), maxW), 8, height - 32, GOOD, false);
        g.drawString(font, font.plainSubstrByWidth(status, maxW), 8, height - 20, statusColor, false);
    }

    private void exportText(String toml, String base) {
        minecraft.keyboardHandler.setClipboard(toml);
        try {
            Path dir = HordaStore.exportDir();
            Files.createDirectories(dir);
            String safe = HordaStore.clean(base).replace(' ', '_');
            Path f = dir.resolve((safe.isEmpty() ? "horda" : safe) + "-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".toml");
            Files.writeString(f, toml, StandardCharsets.UTF_8);
            setStatus(tr("st.exported", f.getFileName()), GOOD);
        } catch (Exception e) {
            setStatus(tr("st.exported_clip"), GOOD);
        }
    }

    private void importClip() {
        String clip = minecraft.keyboardHandler.getClipboard();
        try {
            HordaConfig c = HordaConfig.parse(clip);
            boolean orch = c.mobs.isEmpty() && clip.contains("[orquesta]") && !c.etapas.isEmpty();
            if (!orch && c.mobs.isEmpty() && !clip.contains("[horda]")) throw new IllegalArgumentException("?");
            askName(tr(orch ? "name.orch" : "name.horde"), freeName(orch ? orchs : presets, tr(orch ? "base.orch" : "base.imported")), n -> {
                act("preset_save", "kind", orch ? O : H, "name", n, "toml", orch ? HordaConfig.orchToml(c.etapas, false, -1, -1) : c.toToml());
                setStatus(tr("st.imported", n, c.mobs.size()), GOOD);
            });
        } catch (Exception e) {
            setStatus(tr("st.import_bad", e.getMessage()), BAD);
        }
    }

    // ---------------------------------------------------------------- selector de entidad

    private List<EntityType<?>> types() {
        if (entityTypes == null) {
            entityTypes = new ArrayList<>();
            for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE)
                if (t.getCategory() != MobCategory.MISC || t == EntityType.IRON_GOLEM || t == EntityType.SNOW_GOLEM) entityTypes.add(t);
            entityTypes.sort((a, b) -> a.getDescription().getString().compareToIgnoreCase(b.getDescription().getString()));
        }
        return entityTypes;
    }

    private void drawPicker(GuiGraphics g, int mx, int my) {
        layer = 1;
        g.pose().pushPose();
        g.pose().translate(0, 0, 500);
        int pw = Math.min(300, width - 40), px = (width - pw) / 2, py = 30, ph = height - 60;
        g.fill(0, 0, width, height, 0x80000000);
        g.fill(px, py, px + pw, py + ph, 0xF0141418);
        g.fill(px, py, px + pw, py + 1, ACCENT);
        g.drawString(font, tr("picker.title"), px + 6, py + 6, TEXT, false);
        g.fill(px + 4, py + 17, px + pw - 4, py + 31, FIELD);
        if (pickerSearch != null) pickerSearch.render(g, mx, my, 0);
        String q = pickerSearch == null ? "" : pickerSearch.getValue().toLowerCase(Locale.ROOT);
        List<EntityType<?>> list = new ArrayList<>();
        for (EntityType<?> t : types()) {
            String id = EntityType.getKey(t).toString();
            if (q.isEmpty() || id.contains(q) || t.getDescription().getString().toLowerCase(Locale.ROOT).contains(q)) list.add(t);
        }
        int ly = py + 36, rows = (ph - 40) / 12;
        pickerScroll = Math.max(0, Math.min(pickerScroll, Math.max(0, list.size() - rows)));
        for (int r = 0; r < rows && pickerScroll + r < list.size(); r++) {
            EntityType<?> t = list.get(pickerScroll + r);
            int y = ly + r * 12;
            String id = EntityType.getKey(t).toString();
            boolean hov = in(mx, my, px + 4, y, pw - 8, 12);
            if (hov || id.equals(picker.entidad)) g.fill(px + 4, y, px + pw - 4, y + 12, hov ? HOVER : 0x40283060);
            g.drawString(font, t.getDescription().getString(), px + 8, y + 2, TEXT, false);
            g.drawString(font, id, px + pw - 8 - font.width(id), y + 2, DIM, false);
            hit(px + 4, y, pw - 8, 12, () -> { picker.entidad = id; picker = null; rebuild(); }, null);
        }
        g.pose().popPose();
        layer = 0;
    }

    // ======================================================================== widgets inmediatos

    private void button(GuiGraphics g, int x, int y, int w, int h, String label, boolean enabled, Runnable left, Runnable right) {
        boolean hov = enabled && in(mouseX, mouseY, x, y, w, h) && inClip(mouseX, mouseY) && topLayer() == layer;
        g.fill(x, y, x + w, y + h, !enabled ? 0x40000000 : hov ? 0xC0303848 : 0xA0202028);
        g.fill(x, y + h - 1, x + w, y + h, enabled ? LINE : 0x20FFFFFF);
        g.drawCenteredString(font, font.plainSubstrByWidth(label, w - 4), x + w / 2, y + (h - 8) / 2, enabled ? TEXT : 0xFF55555C);
        if (enabled) hit(x, y, w, h, left, right);
    }

    private void redButton(GuiGraphics g, int x, int y, int w, int h, Runnable left) {
        boolean hov = in(mouseX, mouseY, x, y, w, h) && inClip(mouseX, mouseY) && topLayer() == layer;
        g.fill(x, y, x + w, y + h, hov ? 0xF0C83C3C : 0xC0962828);
        drawX(g, x + (w - 7) / 2, y + (h - 7) / 2, 0xFFFFFFFF);
        hit(x, y, w, h, left, null);
    }

    private static void drawX(GuiGraphics g, int x, int y, int color) {
        for (int i = 0; i < 6; i++) {
            g.fill(x + i, y + i, x + i + 2, y + i + 1, color);
            g.fill(x + 5 - i, y + i, x + 7 - i, y + i + 1, color);
        }
    }

    private static void drawWarn(GuiGraphics g, int x, int y) {
        for (int r = 0; r < 8; r++) g.fill(x + 4 - r / 2, y + r, x + 5 + r / 2, y + r + 1, WARN);
        g.fill(x + 4, y + 2, x + 5, y + 5, 0xFF201A00);
        g.fill(x + 4, y + 6, x + 5, y + 7, 0xFF201A00);
    }

    private void field(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 14, FIELD);
        g.fill(x, y + 13, x + w, y + 14, LINE);
    }

    private void hit(int x, int y, int w, int h, Runnable left, Runnable right) {
        hits.add(new Hit(x, y, w, h, layer, clip, left, right));
    }

    private void tip(int mx, int my, int x, int y, int w, int h, List<Component> lines) {
        if (in(mx, my, x, y, w, h) && cursor.isEmpty() && inClip(mx, my) && topLayer() == 0) tooltip = lines;
    }

    private boolean hovered(int mx, int my, int x, int y, int w, int h) {
        return in(mx, my, x, y, w, h) && inClip(mx, my) && topLayer() == 0;
    }

    private boolean inClip(double mx, double my) { return clip == null || in(mx, my, clip[0], clip[1], clip[2], clip[3]); }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    // ======================================================================== entrada

    private boolean runHits(double mx, double my, int button, int lay) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.layer != lay || !h.in(mx, my)) continue;
            if (h.clip != null && !in(mx, my, h.clip[0], h.clip[1], h.clip[2], h.clip[3])) continue;
            if (button == 0 && h.left != null) { h.left.run(); return true; }
            if (button == 1 && h.right != null) { h.right.run(); return true; }
        }
        return false;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        touch();
        int top = topLayer();
        if (top == 4) {
            if (runHits(mx, my, button, 4)) return true;
            if (nameBox != null) nameBox.mouseClicked(mx, my, button);
            return true;
        }
        if (top == 1) {
            if (runHits(mx, my, button, 1)) return true;
            if (pickerSearch != null && pickerSearch.mouseClicked(mx, my, button)) return true;
            int pw = Math.min(300, width - 40), px = (width - pw) / 2;
            if (!in(mx, my, px, 30, pw, height - 60)) { picker = null; rebuild(); }
            return true;
        }
        if (top == 3) { if (!runHits(mx, my, button, 3)) ctxMenu = false; return true; }
        if (top == 2) { if (!runHits(mx, my, button, 2)) ddItems = null; return true; }
        if (tab == OPTIONS && runHits(mx, my, button, 2)) return true;   // resultados del buscador de bloques
        if (renaming != null && renameBox != null && !renameBox.isMouseOver(mx, my)) commitRename();
        if (runHits(mx, my, button, 0)) return true;
        if (button == 1 && !cursor.isEmpty()) { cursor = ItemStack.EMPTY; return true; }
        return super.mouseClicked(mx, my, button);
    }

    private void commitRename() {
        if (renaming == null || renameBox == null) return;
        String to = HordaStore.clean(renameBox.getValue());
        String from = renaming, kind = renamingKind;
        renaming = null;
        if (!to.isEmpty() && !to.equals(from)) {
            (H.equals(kind) ? selH : selO).remove(from);
            if (H.equals(kind) && from.equals(editing)) pendingEdit = to;
            if (O.equals(kind) && from.equals(orchName)) orchName = to;
            act("preset_rename", "kind", kind, "name", from, "to", to);
        } else rebuild();
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (topLayer() == 1) { pickerScroll -= (int) Math.signum(sy) * 3; return true; }
        if (topLayer() != 0) return true;
        if (tab == ACTIVE && in(mx, my, cx, cy, pw(), ch - SLOTS_H - 4)) {
            pscroll = clamp(pscroll - (int) (sy * 14), pmax);
            rebuild();
            return true;
        }
        int[] mc = mainClip();
        for (Scroller s : scrollers)
            if (in(mx, my, s.x, s.y, s.w, s.h) && in(mx, my, mc[0], mc[1], mc[2], mc[3])) {
                effScroll.put(s.mob, Math.max(0, effScroll.getOrDefault(s.mob, 0) - (int) Math.signum(sy) * 2));
                return true;
            }
        if (in(mx, my, mc[0], mc[1], mc[2], mc[3]) && maxScroll > 0) {
            scroll = clamp(scroll - (int) (sy * 18), maxScroll);
            rebuild();
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        touch();
        boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
        if (dlgName != null && enter) { commitName(); return true; }
        if (renaming != null && enter) { commitRename(); return true; }
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (dlgText != null) { dlgText = null; dlgName = null; rebuild(); return true; }
            if (ctxMenu || ddItems != null) { ctxMenu = false; ddItems = null; return true; }
            if (renaming != null) { renaming = null; rebuild(); return true; }
            if (picker != null) { picker = null; rebuild(); return true; }
            if (!cursor.isEmpty()) { cursor = ItemStack.EMPTY; return true; }
            if (blockSearch != null && !blockQuery.isEmpty()) { blockQuery = ""; rebuild(); return true; }
        }
        return super.keyPressed(key, scan, mods);
    }

    /** Al cerrar se guarda el estado del menú (pestaña, lo que editabas, lo no guardado) para la próxima vez. */
    @Override
    public void onClose() {
        last = this;
        lastKey = worldKey();
        cursor = ItemStack.EMPTY;
        picker = null;
        ddItems = null;
        ctxMenu = false;
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
