# Hordes Unleashed

Mod para **NeoForge 1.21.1** que añade hordas de enemigos por días de juego, con oleadas progresivas, un modo apocalipsis y un editor integrado.

## Conceptos
| Nivel | Qué es |
|---|---|
| **Oleada** | Un grupo de enemigos que aparece a la vez |
| **Raid** | Lista de enemigos con sus opciones, su ambiente y su música |
| **Horda** | Línea de tiempo que encadena raids y descansos |
| **Apocalipsis** | Horda especial con calendario propio y sin hora de fin |

## Características
- **Calendario** por días, con presagios la mañana anterior a la noche de horda.
- **Oleadas progresivas:** limpiar una adelanta la siguiente, y la mezcla de enemigos evoluciona.
- **Bloques restaurados:** los enemigos cavan y rompen; al terminar, todo vuelve a su sitio.
- **Ambiente por raid:** luna, cielo, niebla, estrellas, partículas y música `.ogg`.
- **Apocalipsis:** reúne a los jugadores, con tormenta constante y enemigos reforzados.
- **Otros mods:** acepta sus mobs, ítems y efectos. Los enemigos usan armas de TACZ, Scorched Guns y Cataclysm.
- **Opcional en el cliente:** sin el mod se puede entrar; solo faltan el editor, el ambiente y la música.

## Primeros pasos
1. Instalar el `.jar` en la carpeta `mods/` del servidor o de la partida local. Para usar el editor, también en el cliente.
2. Abrir **Mods → Hordes Unleashed → Config** (requiere ser operador).
3. En la pestaña **Horda activa**, elegir una raid o una horda y pulsar **Aplicar**.
4. Probarla con `/horda siguiente`.

Incluye tres raids (Los Caídos, La Plaga, Asalto Illager) y una horda (La Noche Roja) de ejemplo.

## Editor
- **Horda activa:** qué horda y qué apocalipsis están aplicados, y el creador de hordas.
- **Editor de raids:** enemigos, equipo (arrastrando desde el inventario), efectos, encantamientos, peso y evolución.
- **Opciones:** ajustes de cada raid y globales.

Los cambios se aplican al momento. Las raids y hordas se comparten por el portapapeles.

## Comandos
Requieren ser operador.

| Comando | Acción |
|---|---|
| `/horda iniciar` | Inicia la horda aplicada |
| `/horda siguiente` | Lanza ya la próxima programada |
| `/horda apocalipsis` | Inicia el apocalipsis aplicado |
| `/horda oleada` | Adelanta la siguiente oleada |
| `/horda info` | Muestra el estado |
| `/horda detener` | Termina la horda |

## Configuración
La gestiona el editor en `config/hordesunleashed.toml` y `config/hordesunleashed_presets/`; no hace falta editarla a mano. Formato en [docs/arquitectura.md](docs/arquitectura.md#formato-toml).

## Desarrollo
```
./gradlew build
```

- [AGENTS.md](AGENTS.md): punto de entrada para continuar el proyecto.
- [docs/arquitectura.md](docs/arquitectura.md): cómo funciona.
- [docs/desarrollo.md](docs/desarrollo.md): compilar, probar y publicar.
- [PORTING.md](PORTING.md): otras versiones y modloaders.
- [docs/pendientes.md](docs/pendientes.md) · [CHANGELOG.md](CHANGELOG.md)

## Licencia
[Apache License 2.0](LICENSE). El software se proporciona «tal cual», sin garantías de ningún tipo.
