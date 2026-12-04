# Pruebas de software y de seguridad

## Pruebas de software
Ejecutar: `mvn test` (JUnit 5 + Mockito; cobertura con JaCoCo en `target/site/jacoco`).

| Clase de prueba | Qué comprueba |
|---|---|
| `VentaServiceTest` | Armado de venta, exigencia de caja abierta, pagos = total, anulación solo admin |
| `CajaServiceTest` | Apertura, arqueo con faltante, validación de montos, efectivo esperado |
| `UsuarioServiceTest` | Autorización de supervisor, cambio y reseteo de contraseña |
| `ReporteExcel*Test` | Generación de los reportes Excel |
| `SchemaMigrationTest` | `schema.sql` + migración V2 sobre H2 real: una sola caja abierta, CHECK, migración de datos antiguos, repetibilidad |
| `ProfilesConfigurationTest` | Perfiles dev/prod y permisos mínimos de la cuenta de aplicación |

## Pruebas de seguridad (OWASP Top 10)

| Riesgo | Prueba | Resultado esperado |
|---|---|---|
| A01 Control de acceso | `AccessControlRbacTest` | Cajero, inactivo o `null` no son administradores; admin degradado pierde poder de supervisor; cajero no anula ventas |
| A02 Fallos criptográficos | `CryptoBCryptSecurityTest`, `RecoveryKeySecurityTest` | Contraseñas y clave de recuperación con BCrypt; sin clave maestra en el código |
| A03 Inyección | Revisión: todo el acceso a datos usa `PreparedStatement` | Sin concatenación de entrada de usuario |
| A07 Fallos de autenticación | `LoginLockoutSecurityTest` | Bloqueo tras 4 fallos guardado en la BD; cuenta bloqueada rechaza hasta la clave correcta |
| A06 Componentes vulnerables | `mvn -Psecurity verify` (OWASP Dependency-Check), job `seguridad` del CI | Reporte HTML en `target/reporte-seguridad`; falla con CVSS ≥ 9 |
| A09 Registro y monitoreo | `logback.xml`, `/health`, `/prometheus`, `alertas.yml` | Eventos de venta, caja y errores registrados |

## Hallazgos corregidos en esta revisión

| Severidad | Hallazgo | Corrección |
|---|---|---|
| **Alta** | Clave maestra de soporte escrita en el código fuente (`ConfiguracionService`): cualquiera con el `.jar` podía saltarse el bloqueo de login y restablecer contraseñas | Eliminada; solo existe si se define `POS_SOPORTE_CLAVE`/`-Dpos.soporte.clave`, comparación en tiempo constante |
| **Alta** | Bloqueo por intentos solo en memoria de la pantalla | Persistido en `usuarios` y aplicado en `UsuarioService` |
| Media | Clave de recuperación guardada en texto plano | Hash BCrypt; las claves antiguas se migran al primer uso |
| Media | Pruebas "de seguridad" que probaban métodos copiados dentro del propio test | Reemplazadas por pruebas sobre los servicios reales |
| Baja | Clase `PosMonitoringServer` duplicada en `src/test` | Eliminada |

## Pendiente / recomendado
- Limitar los intentos de la clave de recuperación (hoy no tienen límite).
- Ejecutar el escaneo OWASP en CI con una clave NVD para evitar límites de la API.
- Evidencia: guardar el reporte HTML y la salida de `mvn test` en cada entrega.
