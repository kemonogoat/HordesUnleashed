#!/usr/bin/env python3
"""Genera los lang del editor (en_us + todas las variantes es_*). Uso: python3 -I tools/lang.py
Regla: ningún texto lleva '%' salvo '%s' (Minecraft lo formatea y daría "Format error")."""
import json, os, re

G = "hordesunleashed.gui."; M = "hordesunleashed.msg."
BASE = "src/main/resources/assets/hordesunleashed/lang/"
ES = ["es_es", "es_mx", "es_ar", "es_cl", "es_uy", "es_ve", "es_ec"]

en = {
"tab.active":"Active horde","tab.global":"Global options",
"presets.individual":"Individual hordes","presets.orchestrated":"Orchestrated hordes","presets.none_orch":"None yet: build a timeline and save it.",
"presets.stages":"%s stages","presets.load.tip_orch":"Loads this timeline (and its base horde) as the active one",
"sec.global":"Global (every horde)","sec.global.note":"Apply to all hordes. Colors and transition steps need a server restart.",
"sec.per_horde":"Options of each horde","orch.save":"Save as orchestrated horde","orch.save.tip":"Saves this timeline (base + stages) in the Orchestrated hordes list",
"base.orch":"orchestra","timeline.move":"Move this horde up / down in the order",
"missing.entity":"Missing entity: %s","missing.item":"Missing item: %s","missing.effect":"Missing effect: %s","missing.mod":"Missing mod: %s",
"missing.ignored":"It is ignored when the horde runs.",
"title":"Horde configuration","tab.orch":"Orchestrator","tab.editor":"Editor","tab.misc":"Miscellaneous","tab.presets":"Presets",
"loading":"Loading the server's horde...","no_server":"This server doesn't have Hordes Unleashed installed.",
"true":"true","false":"false","add_mob":"Add mob","entity.change":"Click: choose another entity","dup":"Duplicate (same mob with other gear/effects)","remove":"Remove this mob",
"no_world1":"no","no_world2":"world",
"slot.head":"Helmet","slot.chest":"Chestplate","slot.legs":"Leggings","slot.feet":"Boots","slot.main":"Main hand","slot.off":"Off hand",
"slot.default":"Mob's normal gear","slot.empty":"Empty (nothing)","slot.hint":"Click with an item: place it · Right click: normal / empty",
"eff.hint":"Click: toggle · Click the level: raise · Right click: lower",
"ench":"Ench.","ench.tip1":"Enchantments of this mob (always, on compatible pieces)","ench.tip2":"power:II, punch:I  ·  mymod:life_steal:II  ·  no level = max","ench.tip3":"Dragged items keep their own enchantments.",
"weight":"Weight","weight.tip1":"Weight: how often it spawns compared to the others (any number 0 or more)",
"weight.tip2":"Chance = its weight / sum of all weights. 0 = never. Empty = average of the others.","weight.tip3":"E.g. zombie 30 + skeleton 10 = 3 of every 4 mobs are zombies.",
"evo":"Evo","evo.tip1":"Evolution: how much its weight changes on each wave",
"evo.tip2":"Weight on wave N = weight + evo x (N - 1), never below 0.","evo.tip3":"E.g. weight 25, evo -5: 25, 20, 15... gone from wave 6. Evo 5: 25, 30, 35...",
"evo.tip4":"Any number works (decimals and negatives). -100 = only on wave 1; 0 = always the same.",
"sec.horde":"Horde","sec.waves":"Waves","sec.blocks":"Blocks","sec.ambient":"Ambient","sec.notices":"Notices",
"unbreakable.search":"Search a block to add...","unbreakable.remove":"Click the red ✕ to remove it","unbreakable.empty":"No unbreakable blocks.",
"orch.title":"Which horde attacks on each wave","orch.single":"Single horde","orch.timeline":"Timeline",
"orch.info":"Each horde has %s waves · one every %s ticks (%s min %s s)",
"orch.single.hint":"Every wave uses the loaded horde: %s","orch.timeline.hint":"From each wave onwards, the mobs of the chosen horde are used (only its mob list).",
"timeline.base":"Wave 1: the loaded horde (%s)","timeline.from":"From wave","timeline.add":"+ Add stage",
"timeline.cycle":"Click: next horde · Right click: previous","timeline.cycle2":"Only the horde's mob list is used","timeline.missing":"That horde doesn't exist (the loaded one will be used)",
"editor.editing":"Editing:","editor.choose":"Choose which horde to edit (the loaded one or a preset)","editor.save":"Save",
"editor.save.tip_loaded":"Save the loaded horde \"%s\" (applies it right away)","editor.save.tip_preset":"Save the preset \"%s\" (it doesn't become the loaded horde)",
"editor.save_new":"Save as new","editor.save_new.tip":"Saves a copy as a new preset and opens it here","editor.not_loaded":"(preset · not loaded)",
"editor.new":"+ New horde","editor.loaded_tag":"(loaded)",
"confirm.unsaved":"\"%s\" has unsaved changes. Save them before switching?","confirm.save":"Save","confirm.discard":"Discard","confirm.cancel":"Cancel",
"confirm.delete":"Delete %s preset(s)? This can't be undone.","confirm.delete_yes":"Delete",
"presets.title":"Saved hordes","presets.none":"No presets yet. Create one from the Editor (Save as new / + New horde).",
"presets.mobs":"%s mobs","presets.load":"Load","presets.load.tip1":"Makes the selected horde the loaded one (its mobs; global options don't change)",
"presets.load.tip2":"The Editor always shows the loaded horde ★","presets.hint":"Click · Ctrl+click · Shift+click: select · Right click: options · Double click: rename",
"ctx.load":"Load as current horde","ctx.edit":"Edit in the Editor","ctx.rename":"Rename","ctx.export":"Export (clipboard + file)",
"ctx.merge":"Merge %s into a new preset","ctx.delete":"Delete (%s)",
"loaded":"Loaded horde: %s","loaded.unnamed":"current",
"base.horde":"horde","base.fusion":"fusion","base.imported":"imported",
"btn.save":"Save","btn.export":"Export","btn.import":"Import","btn.folder":"Folder","btn.reload":"Reload","btn.close":"Close",
"btn.save.tip":"Save and apply the configuration (also to the active horde)","btn.export.tip":"Copy the configuration toml to the clipboard (and save it in config/hordesunleashed_exports)",
"btn.import.tip":"Create a new preset from a horde toml in the clipboard","btn.folder.tip":"Open the exports folder","btn.reload.tip":"Discard changes and reload",
"st.exported":"Exported: copied to the clipboard and saved as %s","st.exported_clip":"Copied to the clipboard (the file couldn't be saved)",
"st.imported":"Imported as preset \"%s\" (%s mobs).","st.import_bad":"The clipboard doesn't hold a valid horde toml: %s",
"st.folder_bad":"Couldn't open the folder","st.server_toml_bad":"The server toml has an error: %s","st.merge_bad":"Couldn't merge: %s","st.preset_bad":"That preset has an error: %s",
"picker.title":"Choose entity (type to search · Esc: close)",
}
es = {
"tab.active":"Horda activa","tab.global":"Opciones globales",
"presets.individual":"Hordas individuales","presets.orchestrated":"Hordas orquestadas","presets.none_orch":"Ninguna aún: arma una línea de tiempo y guárdala.",
"presets.stages":"%s etapas","presets.load.tip_orch":"Carga esta línea de tiempo (y su horda base) como la activa",
"sec.global":"Globales (todas las hordas)","sec.global.note":"Aplican a todas las hordas. Los colores y los pasos de transición necesitan reiniciar el servidor.",
"sec.per_horde":"Opciones de cada horda","orch.save":"Guardar como horda orquestada","orch.save.tip":"Guarda esta línea de tiempo (base + etapas) en la lista de Hordas orquestadas",
"base.orch":"orquesta","timeline.move":"Subir / bajar esta horda en el orden",
"missing.entity":"Falta la entidad: %s","missing.item":"Falta el ítem: %s","missing.effect":"Falta el efecto: %s","missing.mod":"Falta el mod: %s",
"missing.ignored":"Se ignora al ejecutar la horda.",
"title":"Configuración de la horda","tab.orch":"Orquestador","tab.editor":"Editor","tab.misc":"Misceláneo","tab.presets":"Presets",
"loading":"Cargando la horda del servidor...","no_server":"Este servidor no tiene Hordes Unleashed instalado.",
"true":"verdadero","false":"falso","add_mob":"Añadir mob","entity.change":"Clic: elegir otra entidad","dup":"Duplicar (el mismo mob con otro equipo/efectos)","remove":"Quitar este mob",
"no_world1":"sin","no_world2":"mundo",
"slot.head":"Casco","slot.chest":"Pechera","slot.legs":"Pantalón","slot.feet":"Botas","slot.main":"Mano derecha","slot.off":"Mano izquierda",
"slot.default":"Equipo normal del mob","slot.empty":"Vacío (sin nada)","slot.hint":"Clic con un ítem: ponerlo · Clic derecho: normal / vacío",
"eff.hint":"Clic: activar/quitar · Clic en el nivel: subir · Derecho: bajar",
"ench":"Encant.","ench.tip1":"Encantamientos de este mob (siempre, en las piezas compatibles)","ench.tip2":"power:II, punch:I  ·  mimod:robo_vida:II  ·  sin nivel = máximo","ench.tip3":"Los ítems arrastrados conservan sus propios encantamientos.",
"weight":"Peso","weight.tip1":"Peso: cuánto sale comparado con los demás (cualquier número desde 0)",
"weight.tip2":"Probabilidad = su peso / suma de todos los pesos. 0 = nunca. Vacío = el promedio de los demás.","weight.tip3":"Ej: zombi 30 + esqueleto 10 = 3 de cada 4 mobs son zombis.",
"evo":"Evo","evo.tip1":"Evolución: cuánto cambia su peso en cada oleada",
"evo.tip2":"Peso en la oleada N = peso + evo x (N - 1), nunca menos de 0.","evo.tip3":"Ej: peso 25, evo -5: 25, 20, 15... desaparece en la oleada 6. Evo 5: 25, 30, 35...",
"evo.tip4":"Vale cualquier número (decimales y negativos). -100 = solo en la oleada 1; 0 = siempre igual.",
"sec.horde":"Horda","sec.waves":"Oleadas","sec.blocks":"Bloques","sec.ambient":"Ambiente","sec.notices":"Avisos",
"unbreakable.search":"Buscar un bloque para añadir...","unbreakable.remove":"Clic en la ✕ roja para quitarlo","unbreakable.empty":"No hay bloques irrompibles.",
"orch.title":"Qué horda ataca en cada oleada","orch.single":"Horda única","orch.timeline":"Línea de tiempo",
"orch.info":"Cada horda tiene %s oleadas · una cada %s ticks (%s min %s s)",
"orch.single.hint":"Todas las oleadas usan la horda cargada: %s","orch.timeline.hint":"Desde cada oleada se usan los mobs de la horda elegida (solo su lista de mobs).",
"timeline.base":"Oleada 1: la horda cargada (%s)","timeline.from":"Desde la oleada","timeline.add":"+ Añadir etapa",
"timeline.cycle":"Clic: siguiente horda · Derecho: anterior","timeline.cycle2":"Solo se usa la lista de mobs de esa horda","timeline.missing":"Esa horda no existe (se usará la cargada)",
"editor.editing":"Editando:","editor.choose":"Elegir qué horda editar (la cargada o un preset)","editor.save":"Guardar",
"editor.save.tip_loaded":"Guarda la horda cargada \"%s\" (se aplica al momento)","editor.save.tip_preset":"Guarda el preset \"%s\" (no pasa a ser la horda cargada)",
"editor.save_new":"Guardar como nueva","editor.save_new.tip":"Guarda una copia como preset nuevo y la abre aquí","editor.not_loaded":"(preset · no cargada)",
"editor.new":"+ Nueva horda","editor.loaded_tag":"(cargada)",
"confirm.unsaved":"\"%s\" tiene cambios sin guardar. ¿Guardarlos antes de cambiar?","confirm.save":"Guardar","confirm.discard":"Descartar","confirm.cancel":"Cancelar",
"confirm.delete":"¿Borrar %s preset(s)? No se puede deshacer.","confirm.delete_yes":"Borrar",
"presets.title":"Hordas guardadas","presets.none":"Todavía no hay presets. Crea uno desde el Editor (Guardar como nueva / + Nueva horda).",
"presets.mobs":"%s mobs","presets.load":"Cargar","presets.load.tip1":"La horda seleccionada pasa a ser la cargada (sus mobs; las opciones globales no cambian)",
"presets.load.tip2":"El Editor siempre muestra la horda cargada ★","presets.hint":"Clic · Ctrl+clic · Shift+clic: seleccionar · Clic derecho: opciones · Doble clic: renombrar",
"ctx.load":"Cargar como horda actual","ctx.edit":"Editar en el Editor","ctx.rename":"Renombrar","ctx.export":"Exportar (portapapeles + archivo)",
"ctx.merge":"Fusionar %s en un preset nuevo","ctx.delete":"Borrar (%s)",
"loaded":"Horda cargada: %s","loaded.unnamed":"actual",
"base.horde":"horda","base.fusion":"fusion","base.imported":"importada",
"btn.save":"Guardar","btn.export":"Exportar","btn.import":"Importar","btn.folder":"Carpeta","btn.reload":"Recargar","btn.close":"Cerrar",
"btn.save.tip":"Guardar y aplicar la configuración (también a la horda activa)","btn.export.tip":"Copia el toml de la configuración al portapapeles (y lo guarda en config/hordesunleashed_exports)",
"btn.import.tip":"Crea un preset nuevo desde un toml de horda del portapapeles","btn.folder.tip":"Abrir la carpeta de exportados","btn.reload.tip":"Descartar cambios y recargar",
"st.exported":"Exportado: copiado al portapapeles y guardado como %s","st.exported_clip":"Copiado al portapapeles (no se pudo guardar el archivo)",
"st.imported":"Importado como preset \"%s\" (%s mobs).","st.import_bad":"El portapapeles no tiene un toml de horda válido: %s",
"st.folder_bad":"No se pudo abrir la carpeta","st.server_toml_bad":"El toml del servidor tiene un error: %s","st.merge_bad":"No se pudo fusionar: %s","st.preset_bad":"Ese preset tiene un error: %s",
"picker.title":"Elegir entidad (escribe para buscar · Esc: cerrar)",
}
opt_en = {
"on":("Horde enabled","true = hordes happen. false = never (the /horda commands still work)."),
"cada":("Every (days)","How many in-game days between hordes. E.g. 10 = day 10, 20, 30..."),
"primer":("First day","In-game day of the first horde."),
"inicio":("Start (day tick)","Tick of the day it starts: 0 sunrise · 6000 noon · 13000 sunset · 18000 midnight."),
"fin":("End (tick of the next morning)","Tick it ends, on the NEXT day: 0 = sunrise, 1000 = a bit later. 1 day = 24000 ticks."),
"dormir":("Sleep during horde","true = players can sleep on horde night (skipping it)."),
"intervalo":("Wave interval (ticks)","Ticks between waves: 20 = 1 s · 600 = 30 s · 1200 = 1 min · 1800 = 1 min 30 s. Waves per horde now: %s."),
"mobs_inicio":("Mobs in the first wave","How many mobs the first wave brings."),
"mobs_final":("Mobs in the last wave","How many the last wave brings. The waves in between grow evenly from first to last."),
"maxspawn":("Maxspawn","Max horde mobs alive at once. When reached, the next wave waits until you kill some, then refills up to the limit."),
"distancia":("Spawn distance","How many blocks from the player they spawn (min 16)."),
"romper":("Break blocks","true = zombies dig and creepers blow up blocks. Everything regenerates when the horde ends."),
"por_tick":("Blocks per tick","Max blocks broken per tick by the whole horde (limits lag)."),
"irrompibles":("Unbreakable blocks","Blocks the horde never breaks."),
"ambiente":("Ambient enabled","true = red sky, fog, water and plants during the horde."),
"cielo":("Sky","Sky color #RRGGBB (needs a server restart)."),
"niebla":("Fog","Fog color #RRGGBB (needs a restart)."),
"agua":("Water","Water color #RRGGBB (needs a restart)."),
"plantas":("Plants","Grass and leaves color #RRGGBB (needs a restart)."),
"particulas":("Particles","Ambient particle ID, e.g. minecraft:crimson_spore (empty = none)."),
"oscurecer":("Darken screen","true = the horde bossbar darkens the screen and adds fog."),
"transicion":("Color transition (ticks)","How long the gradual color change takes (200 = 10 s)."),
"pasos":("Transition steps","More steps = smoother but heavier for clients (1-50, needs a restart)."),
"aviso":("Warning title","On-screen text before the horde starts."),
"color":("Title color","Warning title color #RRGGBB."),
"segundos":("Warning seconds","How many seconds before the start the warning shows."),
"bossbar":("Bossbar title","Text of the horde bar."),
"snd_inicio":("Start sounds","Sound IDs played when it starts (comma separated)."),
"musica":("Music","Music sound ID during the horde (empty = no music)."),
"snd_oleada":("Wave sound","Sound of each new wave."),
"victoria":("Victory title","Text shown when the horde ends."),
"snd_victoria":("Victory sound","Sound when the horde ends."),
"volumen":("Volume","Volume of every horde sound (1 = normal)."),
}
opt_es = {
"on":("Horda activada","verdadero = hay hordas. falso = nunca (los comandos /horda siguen funcionando)."),
"cada":("Cada (días)","Cada cuántos días del juego hay horda. Ej: 10 = día 10, 20, 30..."),
"primer":("Primer día","Día del juego de la primera horda."),
"inicio":("Inicio (tick del día)","Tick del día en que empieza: 0 amanecer · 6000 mediodía · 13000 anochecer · 18000 medianoche."),
"fin":("Fin (tick de la mañana siguiente)","Tick en que termina, del día SIGUIENTE: 0 = amanecer, 1000 = un poco después. 1 día = 24000 ticks."),
"dormir":("Dormir en horda","verdadero = se puede dormir la noche de horda (y saltarla)."),
"intervalo":("Intervalo entre oleadas (ticks)","Ticks entre oleadas: 20 = 1 s · 600 = 30 s · 1200 = 1 min · 1800 = 1 min 30 s. Oleadas por horda ahora: %s."),
"mobs_inicio":("Mobs de la primera oleada","Cuántos mobs trae la primera oleada."),
"mobs_final":("Mobs de la última oleada","Cuántos trae la última. Las de en medio crecen de forma pareja de la primera a la última."),
"maxspawn":("Maxspawn","Máximo de mobs de la horda vivos a la vez. Al llegar, la siguiente oleada espera a que matéis algunos y luego rellena hasta el límite."),
"distancia":("Distancia de aparición","A cuántos bloques del jugador aparecen (mínimo 16)."),
"romper":("Romper bloques","verdadero = zombis cavan y creepers explotan bloques. Todo se regenera al terminar la horda."),
"por_tick":("Bloques por tick","Máximo de bloques rotos por tick entre toda la horda (limita el lag)."),
"irrompibles":("Bloques irrompibles","Bloques que la horda nunca rompe."),
"ambiente":("Ambiente activado","verdadero = cielo, niebla, agua y plantas rojas durante la horda."),
"cielo":("Cielo","Color del cielo #RRGGBB (necesita reiniciar el servidor)."),
"niebla":("Niebla","Color de la niebla #RRGGBB (necesita reiniciar)."),
"agua":("Agua","Color del agua #RRGGBB (necesita reiniciar)."),
"plantas":("Plantas","Color del pasto y las hojas #RRGGBB (necesita reiniciar)."),
"particulas":("Partículas","ID de partícula ambiental, ej: minecraft:crimson_spore (vacío = ninguna)."),
"oscurecer":("Oscurecer pantalla","verdadero = la bossbar de la horda oscurece la pantalla y pone niebla."),
"transicion":("Transición de color (ticks)","Cuánto tarda el cambio de color gradual (200 = 10 s)."),
"pasos":("Pasos de transición","Más pasos = más suave pero más carga para los clientes (1-50, necesita reiniciar)."),
"aviso":("Título de aviso","Texto en pantalla antes de que empiece la horda."),
"color":("Color del título","Color del título de aviso #RRGGBB."),
"segundos":("Segundos de aviso","Cuántos segundos antes del inicio sale el aviso."),
"bossbar":("Título de la bossbar","Texto de la barra de la horda."),
"snd_inicio":("Sonidos de inicio","IDs de sonido al empezar (separados por comas)."),
"musica":("Música","ID de sonido de la música durante la horda (vacío = sin música)."),
"snd_oleada":("Sonido de oleada","Sonido de cada oleada nueva."),
"victoria":("Título de victoria","Texto al terminar la horda."),
"snd_victoria":("Sonido de victoria","Sonido al terminar la horda."),
"volumen":("Volumen","Volumen de todos los sonidos de la horda (1 = normal)."),
}
msg_en = {"applied":"Saved and applied (also to the active horde).","preset_saved":"Preset saved: %s","preset_deleted":"Preset deleted: %s",
"preset_renamed":"Preset renamed: %s → %s","preset_applied":"\"%s\" is now the loaded horde.","error":"Error: %s",
"only_ops":"Only operators can edit the horde.","local":"Editing the local files (no world open)."}
msg_es = {"applied":"Guardado y aplicado (también a la horda activa).","preset_saved":"Preset guardado: %s","preset_deleted":"Preset borrado: %s",
"preset_renamed":"Preset renombrado: %s → %s","preset_applied":"\"%s\" es ahora la horda cargada.","error":"Error: %s",
"only_ops":"Solo los operadores pueden editar la horda.","local":"Editando los archivos locales (sin mundo abierto)."}

# ---- 1.7.0
en.update({
"tab.options":"Options","loaded":"Applied horde: %s","loaded.orch_tag":"(orchestrated)",
"name.horde":"Name of the horde","name.orch":"Name of the orchestrated horde","name.ok":"Save",
"orch.creator":"Orchestrated horde:","orch.new_name":"new (unsaved)","orch.new":"New","orch.save":"Save","orch.save_as":"Save as...",
"orch.total":"Total: %s waves. Each stage starts when everything from the previous one is dead.",
"timeline.pick":"choose horde","timeline.from":"from wave","timeline.to":"to","timeline.count":"(%s)",
"timeline.range":"Waves of THAT horde: from wave A to wave B (B empty = until its last one)",
"timeline.range2":"E.g. default horde from 3 to 5: plays its waves 3, 4 and 5, then the next stage starts.",
"timeline.add":"+ Add stage","timeline.missing":"That horde doesn't exist (the applied one will be used)",
"presets.info":"%s mobs · %s waves","presets.info_orch":"%s stages · %s waves",
"presets.hint":"Tick ONE and press Apply · Ctrl/Shift: several · Right click: options · Double click: rename",
"presets.none":"None yet: create one from the Editor.","presets.none_orch":"None yet: build one on the right and save it.",
"ctx.apply":"Apply","ctx.edit":"Edit",
"btn.apply":"Apply","btn.apply.tip":"Apply the ticked horde (individual or orchestrated) as the active horde",
"global.save":"Save global options","sec.global":"Global options (every horde)",
"sec.global.note":"Colors and transition steps need a server restart.",
"sec.per_horde":"Options of this horde",
"base.horde":"horde","base.orch":"orchestra","base.fusion":"fusion","base.imported":"imported",
})
es.update({
"tab.options":"Opciones","loaded":"Horda aplicada: %s","loaded.orch_tag":"(orquestada)",
"name.horde":"Nombre de la horda","name.orch":"Nombre de la horda orquestada","name.ok":"Guardar",
"orch.creator":"Horda orquestada:","orch.new_name":"nueva (sin guardar)","orch.new":"Nueva","orch.save":"Guardar","orch.save_as":"Guardar como...",
"orch.total":"Total: %s oleadas. Cada tramo empieza cuando muere todo lo del anterior.",
"timeline.pick":"elegir horda","timeline.from":"desde la oleada","timeline.to":"hasta la","timeline.count":"(%s)",
"timeline.range":"Oleadas de ESA horda: desde la oleada A hasta la B (B vacío = hasta su última)",
"timeline.range2":"Ej: default horde de la 3 a la 5: hace sus oleadas 3, 4 y 5 y luego empieza el tramo siguiente.",
"timeline.add":"+ Añadir tramo","timeline.missing":"Esa horda no existe (se usará la aplicada)",
"presets.info":"%s mobs · %s oleadas","presets.info_orch":"%s tramos · %s oleadas",
"presets.hint":"Marca UNA y pulsa Aplicar · Ctrl/Shift: varias · Clic derecho: opciones · Doble clic: renombrar",
"presets.none":"Ninguna aún: créala desde el Editor.","presets.none_orch":"Ninguna aún: ármala a la derecha y guárdala.",
"ctx.apply":"Aplicar","ctx.edit":"Editar",
"btn.apply":"Aplicar","btn.apply.tip":"Aplica la horda marcada (individual u orquestada) como la horda activa",
"global.save":"Guardar opciones globales","sec.global":"Opciones globales (todas las hordas)",
"sec.global.note":"Los colores y los pasos de transición necesitan reiniciar el servidor.",
"sec.per_horde":"Opciones de esta horda",
"base.horde":"horda","base.orch":"orquesta","base.fusion":"fusion","base.imported":"importada",
})

# ---- 1.8.0: textos cortos y claros
en.update({
"presets.hint":"Tick one and press Apply · Right-click: more","presets.none":"Empty: create one in the Editor","presets.none_orch":"Empty: build one on the right",
"timeline.from":"waves","timeline.to":"to","timeline.missing":"That horde no longer exists",
"orch.total":"Total: %s waves (each stage starts once the previous one is cleared)","orch.new_name":"new (unsaved)",
"slot.hint":"Click with item: set · Right-click: normal / empty","slot.default":"normal gear","slot.empty":"empty",
"eff.hint":"Click: on/off · Level: click up, right-click down",
"ench.tip1":"This mob's enchantments","ench.tip2":"E.g. power:II, punch:I (no level = max)",
"weight.tip1":"Weight: how often it spawns vs. the others","weight.tip2":"0 = never · empty = average",
"evo.tip1":"Evo: how its weight changes each wave","evo.tip2":"-5 = less every wave · 5 = more every wave",
"missing.mod":"Missing mod: %s","missing.ignored":"Ignored in the horde",
"entity.change":"Click: change mob","dup":"Duplicate","remove":"Remove",
"confirm.unsaved":"Save changes to \"%s\"?","confirm.delete":"Delete %s? Can't be undone.",
"editor.not_loaded":"(not applied)","editor.save_new":"Save as...","loaded":"Applied: %s",
"sec.global.note":"Colors & steps: restart the server","picker.title":"Choose mob (type to search)","unbreakable.remove":"Click ✕ to remove",
})
es.update({
"presets.hint":"Marca una y pulsa Aplicar · Clic der.: más","presets.none":"Vacío: créala en el Editor","presets.none_orch":"Vacío: créala a la derecha",
"timeline.from":"oleadas","timeline.to":"a","timeline.missing":"Esa horda ya no existe",
"orch.total":"Total: %s oleadas (cada tramo empieza al limpiar el anterior)","orch.new_name":"nueva (sin guardar)",
"slot.hint":"Clic con ítem: poner · Clic der.: normal / vacío","slot.default":"equipo normal","slot.empty":"vacío",
"eff.hint":"Clic: activar · Nivel: clic sube, clic der. baja",
"ench.tip1":"Encantamientos de este mob","ench.tip2":"Ej: power:II, punch:I (sin nivel = máximo)",
"weight.tip1":"Peso: cuánto sale frente a los demás","weight.tip2":"0 = nunca · vacío = promedio",
"evo.tip1":"Evo: cuánto cambia su peso en cada oleada","evo.tip2":"-5 = sale cada vez menos · 5 = cada vez más",
"missing.mod":"Falta el mod: %s","missing.ignored":"Se ignora en la horda",
"entity.change":"Clic: cambiar mob","dup":"Duplicar","remove":"Quitar",
"confirm.unsaved":"¿Guardar los cambios de \"%s\"?","confirm.delete":"¿Borrar %s? No se puede deshacer.",
"editor.not_loaded":"(no aplicada)","editor.save_new":"Guardar como...","loaded":"Aplicada: %s",
"sec.global.note":"Colores y pasos: reiniciar el servidor","picker.title":"Elegir mob (escribe para buscar)","unbreakable.remove":"Clic en ✕ para quitar",
})
msg_en.update({"applied":"Saved and applied.","preset_applied":"Applied: %s"})
msg_es.update({"applied":"Guardado y aplicado.","preset_applied":"Aplicada: %s"})
opt_en.update({
"on":("Hordes enabled","false = there are no hordes"),
"cada":("Every (days)","Days between hordes"),
"primer":("First day","Day of the first horde"),
"inicio":("Start (tick)","Start time: 13000 = night, 18000 = midnight"),
"fin":("End (next morning tick)","End time on the next day: 0 = sunrise"),
"dormir":("Sleep allowed","true = players can sleep that night"),
"intervalo":("Wave interval (ticks)","Ticks between waves (600 = 30 s, 1200 = 1 min). Now: %s waves"),
"mobs_inicio":("Mobs in the first wave","How many mobs the first wave brings"),
"mobs_final":("Mobs in the last wave","The waves in between grow on their own"),
"maxspawn":("Max alive (maxspawn)","At the cap, the next wave waits until you kill some"),
"distancia":("Spawn distance","Blocks from the player where they spawn (min 16)"),
"romper":("Break blocks","They break blocks; everything is restored at the end"),
"por_tick":("Blocks per tick","Max blocks broken per tick (limits lag)"),
"ambiente":("Red ambient","Red sky and landscape during the horde"),
"cielo":("Sky","Color #RRGGBB (restart)"),"niebla":("Fog","Color #RRGGBB (restart)"),
"agua":("Water","Color #RRGGBB (restart)"),"plantas":("Plants","Color #RRGGBB (restart)"),
"particulas":("Particles","Ambient particle, empty = none (restart)"),
"oscurecer":("Darken screen","The horde bar darkens the screen"),
"transicion":("Color fade (ticks)","How long the color change takes (200 = 10 s)"),
"pasos":("Fade smoothness","More = smoother color change (restart)"),
"aviso":("Warning text","Shown before the horde starts"),
"color":("Warning color","Color #RRGGBB"),
"segundos":("Warning seconds","How many seconds before it shows"),
"bossbar":("Bar text","Text of the horde bar"),
"snd_inicio":("Start sounds","Sound IDs, comma separated"),
"snd_oleada":("Wave sound","Played on each new wave"),
"victoria":("Victory text","Shown when you win"),
"snd_victoria":("Victory sound","Played when you win"),
"volumen":("Volume","Horde sounds volume (1 = normal)"),
})
opt_es.update({
"on":("Hordas activadas","falso = no hay hordas"),
"cada":("Cada (días)","Días entre hordas"),
"primer":("Primer día","Día de la primera horda"),
"inicio":("Inicio (tick)","Hora de inicio: 13000 = noche, 18000 = medianoche"),
"fin":("Fin (tick de la mañana siguiente)","Hora de fin al día siguiente: 0 = amanecer"),
"dormir":("Se puede dormir","verdadero = se puede dormir esa noche"),
"intervalo":("Intervalo entre oleadas (ticks)","Ticks entre oleadas (600 = 30 s, 1200 = 1 min). Ahora: %s oleadas"),
"mobs_inicio":("Mobs de la primera oleada","Cuántos mobs trae la primera oleada"),
"mobs_final":("Mobs de la última oleada","Las oleadas del medio crecen solas"),
"maxspawn":("Máximo vivos (maxspawn)","Al llegar, la siguiente oleada espera a que mates"),
"distancia":("Distancia de aparición","Bloques del jugador donde aparecen (mín. 16)"),
"romper":("Romper bloques","Rompen bloques; todo vuelve a su sitio al final"),
"por_tick":("Bloques por tick","Máximo de bloques rotos por tick (limita el lag)"),
"ambiente":("Ambiente rojo","Cielo y paisaje rojos durante la horda"),
"cielo":("Cielo","Color #RRGGBB (reiniciar)"),"niebla":("Niebla","Color #RRGGBB (reiniciar)"),
"agua":("Agua","Color #RRGGBB (reiniciar)"),"plantas":("Plantas","Color #RRGGBB (reiniciar)"),
"particulas":("Partículas","Partícula ambiental, vacío = ninguna (reiniciar)"),
"oscurecer":("Oscurecer pantalla","La barra de la horda oscurece la pantalla"),
"transicion":("Cambio de color (ticks)","Cuánto tarda el cambio de color (200 = 10 s)"),
"pasos":("Suavidad del color","Más = cambio de color más suave (reiniciar)"),
"aviso":("Texto de aviso","Sale antes de que empiece la horda"),
"color":("Color del aviso","Color #RRGGBB"),
"segundos":("Segundos de aviso","Cuántos segundos antes sale"),
"bossbar":("Texto de la barra","Texto de la barra de la horda"),
"snd_inicio":("Sonidos de inicio","IDs de sonido, separados por comas"),
"snd_oleada":("Sonido de oleada","Suena en cada oleada nueva"),
"victoria":("Texto de victoria","Sale cuando ganas"),
"snd_victoria":("Sonido de victoria","Suena cuando ganas"),
"volumen":("Volumen","Volumen de los sonidos (1 = normal)"),
})

# ---- 1.9.0: "tramos" -> "hordas", megahorda, descanso
en.update({
"presets.info_orch":"%s hordes · %s waves","timeline.add":"+ Add horde",
"orch.total":"Total: %s waves (each horde starts once the previous one is cleared)",
"mega.on":"☠ Megahorde: ON","mega.off":"☠ Megahorde: off",
"mega.tip":"Doesn't end at sunrise: lasts until every horde is done",
})
es.update({
"presets.info_orch":"%s hordas · %s oleadas","timeline.add":"+ Añadir horda",
"orch.total":"Total: %s oleadas (cada horda empieza al limpiar la anterior)",
"mega.on":"☠ Megahorda: ACTIVADA","mega.off":"☠ Megahorda: desactivada",
"mega.tip":"No termina al amanecer: dura hasta acabar todas las hordas",
})
opt_en.update({"descanso":("Rest after clearing (ticks)","Kill every mob and the next wave comes after this rest (20 = 1 s, 0 = instant)")})
opt_es.update({"descanso":("Descanso al limpiar (ticks)","Si matas todo, la siguiente oleada sale tras este descanso (20 = 1 s, 0 = al instante)")})

# ---- 2.0.0: apocalipsis + horda activa
en.update({
"mega.on":"☠ Apocalypse: ON","mega.off":"☠ Apocalypse: off","mega.tip":"No end until every horde is done · maxspawn x2 · storm",
"orch.start":"Start (tick)","orch.end":"End (tick)","orch.no_end":"no end ☠",
"orch.times":"Own start/end of this orchestrated horde (end = next morning)","orch.times.apoc":"An apocalypse only ends when all its hordes are done",
"sec.apoc":"Apocalypse ☠","apoc.none":"Create an orchestrated horde with ☠ to use the apocalypse","apoc.pick":"Active apocalypse",
"slot.active":"Active horde","slot.apoc":"Apocalypse","slot.every":"every %s days","slot.none":"none",
"slot.apoc_none":"create one with ☠ on the right","slot.apoc_clear":"Remove the apocalypse",
})
es.update({
"mega.on":"☠ Apocalipsis: ACTIVADO","mega.off":"☠ Apocalipsis: desactivado","mega.tip":"No termina hasta acabar todas las hordas · maxspawn x2 · tormenta",
"orch.start":"Inicio (tick)","orch.end":"Fin (tick)","orch.no_end":"sin final ☠",
"orch.times":"Inicio y fin propios de esta horda orquestada (fin = mañana siguiente)","orch.times.apoc":"Un apocalipsis solo termina al acabar todas sus hordas",
"sec.apoc":"Apocalipsis ☠","apoc.none":"Crea una horda orquestada con ☠ para usar el apocalipsis","apoc.pick":"Apocalipsis activo",
"slot.active":"Horda activa","slot.apoc":"Apocalipsis","slot.every":"cada %s días","slot.none":"ninguno",
"slot.apoc_none":"créalo con ☠ a la derecha","slot.apoc_clear":"Quitar el apocalipsis",
})
opt_en.update({"apoc_cada":("Apocalypse every (days)","Days between apocalypses (wins over the horde that day)"),
               "apoc_primer":("First apocalypse day","Day of the first apocalypse"),
               "cada":("Horde every (days)","Days between hordes of the active horde")})
opt_es.update({"apoc_cada":("Apocalipsis cada (días)","Días entre apocalipsis (ese día manda sobre la horda)"),
               "apoc_primer":("Primer día de apocalipsis","Día del primer apocalipsis"),
               "cada":("Horda cada (días)","Días entre hordas de la horda activa")})

msg_en.update({"apoc_applied":"Active apocalypse: %s"})
msg_es.update({"apoc_applied":"Apocalipsis activo: %s"})

en.update({"presets.waves":"%s waves"})
es.update({"presets.waves":"%s oleadas"})

# ---- 2.2.0
en.update({"presets.individual":"Individual","presets.orchestrated":"Orchestrated","slot.apoc":"Active apocalypse",
"presets.info_orch1":"%s horde · %s waves","orch.total":"Total: %s waves · each horde keeps its own interval"})
es.update({"presets.individual":"Individuales","presets.orchestrated":"Orquestadas","slot.apoc":"Apocalipsis activa",
"presets.info_orch1":"%s horda · %s oleadas","orch.total":"Total: %s oleadas · cada horda usa su propio intervalo"})


# ---- 2.4.0: jerarquía oleada < raid < horda (< apocalipsis), tabla de la línea de tiempo, descansos
en.update({
"title":"Hordes Unleashed setup","tab.editor":"Raid editor",
"presets.individual":"Available raids","presets.orchestrated":"Hordes",
"presets.none":"Empty: create one in the Raid editor","presets.none_orch":"Empty: build one on the right",
"presets.hint":"Tick one and press Apply · Right click for more",
"presets.info_orch":"%s raids · %s waves","presets.info_orch1":"%s raid · %s waves",
"loaded.orch_tag":"(horde)","loaded.raid_tag":"(raid)",
"name.horde":"Name of the raid","name.orch":"Name of the horde","base.horde":"raid","base.orch":"horde",
"missing.ignored":"Ignored in the raid",
"timeline.pick":"choose raid","timeline.from":"from","timeline.to":"to","timeline.missing":"That raid no longer exists",
"timeline.add":"+ Add raid","timeline.add_rest":"+ Add rest","timeline.rest":"Rest","timeline.rest.unit":"ticks (%s s)",
"timeline.rest.tip1":"Rest: extra preparation time before the next raid",
"timeline.rest.tip2":"In ticks (1200 = 1 min). Always respected, also in the apocalypse",
"timeline.range.tip1":"Which waves of that raid are played: from wave A to wave B",
"timeline.range.tip2":"B empty (∞) = until its last wave",
"table.raid":"Raid","table.range":"Wave interval","table.waves":"Waves","table.mobs":"Mobs",
"orch.total":"Total: %s waves · %s mobs · each raid keeps its own interval",
"orch.times":"Start and end of this horde (23000 = the sun peeks over the horizon)",
"orch.times.apoc":"The apocalypse only ends when its whole timeline is done",
"mega.tip":"No end at sunrise: lasts the whole timeline · maxspawn x2 · storm",
"apoc.none":"Create a horde with ☠ to use the apocalypse",
"editor.info":"%s waves · %s mobs","editor.info.tip1":"Waves and total mobs of this raid in one horde night",
"editor.info.tip2":"Duration %s ticks / interval %s ticks (rounded)","editor.loaded_tag":"(applied)",
"weight.tip1":"Weight: how often this mob spawns compared to the others",
"weight.tip2":"Range: 0 or more · 0 = never · empty = average of the others",
"weight.tip3":"E.g. zombie 30 and skeleton 10 → 3 of every 4 are zombies",
"evo.tip1":"Evo: how much its weight changes on each wave",
"evo.tip2":"Range: any number, negatives and decimals too · 0 = no change",
"evo.tip3":"Weight on wave N = weight + evo × (N − 1), never below 0",
"evo.tip4":"E.g. weight 10, evo 5 → 10, 15, 20… · evo -2 → 10, 8, 6…",
"sec.per_horde":"Options of this raid","sec.global":"Global options (every horde and raid)",
"sec.sep":"▲ this raid only  ·  everything ▼","sec.horde":"Schedule",
"btn.apply.tip":"Applies the ticked raid or horde as the active horde","ctx.merge":"Merge %s into a new raid",
"btn.import.tip":"Creates a new raid from a toml in the clipboard","st.preset_bad":"That raid has an error: %s",
})
es.update({
"title":"Configuración de Hordes Unleashed","tab.editor":"Editor de raids",
"presets.individual":"Raids disponibles","presets.orchestrated":"Hordas",
"presets.none":"Vacío: créala en el Editor de raids","presets.none_orch":"Vacío: créala a la derecha",
"presets.hint":"Marca una y pulsa Aplicar · Clic derecho para más",
"presets.info_orch":"%s raids · %s oleadas","presets.info_orch1":"%s raid · %s oleadas",
"loaded.orch_tag":"(horda)","loaded.raid_tag":"(raid)",
"name.horde":"Nombre de la raid","name.orch":"Nombre de la horda","base.horde":"raid","base.orch":"horda",
"missing.ignored":"Se ignora en la raid",
"timeline.pick":"elegir raid","timeline.from":"desde","timeline.to":"a","timeline.missing":"Esa raid ya no existe",
"timeline.add":"+ Añadir raid","timeline.add_rest":"+ Añadir descanso","timeline.rest":"Descanso","timeline.rest.unit":"ticks (%s s)",
"timeline.rest.tip1":"Descanso: tiempo extra de preparación antes de la raid siguiente",
"timeline.rest.tip2":"En ticks (1200 = 1 min). Se respeta siempre, también en el apocalipsis",
"timeline.range.tip1":"Qué oleadas de esa raid se juegan: desde la oleada A hasta la B",
"timeline.range.tip2":"B vacío (∞) = hasta su última oleada",
"table.raid":"Raid","table.range":"Intervalo de oleadas","table.waves":"Oleadas","table.mobs":"Mobs",
"orch.total":"Total: %s oleadas · %s mobs · cada raid usa su propio intervalo",
"orch.times":"Inicio y fin de esta horda (23000 = el sol se asoma por el horizonte)",
"orch.times.apoc":"El apocalipsis solo termina al acabar toda su línea de tiempo",
"mega.tip":"No termina al amanecer: dura toda la línea de tiempo · maxspawn x2 · tormenta",
"apoc.none":"Crea una horda con ☠ para usar el apocalipsis",
"editor.info":"%s oleadas · %s mobs","editor.info.tip1":"Oleadas y mobs totales de esta raid en una noche de horda",
"editor.info.tip2":"Duración %s ticks / intervalo %s ticks (redondeado)","editor.loaded_tag":"(aplicada)",
"weight.tip1":"Peso: qué tan seguido sale este mob frente a los demás",
"weight.tip2":"Rango: 0 o más · 0 = nunca sale · vacío = promedio de los demás",
"weight.tip3":"Ej: zombi 30 y esqueleto 10 → 3 de cada 4 son zombis",
"evo.tip1":"Evo: cuánto cambia su peso en cada oleada",
"evo.tip2":"Rango: cualquier número, también negativo o decimal · 0 = no cambia",
"evo.tip3":"Peso en la oleada N = peso + evo × (N − 1), nunca menos de 0",
"evo.tip4":"Ej: peso 10, evo 5 → 10, 15, 20… · evo -2 → 10, 8, 6…",
"sec.per_horde":"Opciones de esta raid","sec.global":"Opciones globales (todas las hordas y raids)",
"sec.sep":"▲ solo esta raid  ·  todo ▼","sec.horde":"Calendario",
"btn.apply.tip":"Aplica la raid u horda marcada como la horda activa","ctx.merge":"Fusionar %s en una raid nueva",
"btn.import.tip":"Crea una raid nueva desde un toml del portapapeles","st.preset_bad":"Esa raid tiene un error: %s",
})
opt_en.update({
"inicio":("Start (tick)","13000 = sunset · 18000 = midnight"),
"fin":("End (tick)","23000 = the sun peeks over the horizon · 0 = already daytime"),
"intervalo":("Wave interval (ticks)","Ticks between waves of this raid (600 = 30 s). Now: %s waves"),
"maxspawn":("Max alive (maxspawn)","Split among active players; when full, the wave waits until you kill (x2 and shared in the apocalypse)"),
"on":("Hordes enabled","false = no hordes and no apocalypse"),
"cada":("Horde every (days)","Days between horde nights"),
"apoc_reunir":("Gather players","Warns 1 min before; at the start everyone is teleported to the biggest group of players"),
})
opt_es.update({
"inicio":("Inicio (tick)","13000 = anochecer · 18000 = medianoche"),
"fin":("Fin (tick)","23000 = el sol se asoma por el horizonte · 0 = ya es de día"),
"intervalo":("Intervalo entre oleadas (ticks)","Ticks entre oleadas de esta raid (600 = 30 s). Ahora: %s oleadas"),
"maxspawn":("Máximo vivos (maxspawn)","Se reparte entre los jugadores activos; al llegar, la oleada espera a que mates (x2 y común en el apocalipsis)"),
"on":("Hordas activadas","falso = no hay hordas ni apocalipsis"),
"cada":("Horda cada (días)","Días entre noches de horda"),
"apoc_reunir":("Reunir jugadores","1 min antes avisa y al empezar teletransporta a todos al grupo de jugadores más grande"),
})
msg_en.update({"preset_saved":"Saved: %s","preset_deleted":"Deleted: %s","preset_renamed":"Renamed: %s → %s","only_ops":"Only operators can edit the hordes."})
msg_es.update({"preset_saved":"Guardado: %s","preset_deleted":"Borrado: %s","preset_renamed":"Renombrado: %s → %s","only_ops":"Solo los operadores pueden editar las hordas."})


# ---- 2.5.0: límites de oleadas, solo se aplican hordas, ambiente por raid (cliente), secciones plegables
en.update({
"slot.active":"Active event","timeline.rest.unit":"ticks",
"timeline.max":"This raid has at most %s waves on this night","timeline.max2":"Its interval decides it: lower the number or change the interval",
"presets.hint":"Tick a horde and press Apply · Right click for more",
"btn.apply.tip":"Applies the ticked horde (raids are used inside a horde)",
"sec.raid_ambient":"Ambient of this raid (players with the mod)","sec.ambient":"Global ambient (every player · restart)",
})
es.update({
"slot.active":"Evento activo","timeline.rest.unit":"ticks",
"timeline.max":"Esta raid tiene como máximo %s oleadas en esta noche","timeline.max2":"Lo decide su intervalo: baja el número o cambia el intervalo",
"presets.hint":"Marca una horda y pulsa Aplicar · Clic derecho para más",
"btn.apply.tip":"Aplica la horda marcada (las raids se usan dentro de una horda)",
"sec.raid_ambient":"Ambiente de esta raid (jugadores con el mod)","sec.ambient":"Ambiente global (todos los jugadores · reiniciar)",
})
opt_en.update({
"ambiente_raid":("Raid ambient","Red moon, sky and fog of this raid for players with the mod (no restart)"),
"luna":("Moon","Moon color during this raid #RRGGBB"),
"cielo_raid":("Sky","Sky color during this raid #RRGGBB (darker in the apocalypse)"),
"niebla_raid":("Fog","Fog color during this raid #RRGGBB (darker in the apocalypse)"),
"ambiente":("Red biomes","Red sky, water and plants for every player, even without the mod (restart for colors)"),
})
opt_es.update({
"ambiente_raid":("Ambiente de la raid","Luna, cielo y niebla de esta raid para jugadores con el mod (sin reiniciar)"),
"luna":("Luna","Color de la luna durante esta raid #RRGGBB"),
"cielo_raid":("Cielo","Color del cielo durante esta raid #RRGGBB (más oscuro en el apocalipsis)"),
"niebla_raid":("Niebla","Color de la niebla durante esta raid #RRGGBB (más oscuro en el apocalipsis)"),
"ambiente":("Biomas rojos","Cielo, agua y plantas rojas para todos, aunque no tengan el mod (colores: reiniciar)"),
})

# ---- 2.6.0: ambiente completo por raid (todos tienen el mod), habilidades de armas, no guardar si se pasa
en.update({
"sec.raid_ambient":"Ambient of this raid","sec.ambient":"Ambient",
"orch.cant_save":"Can't save: a raid asks for more waves than it has",
})
es.update({
"sec.raid_ambient":"Ambiente de esta raid","sec.ambient":"Ambiente",
"orch.cant_save":"No se puede guardar: una raid pide más oleadas de las que tiene",
})
opt_en.update({
"ambiente_raid":("Raid ambient","Moon, sky, fog, water, plants and particles of this raid"),
"agua_raid":("Water","Water color during this raid #RRGGBB"),
"plantas_raid":("Plants","Grass and leaves color during this raid #RRGGBB"),
"particulas_raid":("Particles","Ambient particle ID, e.g. minecraft:crimson_spore (empty = none)"),
"habilidades":("Weapon abilities","Mobs use the right-click abilities of modded weapons (some may not work)"),
})
opt_es.update({
"ambiente_raid":("Ambiente de la raid","Luna, cielo, niebla, agua, vegetación y partículas de esta raid"),
"agua_raid":("Agua","Color del agua durante esta raid #RRGGBB"),
"plantas_raid":("Vegetación","Color del pasto y las hojas durante esta raid #RRGGBB"),
"particulas_raid":("Partículas","ID de partícula ambiental, ej: minecraft:crimson_spore (vacío = ninguna)"),
"habilidades":("Habilidades de armas","Los mobs usan las habilidades de clic derecho de armas de mods (alguna puede no funcionar)"),
})

# 2.7.0: música, estrellas
en.update({
"sec.raid_music":"Music of this raid",
"song.none":"(no song)","song.pick":"Choose…","song.uploading_short":"Uploading…",
"song.tip":"Ogg Vorbis (.ogg) song, max 30 MB. Choose it in the file manager or drop the file on this field. Players get it in the background, without notice.",
"song.missing":"This song is no longer on the server",
"song.dialog":"Choose a song (.ogg)",
"song.uploading":"Uploading %s…",
"song.drop_where":"Drop the file on a song field",
"song.err.too_big":"The song is too big (max 30 MB)",
"song.err.not_ogg":"It is not an .ogg file (Minecraft only plays Ogg Vorbis; convert it with Audacity or ffmpeg)",
"song.err.bad_name":"Invalid file name",
"song.err.read":"Could not read the file",
"song.err.local":"Enter a world to upload songs",
"song.err.dialog":"Could not open the file manager: drop the file on the field instead",
"orch.apoc_music":"♪ Apocalypse",
})
es.update({
"sec.raid_music":"Música de esta raid",
"song.none":"(sin canción)","song.pick":"Elegir…","song.uploading_short":"Subiendo…",
"song.tip":"Canción Ogg Vorbis (.ogg), máx. 30 MB. Elígela en el gestor de archivos o suelta el archivo encima de este campo. Los jugadores la reciben en segundo plano, sin aviso.",
"song.missing":"Esta canción ya no está en el servidor",
"song.dialog":"Elige una canción (.ogg)",
"song.uploading":"Subiendo %s…",
"song.drop_where":"Suelta el archivo encima de un campo de canción",
"song.err.too_big":"La canción es demasiado grande (máx. 30 MB)",
"song.err.not_ogg":"No es un archivo .ogg (Minecraft solo reproduce Ogg Vorbis; conviértelo con Audacity o ffmpeg)",
"song.err.bad_name":"Nombre de archivo no válido",
"song.err.read":"No se pudo leer el archivo",
"song.err.local":"Entra en un mundo para subir canciones",
"song.err.dialog":"No se pudo abrir el gestor de archivos: suelta el archivo encima del campo",
"orch.apoc_music":"♪ Apocalipsis",
})
opt_en.update({
"estrellas_raid":("Stars","Base color of the stars: each one takes a different shade around it #RRGGBB"),
"musica":("Song","Plays once when this raid starts (the apocalypse song overrides it). Respects each player's Music volume"),
})
opt_es.update({
"estrellas_raid":("Estrellas","Color base de las estrellas: cada una toma un tono distinto alrededor #RRGGBB"),
"musica":("Canción","Suena una vez al empezar esta raid (la del apocalipsis manda sobre ella). Respeta el volumen de Música de cada jugador"),
})
msg_en.update({"song_uploaded":"Song uploaded: %s"})
msg_es.update({"song_uploaded":"Canción subida: %s"})

# 2.8.0
en.update({"loaded.raid_tag":"(raid)","slot.active_clear":"Remove the active event (no horde nights until you apply another)"})
es.update({"loaded.raid_tag":"(raid)","slot.active_clear":"Quitar el evento activo (no habrá noches de horda hasta que apliques otro)"})
opt_en.update({
"apoc_musica":("Apocalypse song","Overrides the raid songs and loops for the whole apocalypse (.ogg). Respects each player's Music volume"),
"ambiente_raid":("Raid ambient","Moon, sky, fog, stars and particles of this raid (the terrain is never changed)"),
})
opt_es.update({
"apoc_musica":("Canción del apocalipsis","Manda sobre las de las raids y suena en bucle todo el apocalipsis (.ogg). Respeta el volumen de Música de cada jugador"),
"ambiente_raid":("Ambiente de la raid","Luna, cielo, niebla, estrellas y partículas de esta raid (el terreno no se toca)"),
})

opt_en.update({"equipo_azar":("Random gear","Weapons and armor picked at random from every mod (mostly modded), with random enchantments")})
opt_es.update({"equipo_azar":("Equipo al azar","Armas y armaduras al azar de todos los mods (sobre todo de mods), con encantamientos al azar")})

def build(g, o, m):
    d = {G + k: v for k, v in g.items()}
    for k, (l, ds) in o.items():
        d[G + "opt." + k + ".l"] = l
        d[G + "opt." + k + ".d"] = ds
    d.update({M + k: v for k, v in m.items()})
    return d


assert set(en) == set(es) and set(opt_en) == set(opt_es) and set(msg_en) == set(msg_es), "faltan claves en un idioma"
d_en, d_es = build(en, opt_en, msg_en), build(es, opt_es, msg_es)
for d in (d_en, d_es):
    for k, v in d.items():
        assert "%" not in v.replace("%s", ""), f"'%' suelto en {k}: {v}"
os.makedirs(BASE, exist_ok=True)
json.dump(d_en, open(BASE + "en_us.json", "w", encoding="utf-8"), indent=1, ensure_ascii=False)
for l in ES:
    json.dump(d_es, open(BASE + l + ".json", "w", encoding="utf-8"), indent=1, ensure_ascii=False)
src = open("src/main/java/com/hordesunleashed/client/HordeScreen.java", encoding="utf-8").read()
used = set(re.findall(r'trc?\("([a-z_.0-9]+)"', src)) | set(re.findall(r'"((?:tab|btn|slot)\.[a-z.]+)"', src))
missing = sorted(k for k in used if not k.endswith(".") and G + k not in d_en)
print("claves:", len(d_en), "| faltan:", missing)
