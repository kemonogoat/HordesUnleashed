# Pendientes

Estado de la versión 2.8.1.

## Sin confirmar
- **"La Noche Roja" vacía:** se informó de que el editor mostraba esta horda de ejemplo sin tramos, aunque su archivo tiene cuatro. Falta reproducirlo; empezar por `HordaStore.loadOrch` y la recepción de datos en `HordeScreen`.
- **Prueba completa:** no consta una partida que cubra todo lo añadido entre 2.4.0 y 2.8.1 (ambiente, música, apocalipsis, reparto entre varios jugadores, armas de mods).

## Limitaciones conocidas
- Varios mensajes del servidor están fijos en español en `HordeManager` y `HordaCommands`. Traducirlos exige enviar el texto ya resuelto a los clientes sin el mod.
- `/horda info` calcula la próxima fecha solo con el calendario global; no tiene en cuenta el apocalipsis.
- Las hordas solo funcionan en el Overworld.
- Los mixins visuales tienen `require = 0`: si otro mod cambia el cielo, el efecto puede faltar sin dar error.
