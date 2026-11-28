# Hordes Unleashed (NeoForge 1.21.1)

## Compilar
Requiere Java 21 (Gradle lo descarga solo si no está).
    ./gradlew build
El jar queda en build/libs/HordesUnleashed-1.21.1-<version>.jar -> carpeta mods/.

## Uso
- Todo se crea y se edita desde el juego, solo operadores: Mods > Hordes Unleashed > Config (o Mod Menu).
  - Horda activa: listas de hordas individuales y orquestadas (marca una y pulsa Aplicar) + creador de orquestas.
  - Editor: mobs de cada horda (equipo arrastrando del inventario, efectos, encantamientos, peso y evo).
  - Opciones: las de cada horda arriba, las globales abajo.
- Al Aplicar en un servidor, el cambio se guarda y se aplica en el servidor al momento.
- config/hordesunleashed.toml y config/hordesunleashed_presets/ son archivos internos (no hace falta tocarlos).
- Exportar/Importar (portapapeles) sirve para pasar hordas a otra persona o mundo.
- Opcional en el cliente: quien no tenga el mod puede entrar igual.
- Comandos (OP): /horda iniciar | apocalipsis | detener | oleada | info
- Los mobs de la horda van enfurecidos contra el jugador. Si llevan armas de ScorchedGuns o TACZ en la mano, las disparan.

## Portar a otra versión o modloader
Ver [PORTING.md](PORTING.md).
