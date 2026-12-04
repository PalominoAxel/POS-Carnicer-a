# Despliegue, monitoreo y mantenimiento

## Despliegue con Maven
```bash
mvn clean package            # genera target/pos-dontoribio.jar (Maven Shade, incluye dependencias)
java -jar target/pos-dontoribio.jar
```
Instalador de Windows: `scripts/build-installer.ps1`. Perfiles `dev`/`prod`, variables `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` y cuenta de mínimo privilegio: `DESPLIEGUE_PIERO.md`. **En producción** ejecutar antes `schema.sql` y `db/migrations/*.sql` (el arranque `prod` no toca el esquema).

Clave maestra de soporte (opcional): definir `POS_SOPORTE_CLAVE` en el entorno del proceso.

## Plan de monitoreo

| Qué | Cómo | Umbral / alerta |
|---|---|---|
| Disponibilidad y BD | `GET http://localhost:8080/health` | `PosCaido` si `up == 0` por 30 s |
| Ventas | Contadores `pos_ventas_total` y `pos_ventas_errores_total` (ahora conectados a `VentaService`) | `ErroresEnCaja`: sin ventas con el POS activo |
| Reportes lentos | Histograma `pos_reporte_excel_seconds` (ahora medido en las exportaciones) | `ReporteExcelLento`: p95 > 3 s |
| JVM | Memoria, GC, hilos, CPU (Micrometer) | Revisar en Prometheus (`monitoring/consultas-promql.md`) |
| Logs | `logs/pos-dontoribio.log`, rotación 5 MB, 15 días | Revisar errores diarios |
| Salud del equipo | `scripts/salud-so.ps1` (CPU, RAM, disco, proceso Java, `/health`) | Disco libre < 10 % |

Prometheus: `monitoring/prometheus.yml` y `alertas.yml` (raíz del proyecto).

## Plan de mantenimiento

| Tarea | Frecuencia | Herramienta |
|---|---|---|
| Respaldo de la base | Diario 23:30 | `scripts/backup_bd.ps1` + `scripts/instalar_tarea_backup.ps1` (tarea programada de Windows, equivalente a cron) |
| Copia del respaldo fuera del equipo | Semanal | USB o nube (manual) |
| Prueba de restauración | Mensual | Restaurar un `.sql.zip` en un equipo de prueba |
| Limpieza de logs y respaldos antiguos | Automática (30 y 15 días) | Scripts y Logback |
| Actualización de dependencias y escaneo OWASP | Mensual | `mvn -Psecurity verify`, revisar CI |
| Actualización del sistema | Por versión | Instalador nuevo; el esquema se migra solo al abrir |
| Revisión de usuarios | Trimestral | Desactivar cuentas que ya no se usan |

## Restauración
```powershell
java -cp pos-dontoribio.jar org.h2.tools.RunScript -url "jdbc:h2:file:<ruta>/dontoribio" -user sa -script dontoribio_AAAA-MM-DD.sql.zip -options compression zip
```
(con el POS cerrado y sobre una base nueva o vacía).
