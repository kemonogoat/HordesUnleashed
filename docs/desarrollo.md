# Desarrollo

## Compilar
Gradle se ejecuta con JDK 17 o posterior; descarga el JDK 21 que usa el mod.

```
./gradlew build
```

Resultado: `build/libs/HordesUnleashed-1.21.1-<versión>.jar`. Gradle puede usar 2 GB de memoria; con poca RAM, cerrar antes Minecraft y añadir `--no-daemon`.

## Probar
No hay pruebas automáticas. `./gradlew runServer` abre un servidor en `run/` (hay que aceptar `eula.txt`). Para el editor y el ambiente hace falta un cliente con el `.jar` en `mods/`.

| Comando | Uso |
|---|---|
| `/horda siguiente` | Lanza ya la próxima programada, sin alterar el calendario |
| `/horda iniciar` | Inicia la horda aplicada |
| `/horda oleada` | Adelanta la siguiente oleada |
| `/horda apocalipsis` | Inicia el apocalipsis aplicado, con su aviso de 1 minuto |
| `/horda info` | Muestra el estado |
| `/horda detener` | Termina y restaura los bloques |

Lista mínima antes de publicar:
1. El servidor arranca sin errores de mixins ni de red.
2. Entra un cliente con el mod y otro sin él.
3. Una horda empieza, avanza, termina y devuelve los bloques.
4. Cerrar el mundo a mitad de horda y volver a abrirlo no pierde bloques.
5. El editor guarda, aplica y muestra lo mismo al reabrirse.

## Idiomas
Los textos están en `tools/lang.py` (inglés y español):

```
python3 -I tools/lang.py
```

Escribe `en_us` y siete variantes de `es_*`. El único marcador permitido es `%s`; cualquier otro `%` detiene el script. `tools/icon.py` genera el logotipo.

## Publicar
1. Subir la versión en **dos sitios**: `build.gradle` y `src/main/resources/META-INF/neoforge.mods.toml`.
2. Actualizar `CHANGELOG.md`.
3. Compilar y probar.
4. Commit y push a `main`.
5. `gh release create v<versión> build/libs/HordesUnleashed-1.21.1-<versión>.jar`.

## Estilo
- Comentarios y documentos en español, breves e impersonales.
- Textos de la interfaz cortos y siempre traducidos.
- Mensaje de commit: qué cambia, terminado en `— Ender`.
