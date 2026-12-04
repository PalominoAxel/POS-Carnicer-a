# Diseño de la base de datos

Motor: **H2 embebida en modo PostgreSQL** (el SQL funciona igual en PostgreSQL). Scripts: `db/schema.sql` (base) y `db/migrations/V2__caja_usuarios_ventas.sql`.

## Modelo entidad-relación (diseño lógico)

```mermaid
erDiagram
  USUARIOS ||--o{ VENTAS : registra
  USUARIOS ||--o{ COMPRAS : registra
  USUARIOS ||--o{ CAJA : abre
  USUARIOS ||--o{ CAJA : cierra
  CAJA ||--o{ VENTAS : agrupa
  CLIENTES ||--o{ VENTAS : compra
  VENTAS ||--|{ DETALLE_VENTAS : contiene
  VENTAS ||--|{ PAGOS : se_paga_con
  PRODUCTOS ||--o{ DETALLE_VENTAS : vendido_en
  PROVEEDORES ||--o{ COMPRAS : abastece
  COMPRAS ||--|{ DETALLE_COMPRAS : contiene
  PRODUCTOS ||--o{ DETALLE_COMPRAS : comprado_en
  USUARIOS { bigint id PK
    varchar username UK
    varchar password_hash
    varchar rol
    boolean activo
    int intentos_fallidos
    timestamp bloqueado_hasta
    timestamp ultimo_acceso }
  CAJA { bigint id PK
    bigint usuario_id FK
    timestamp fecha_apertura
    numeric monto_inicial
    timestamp fecha_cierre
    numeric monto_final
    numeric monto_esperado
    numeric diferencia
    bigint usuario_cierre_id FK
    varchar estado
    smallint marca_abierta UK }
  VENTAS { bigint id PK
    timestamp fecha
    bigint cliente_id FK
    bigint usuario_id FK
    bigint caja_id FK
    numeric subtotal
    numeric total
    numeric valor_venta
    numeric igv
    varchar tipo_comprobante
    varchar estado }
  DETALLE_VENTAS { bigint id PK
    bigint venta_id FK
    bigint producto_id FK
    varchar nombre_producto
    numeric peso_kg
    numeric precio_unitario
    numeric importe }
```

## Diseño físico (11 tablas)
`usuarios, clientes, productos, proveedores, ventas, detalle_ventas, pagos, compras, detalle_compras, caja, configuracion`. Dinero en `NUMERIC(10,2)`, pesos en `NUMERIC(10,3)` (nunca `FLOAT`). Claves primarias `BIGSERIAL`.

## Ajustes aplicados en V2 (qué estaba mal y cómo se corrigió)

| Tabla | Problema detectado | Corrección |
|---|---|---|
| **caja** | El cierre guardaba el efectivo *esperado* como si fuera el final: no había arqueo. Se podían tener varias cajas abiertas. Sin validación de montos. | Columnas `monto_esperado`, `diferencia`, `usuario_cierre_id`, `observaciones`, `estado`; índice único `marca_abierta` (solo una caja abierta); CHECK de montos, fechas y coherencia estado/fecha de cierre |
| **usuarios** | El bloqueo por intentos fallidos solo vivía en la memoria de la pantalla (se saltaba reiniciando la app). | `intentos_fallidos`, `bloqueado_hasta`, `ultimo_acceso`; lógica en `UsuarioService.autenticar` |
| **ventas** | No se sabía a qué caja pertenecía cada venta (el resumen se calculaba por fecha, mezclando turnos). `cliente_id` nulo ocultaba ventas del historial. IGV recalculado cada vez. Sin anulación. | `caja_id` (FK), `cliente_id NOT NULL` (migra nulos al cliente "VTA PUBLICO"), `valor_venta` e `igv` guardados, `estado` + datos de anulación, índices por fecha/usuario/cliente/caja |
| **detalle_ventas** | Si se renombraba un producto, los comprobantes antiguos cambiaban. Aceptaba peso 0 o negativo. | `nombre_producto` histórico; CHECK `peso_kg > 0`, precios e importes `>= 0`; índices en FKs |
| **pagos / compras / productos** | Sin validación de montos ni índices. | CHECK de montos, fechas de lote coherentes, índices |

## Mejores prácticas aplicadas
- Integridad referencial con FK en todas las relaciones; `UNIQUE` en `username`, `codigo` y documentos.
- Restricciones CHECK en la base, no solo en la aplicación (defensa en profundidad).
- Índices en las columnas de FK y de fecha usadas por los reportes.
- Toda escritura compuesta (venta, compra, anulación) en una transacción con rollback.
- Migraciones versionadas e idempotentes; la versión se guarda en `configuracion.schema_version`.

## Errores comunes y cómo se evitan aquí
| Error común | Cómo se evita |
|---|---|
| Guardar dinero en `FLOAT` | `NUMERIC` y `BigDecimal` |
| Tablas sin FK ni índices | FK + índices en V2 |
| Datos derivados sin respaldo histórico (nombre de producto) | Copia histórica en `detalle_ventas` |
| Regla de negocio solo en la interfaz (una sola caja abierta) | Índice único en la BD |
| Borrar registros con historia | Usuarios se desactivan (`activo`), ventas se anulan (`estado`) |
| SQL concatenado con texto del usuario | Solo `PreparedStatement` |

## Consideraciones de seguridad
- Contraseñas con BCrypt (12 rondas); la columna nunca se muestra ni se registra en logs.
- Clave de recuperación del negocio con hash BCrypt (antes texto plano).
- Cuenta de aplicación con permisos mínimos (`POS_APP`: solo SELECT/INSERT/UPDATE/DELETE, sin DDL) en producción; ver `DESPLIEGUE_PIERO.md`.
- En producción el esquema lo prepara el administrador (`db.schema.initialize=false`): ejecutar `schema.sql` y las migraciones en orden.
- Respaldo cifrable y fuera del equipo (ver [09-operacion.md](09-operacion.md)).

## Límites conocidos
- `detalle_ventas` y `pagos` conservan `ON DELETE CASCADE` de la versión inicial; la aplicación nunca borra ventas (se anulan).
- La unicidad de `username` distingue mayúsculas; la aplicación busca sin distinguirlas.
