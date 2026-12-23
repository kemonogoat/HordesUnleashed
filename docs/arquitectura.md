# Arquitectura

Código en `src/main/java/com/hordesunleashed/`. Todo ocurre en el **Overworld** y en el hilo del servidor; el cliente solo pone el editor, el ambiente y la música.

## Flujo de una horda
1. `HordaEvents` llama cada tick a `HordeManager.tick`.
2. Cada 10 ticks se mira el calendario: `planFor(día)` decide si toca horda o apocalipsis. Si coinciden, gana el apocalipsis. Sin una horda aplicada no hay noches de horda.
3. `slot(n)` traduce la oleada global `n` a su raid, su oleada dentro de la raid y su tramo.
4. `spawnWave` reparte los mobs entre los jugadores en supervivencia o aventura y los pone en cola.
5. Cada mob se anuncia 30 ticks con partículas y aparece con `HordeMobs.spawnAt` (3 por segundo, hasta 40 reintentos).
6. Al limpiar una oleada, la siguiente llega 1 s después (más el descanso, si lo hay).
7. Hay victoria cuando salieron todas las oleadas y no quedan mobs. Si no, la horda acaba a la hora de fin; el apocalipsis no tiene hora de fin.
8. Al terminar, `BlockRestorer.restoreAll` devuelve los bloques.

Si nadie está en supervivencia o aventura, las oleadas esperan.

**Límite de mobs (`maxspawn`):** se divide entre los jugadores; en el apocalipsis es común y vale el doble.

**Apocalipsis:** avisa 1 minuto antes, reúne a los jugadores con el grupo más grande (si `reunir` está activo), mantiene tormenta y da a los mobs Resistencia I, Velocidad I y el doble de vida.

## Clases
| Clase | Función |
|---|---|
| `HordaMod` | Entrada: carga la configuración y registra red, eventos y cliente |
| `HordaConfig` | Modelo de datos y lectura/escritura TOML (night-config). `C` es la configuración activa |
| `HordaStore` | Archivos: guardar, renombrar, borrar, aplicar, exportar y validar |
| `HordaData` | Estado de la horda en curso, bloques y entidades por restaurar (`SavedData` "horda") |
| `HordeManager` | Calendario, oleadas, cola de aparición, barra, avisos, presagios y apocalipsis |
| `HordeMobs` | Aparición, elección por peso, IA y registro de mobs vivos |
| `HordeEquip` | Ítems con la sintaxis de `/give`, equipo al azar, encantamientos y efectos |
| `BlockRestorer` | Guarda cada bloque antes de romperlo y lo restaura |
| `HordaEvents` | Eventos de NeoForge: drops, explosiones, dormir, daño, sesiones |
| `HordaNet` | Paquetes |
| `HordaMusic` | Canciones `.ogg`: recepción, almacén y envío por trozos |
| `HordaCommands` | `/horda` |
| `client/HordeScreen` | Editor |
| `client/ClientSky`, `SpawnGlow` | Ambiente y brillo de aparición |
| `client/ClientMusic` | Descarga, caché y reproducción |
| `client/ClientHooks` | Botón de configuración y eventos del cliente |
| `compat/TaczCompat` | Disparo con armas de TACZ (reflexión) |
| `compat/ModWeapons` | Armas pesadas de Cataclysm y armas arrojadizas |
| `compat/WeaponSkills` | Habilidades de clic derecho mediante un jugador falso |
| `mixin/` | Color del cielo, luna, estrellas y rayos (solo cliente) |

## Restauración de bloques
`snapshot` guarda el bloque y su contenido; `markGone` lo marca como roto y lo vacía **justo antes** de quitarlo. Vaciarlo antes haría que el siguiente registro guardara un cofre vacío. Las explosiones pasan por `BlockRestorer.explode`, que quita los bloques sin soltar ítems.

## Archivos
| Ruta | Contenido |
|---|---|
| `config/hordesunleashed.toml` | Configuración global y copia de lo aplicado |
| `config/hordesunleashed_presets/*.toml` | Una raid por archivo |
| `config/hordesunleashed_presets/orquestas/*.toml` | Hordas y apocalipsis |
| `config/hordesunleashed_exports/` | Exportaciones |
| `config/hordesunleashed_music/` | Canciones del servidor (máx. 30 MB cada una) |
| `hordesunleashed_cache/` | Canciones descargadas (cliente) |

El mod escribe el TOML sin comentarios y no recarga los cambios hechos a mano mientras funciona. La versión comentada, útil como referencia, es [`hordesunleashed-default.toml`](../src/main/resources/hordesunleashed-default.toml).

Los ejemplos se copian una sola vez; lo recuerda el archivo `.ejemplos_2`. Para repartir ejemplos nuevos, subir ese número en `HordaStore.ensureDefaults`.

## Formato TOML
| Sección | Claves |
|---|---|
| `[horda]` | `on`, `cada`, `primer`, `inicio`, `fin`, `dormir`, `cargada`, `cargada_raid` |
| `[oleadas]` | `intervalo`, `mobs_inicio`, `mobs_final`, `maxspawn`, `distancia`, `habilidades`, `equipo_azar` |
| `[misc]` | `romper`, `por_tick`, `irrompibles`, `oscurecer`, `aviso`, `color`, `segundos`, `bossbar`, `snd_inicio`, `snd_oleada`, `victoria`, `snd_victoria`, `volumen` |
| `[raid_ambiente]` | `on`, `luna`, `cielo`, `niebla`, `particulas`, `estrellas`, `musica` |
| `[orquesta]` | `on`, `apocalipsis`, `inicio`, `fin`, `musica`, `etapas` |
| `[apocalipsis]` | `nombre`, `cada`, `primer`, `reunir`, `musica` |
| `[mob]` (se repite) | `entidad`, `armadura`, `arma`, `izq`, `efectos`, `encantamientos`, `peso`, `evo` |

- Los tiempos van en ticks (20 = 1 s) y las horas, en ticks del día (18000 = medianoche).
- `etapas`: `"desde-hasta:raid"` (`hasta` 0 = última oleada) o `"descanso:ticks"`.
- `inicio` y `fin` a -1 en `[orquesta]` usan los de `[horda]`.
- `armadura`: casco, pechera, pantalón y botas. `""` = vacío; `"*"` = lo que traiga el mob.
- `encantamientos`: `"power:II, punch:I"`; sin nivel, el máximo.
- Probabilidad de cada mob: `peso + evo × oleada`. Sin `peso` se usa la media.

## Red
Registro `"1"`, opcional. Las acciones del editor van en NBT comprimido.

| Sentido | Paquetes |
|---|---|
| Cliente → servidor | `Open`, `Action` (aplicar, guardar, borrar, renombrar), `MusicReq`, `MusicUp` |
| Servidor → cliente | `Data` (estado del editor), `Sky`, `MusicList`, `MusicChunk`, `SpawnMark` |

La música se identifica por su SHA-1 y viaja a un trozo por tick.

## IA de los mobs
Cada mob piensa una vez cada 10 ticks, escalonado por id. Reafirma su objetivo y, según el tipo, cava, salta, cambia de arma o usa armas de otros mods. Las etiquetas persistentes `horda_*` indican que es de la horda, su jugador, su oleada y si usa habilidades.

La distancia de aparición se reduce si la distancia de simulación del servidor es baja: fuera de ella los mobs quedarían congelados.

Cuando quedan 5 mobs o menos de una oleada y ninguno en cola, brillan.

## Editor
`HordeScreen` dibuja todo en modo inmediato: cada elemento dibujado registra su zona de clic. Hay capas para la ventana normal, el selector de entidades, las listas, el menú contextual y los diálogos. Pestañas: horda activa (con el creador de hordas), editor de raids y opciones. Sin mundo abierto trabaja sobre los archivos locales. Al cerrarlo conserva lo que no se guardó.

## Rendimiento
- Las raids de la horda se guardan en caché y se releen al guardarlas, renombrarlas, borrarlas o cambiar la configuración.
- Buscar camino es lo más caro. Los mobs a más de 24 bloques exploran menos (`setMaxVisitedNodesMultiplier`) y se repite la búsqueda con menos frecuencia (`HordeMobs.step`).
- `por_tick` limita los bloques rotos por tick en toda la horda.
- El editor calcula una vez por fotograma lo que es costoso.
