# Hordes Unleashed: mapa del código y guía para portar

Lenguaje: **Java 21**, NeoForge 1.21.1 (ModDevGradle). Sin dependencias obligatorias.
Compatibilidades opcionales por reflexión o por etiquetas (si el mod no está, no pasa nada).

## Archivos (qué hace cada uno)
| Archivo | Qué hace | ¿Depende de la versión? |
|---|---|---|
| `HordaMod` | Punto de entrada: carga la config, registra eventos, red y la pantalla del cliente | Poco (anotación @Mod, buses) |
| `HordaConfig` | Modelo de datos + leer/escribir TOML (night-config) | **No** (lógica pura) |
| `HordaStore` | Archivos: config, presets, orquestas, aplicar | No |
| `HordaNet` | Paquetes opcionales cliente↔servidor (NBT comprimido) | **Sí**: API de payloads de NeoForge |
| `HordeManager` | Calendario (horda activa / apocalipsis), oleadas, orquesta, aparición con almas, bossbar, clima | Medio: ServerBossEvent, partículas, clima |
| `HordeMobs` | Spawn, IA extra (enfurecer, cavar, saltar, cambio de arma, armas de mods, brillo) | Medio: clases de mobs, navegación |
| `HordeEquip` | Equipo, encantamientos, efectos, ítems con componentes | **Sí**: componentes de ítems (1.20.5+), registro de encantamientos (1.21+) |
| `BlockRestorer` | Guarda y regenera todo lo roto | Medio: BlockEntity NBT |
| `SkyFx` | Cielo rojo con biomas falsos generados | **Sí**: formato de bioma JSON, pack_format, paquete de chunks |
| `HordaEvents` | Eventos del juego (drops, explosiones, sueño, chunks) | **Sí**: nombres de eventos NeoForge |
| `HordaCommands` | /horda iniciar · apocalipsis · detener · oleada · info | Poco (Brigadier) |
| `compat/TaczCompat` | Armas de TACZ en mobs (reflexión) | Depende de la API de TACZ |
| `client/ClientHooks` | Botón "Config" del mod (IConfigScreenFactory) | **Sí** |
| `client/HordeScreen` | Todo el editor (GUI inmediata: dibuja y registra zonas clicables) | **Sí**: GuiGraphics, EditBox, render de entidades |
| `tools/lang.py` | Genera los idiomas (en_us + es_*): `python3 tools/lang.py` | No |

## Al portar a otra versión, revisar en este orden
1. `build.gradle` / `gradle.properties`: versión de NeoForge (o Forge/Fabric) y de ModDevGradle.
2. `HordaNet`: registro de payloads (en Forge 1.20.1 es SimpleChannel).
3. `HordeEquip.item/itemText`: en 1.20.4 y anteriores los ítems usan NBT en vez de componentes.
4. `HordeEquip.enchant`: antes de 1.21 los encantamientos no son registro dinámico (`Enchantments.X` directo).
5. `SkyFx`: formato de biomas y del paquete de datos de chunk.
6. `client/HordeScreen`: `GuiGraphics` existe desde 1.20; antes es `PoseStack` + `GuiComponent`.
7. `HordaEvents`: nombres de eventos (`EntityJoinLevelEvent`, `ChunkWatchEvent.Sent`, `CanPlayerSleepEvent`...).

## Otro modloader

### Forge 1.20.1
- `@Mod` con `FMLJavaModLoadingContext`; eventos en `MinecraftForge.EVENT_BUS` (mismos nombres casi todos).
- Red: `SimpleChannel` con `NetworkRegistry.ChannelBuilder` y `acceptedVersions(v -> true)` para que siga siendo opcional en el cliente.
- Ítems con NBT (ver punto 3 de arriba); encantamientos con `EnchantmentHelper.setEnchantments`.
- Config screen: `ConfigScreenHandler.ConfigScreenFactory` en `ModLoadingContext.registerExtensionPoint`.
- `HordaData` (SavedData): `computeIfAbsent(load, create, name)` sin `Factory`.

### Fabric
- Entrada: `ModInitializer` (servidor) + `ClientModInitializer` (`HordeScreen`, Mod Menu con `ModMenuApi` para el botón Config).
- Ticks: `ServerTickEvents.END_SERVER_TICK` → `HordeManager.tick`.
- Comandos: `CommandRegistrationCallback.EVENT`.
- Red (1.20.5+): `PayloadTypeRegistry.playC2S()/playS2C()` reutilizando los mismos records de `HordaNet`.
- Eventos de entidades/bloques usados en `HordaEvents`: muerte y drops (`ServerLivingEntityEvents.AFTER_DEATH` + mixin a `dropAllDeathLoot`),
  explosiones (mixin a `Explosion.finalizeExplosion` o `ExplosionEvent` de Fabric API si existe), sueño (`EntitySleepEvents.ALLOW_SLEEPING`),
  chunk enviado (`ServerChunkEvents` + mixin a `ChunkMap.playerLoadedChunk`).
- night-config no viene con Fabric: añadirlo con `include` (jar-in-jar) o cambiar `HordaConfig` a un parser TOML propio (solo usa tablas, listas, números, texto y booleanos).

## Integraciones opcionales
- **ScorchedGuns**: no hay código; se usa la etiqueta `scguns:GunnerChecked` (para que no reparta armas al azar) y su propio evento de equipar.
- **TACZ**: `compat/TaczCompat` por reflexión (`IGunOperator`); si cambia su API, solo se toca ese archivo.
- **Cualquier mod**: las IDs de entidades, ítems, efectos y encantamientos se leen del registro, así que funcionan sin código extra.

## Rendimiento (por qué es ligero)
- La IA extra de cada mob piensa 1 vez cada 10 ticks, escalonada por id.
- La aparición va de 2 en 2 por segundo; el cap (maxspawn) limita mobs vivos + en cola.
- Los presets de la orquesta se leen una vez y se cachean (se refrescan cada 10 s).
- El GUI cachea por fotograma las comprobaciones de "sin guardar" y la búsqueda de bloques.
- Los biomas del cielo rojo se generan una vez; el cambio de color va por pasos.
