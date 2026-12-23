# Hordes Unleashed: guía para continuar el proyecto

Mod de **NeoForge 1.21.1** (Java 21) que lanza hordas de enemigos por días de juego. Las hordas se crean con un editor dentro del juego. Id del mod: `hordesunleashed`; paquete: `com.hordesunleashed`.

## Qué leer
| Para… | Documento |
|---|---|
| Usar el mod | [README.md](README.md) |
| Entender el código | [docs/arquitectura.md](docs/arquitectura.md) |
| Compilar, probar y publicar | [docs/desarrollo.md](docs/desarrollo.md) |
| Portar a otra versión o modloader | [PORTING.md](PORTING.md) |
| Saber qué falta o no está probado | [docs/pendientes.md](docs/pendientes.md) |
| Ver los cambios por versión | [CHANGELOG.md](CHANGELOG.md) |

Si un documento contradice al código, vale el código; corregir el documento.

## Vocabulario
**Oleada** < **raid** (grupo de mobs con sus opciones) < **horda** (línea de tiempo de raids y descansos) < **apocalipsis** (horda especial con calendario propio).

El código conserva nombres antiguos: `preset` = raid; `orquesta`, `orch` y `etapas` = horda y sus tramos.

## Reglas que no se deben romper
1. **Opcional en el cliente.** Se puede entrar sin el mod. Los paquetes son `optional()` y todo envío al cliente comprueba antes que tenga el canal.
2. **El servidor manda.** Los permisos (operador, nivel 2) se comprueban en el servidor, no solo en el editor.
3. **Sin dependencias obligatorias.** Los otros mods se usan por registro, etiquetas o reflexión; si faltan, no pasa nada.
4. **Todo lo roto por la horda se restaura.** Cualquier forma nueva de romper bloques debe pasar por `BlockRestorer`.
5. **El ambiente no tiñe el terreno:** solo cielo, niebla, luna, estrellas y partículas.
6. **El TOML lo escribe el mod.** Una clave nueva se añade a la vez en la lectura (`parse`), la escritura (`toToml`), la copia (`copy`) y el editor.
7. **Mixins con el descriptor completo** y `require = 0`: NeoForge añade sobrecargas a métodos de vanilla, y un fallo visual no debe impedir el arranque.
8. **Los idiomas se generan** con `tools/lang.py`; no editar los JSON a mano.

## Dónde tocar
| Cambio | Archivo |
|---|---|
| Calendario, oleadas, victoria, apocalipsis | `HordeManager` |
| Aparición e IA de los mobs | `HordeMobs` |
| Equipo, encantamientos, efectos | `HordeEquip` |
| Opción nueva | `HordaConfig` + `client/HordeScreen` + `tools/lang.py` |
| Raids, hordas y ejemplos en disco | `HordaStore`, `resources/defaults/` |
| Paquetes | `HordaNet` |
| Reglas del mundo (drops, explosiones, dormir) | `HordaEvents` |
| Cielo, niebla, estrellas, rayos | `client/ClientSky`, `mixin/` |
| Música | `HordaMusic` (servidor), `client/ClientMusic` |
| Armas de otros mods | `compat/` |

## Ciclo de trabajo
1. `git fetch` y revisar si hay cambios remotos.
2. Cambiar el código y, si procede, los idiomas.
3. `./gradlew build` y prueba en el juego ([docs/desarrollo.md](docs/desarrollo.md)).
4. Actualizar `CHANGELOG.md` y los documentos afectados.
