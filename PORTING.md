# Guía para portar

Base probada: **NeoForge 1.21.1, Java 21**. Los pasos para otras versiones son orientativos; ninguno se ha compilado.

## Orden recomendado
1. Actualizar `build.gradle` y `neoforge.mods.toml` (versiones de Minecraft y del modloader).
2. Compilar primero la lógica: `HordaConfig` y `HordaStore`.
3. Seguir con `HordaData`, `HordeEquip`, `HordeMobs`, `BlockRestorer` y `HordeManager`.
4. Conectar `HordaEvents`, `HordaCommands` y `HordaNet`. Aquí el servidor ya se puede probar con `/horda`.
5. Portar `client/HordeScreen`.
6. Dejar para el final los mixins, `ClientSky`, `SpawnGlow` y `ClientMusic`: son opcionales y son lo que más cambia.

## Dependencia de cada archivo
| Archivo | Cambio esperado | Motivo |
|---|---|---|
| `HordaConfig`, `HordaStore` | Casi nada | Lógica y archivos; usan night-config y la carpeta de configuración |
| `HordaCommands` | Poco | Brigadier |
| `HordaMusic` | Poco | Archivos y paquetes |
| `HordeManager` | Medio | Barra, partículas, clima, teletransporte |
| `HordeMobs` | Medio | Aparición, navegación, atributos |
| `BlockRestorer`, `HordaData` | Medio | NBT de bloques y `SavedData` |
| `HordeEquip` | **Alto** | Componentes de ítems y registro de encantamientos |
| `HordaEvents`, `HordaNet`, `HordaMod` | **Alto** | API del modloader |
| `client/HordeScreen` | **Alto** | `GuiGraphics` y dibujo de entidades |
| `client/ClientSky`, `SpawnGlow`, `mixin/` | **Alto** | Render interno de Minecraft |
| `compat/` | Según cada mod | Reflexión: si falla, se desactiva |

## Versiones más nuevas
- **1.21.2:** `MobSpawnType` pasa a `EntitySpawnReason`, `create` pide el motivo, `getMinBuildHeight` pasa a `getMinY` y el cielo se dibuja en `SkyRenderer` (rehacer los mixins de luna y estrellas).
- **1.21.5:** los getters de `CompoundTag` devuelven `Optional`, `SavedData` usa códecs, desaparecen clases como `SwordItem` y el render pasa a `RenderPipeline` (sin `VertexBuffer`).
- **1.21.6:** la interfaz se dibuja en dos fases y las matrices de `GuiGraphics` son 2D.
- **1.21.11:** `ResourceLocation` pasa a llamarse `Identifier`.

## Forge 1.20.1
- Java 17 y `mods.toml` en lugar de `neoforge.mods.toml`.
- Eventos en `MinecraftForge.EVENT_BUS`; el tick usa `TickEvent.ServerTickEvent` con fase.
- **Red:** `SimpleChannel`, aceptando cualquier versión para que siga siendo opcional.
- **Ítems:** NBT en vez de componentes (`HordeEquip.item` e `itemText`).
- **Encantamientos y efectos:** se usan directamente, no como `Holder`.
- `new ResourceLocation(a, b)` en lugar de `fromNamespaceAndPath`.
- `AttributeModifier` se identifica con UUID.
- `SavedData.computeIfAbsent(load, create, nombre)`, sin `Factory`.
- Pantalla de configuración: `ConfigScreenHandler.ConfigScreenFactory`.

## Fabric
| NeoForge | Fabric |
|---|---|
| `@Mod` | `ModInitializer` y `ClientModInitializer` |
| `ServerTickEvent` | `ServerTickEvents.END_SERVER_TICK` |
| `RegisterCommandsEvent` | `CommandRegistrationCallback` |
| Registro de paquetes | `PayloadTypeRegistry` con los mismos records; `ServerPlayNetworking.canSend` antes de enviar |
| `EntityJoinLevelEvent` / `EntityLeaveLevelEvent` | `ServerEntityEvents.ENTITY_LOAD` / `ENTITY_UNLOAD` |
| Entrada y salida de jugadores | `ServerPlayConnectionEvents` |
| `CanPlayerSleepEvent` | `EntitySleepEvents.ALLOW_SLEEPING` |
| Drops, explosiones, daño, proyectiles, `EntityMobGriefingEvent` | Sin equivalente completo: mixins |
| `FakePlayer` | `FakePlayer` de Fabric API |
| Botón de configuración | `ModMenuApi` (Mod Menu) |
| night-config | Incluirlo en el `.jar` con `include` |

## Integraciones
- **Scorched Guns:** sin código propio; la etiqueta `scguns:GunnerChecked` evita que reparta armas al azar.
- **TACZ:** `compat/TaczCompat`, por reflexión sobre `IGunOperator`.
- **Cataclysm y armas arrojadizas:** `compat/ModWeapons`, por id de ítem y de entidad.
- **Otros mods:** los mobs, ítems, efectos y encantamientos se leen del registro.

## Comprobación
Usar la lista mínima de [docs/desarrollo.md](docs/desarrollo.md#probar), en especial la entrada de un cliente sin el mod y la restauración de bloques.
