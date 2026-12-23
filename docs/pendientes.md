# Pendientes

Estado de la versión 2.8.2.

## Sin confirmar
- **Parte visual:** no consta una prueba del ambiente, la música y el editor en un cliente. Lo del servidor se comprobó con jugadores simulados.
- **Armas de otros mods:** sin prueba registrada con TACZ, Scorched Guns o Cataclysm desde 2.4.0.

## Limitaciones conocidas
- Varios mensajes del servidor están fijos en español en `HordeManager` y `HordaCommands`. Traducirlos exige enviar el texto ya resuelto a los clientes sin el mod.
- `/horda info` calcula la próxima fecha solo con el calendario global; no tiene en cuenta el apocalipsis.
- Las hordas solo funcionan en el Overworld.
- El agua que entra en un hueco puede quedarse al restaurar: solo se registran los bloques, no el aire.
- Los mixins visuales tienen `require = 0`: si otro mod cambia el cielo, el efecto puede faltar sin dar error.
