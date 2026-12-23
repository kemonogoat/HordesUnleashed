# Cambios

Solo las versiones 2.3.0, 2.8.1 y 2.8.2 tienen commit propio; las demás fueron versiones de trabajo.

## 2.8.2 (2026-12-23)
- Corregido: un cofre alcanzado por una explosión de la horda perdía su contenido.
- Corregido: las explosiones de la horda soltaban los bloques como ítems y después se restauraban, así que se duplicaban.
- Corregido: en una instalación nueva, la horda de ejemplo "La Noche Roja" quedaba sin aplicar y sin tramos.
- Un bloque o cofre que un jugador coloca en un hueco se le devuelve con su contenido; los cofres dobles se conservan.
- Rendimiento: los enemigos lejanos exploran menos al buscar camino y las raids ya no se releen del disco cada 10 s.

## 2.8.1 (2026-12-06)
- Las oleadas esperan si nadie está en supervivencia, y las apariciones fallidas se reintentan.
- La distancia de aparición se ajusta a la distancia de simulación.
- Aparición constante de 3 mobs por segundo.
- Equipo al azar opcional en cada raid.

## 2.8.0
- El ambiente deja de teñir agua y plantas.
- Las raids sueltas se pueden aplicar directamente.
- Canción global del apocalipsis y comando `/horda siguiente`.

## 2.7.0
- El mod vuelve a ser opcional en el cliente.
- Música `.ogg` subida desde el editor.

## 2.6.0
- El ambiente pasa al cliente y se elimina el cielo por biomas falsos (`SkyFx`).

## 2.5.0
- Las oleadas de cada tramo se limitan a las que caben en la noche.

## 2.4.0
- Nueva jerarquía: oleada, raid, horda y apocalipsis.
- Límite de mobs por jugador, brillo de los últimos mobs y reunión de jugadores en el apocalipsis.

## 2.3.0 (2026-11-28)
- Primera versión publicada. Paquete renombrado a `com.hordesunleashed`.
