# Hordes Unleashed

Mod para **NeoForge 1.21.1** que añade un sistema de hordas progresivas basado en los días de juego: oleadas de enemigos cada vez más exigentes, hordas orquestadas que combinan varios tipos de enemigos y un modo apocalipsis. Todo el contenido se crea y se ajusta desde un editor integrado en el juego.

## Características

- **Hordas por días** con oleadas progresivas y evolución de los enemigos.
- **Orquestas:** combinaciones de varias hordas que se lanzan de forma coordinada, con su propio creador.
- **Modo apocalipsis** para partidas de máxima dificultad.
- **Editor integrado** (solo operadores): composición de cada horda, equipo de los enemigos arrastrando objetos desde el inventario, efectos, encantamientos, peso de aparición y evolución.
- **Aplicación inmediata:** los cambios se guardan y se aplican en el servidor al momento.
- **Exportación e importación** de hordas mediante el portapapeles, para compartirlas entre mundos o jugadores.
- Enemigos con agresividad total hacia los jugadores; si portan armas de **Scorched Guns** o **TACZ**, las utilizan.
- **Opcional en el cliente:** los jugadores sin el mod pueden conectarse igualmente.

## Uso

- Editor: **Mods → Hordes Unleashed → Config** (o desde Mod Menu).
  - **Horda activa:** selección de hordas individuales u orquestadas y creador de orquestas.
  - **Editor:** enemigos de cada horda y su equipo.
  - **Opciones:** ajustes por horda y ajustes globales.
- Comandos (operadores): `/horda iniciar | apocalipsis | detener | oleada | info`.
- `config/hordesunleashed.toml` y `config/hordesunleashed_presets/` los gestiona el propio mod; no requieren edición manual.

## Compilación

Requiere Java 21 (Gradle lo descarga automáticamente si no está disponible).

```
./gradlew build
```

El `.jar` se genera en `build/libs/HordesUnleashed-1.21.1-<versión>.jar`.

Para portar el mod a otra versión o modloader, consulta [PORTING.md](PORTING.md).

## Licencia

Distribuido bajo la [Apache License 2.0](LICENSE). El software se proporciona «tal cual», sin garantías de ningún tipo.
