-- V2: ajuste del modelo de datos (caja, usuarios, ventas, detalle_ventas y restricciones generales).
-- Se aplica una sola vez por instalacion (ver SchemaInitializer: version guardada en "configuracion").
-- Compatible con H2 (modo PostgreSQL) y con PostgreSQL.
-- Las sentencias "ADD CONSTRAINT" se toleran si fallan (datos antiguos que no las cumplan): se avisa
-- en el log y la migracion continua. Todo lo demas debe terminar bien.

-- ======================= USUARIOS: bloqueo de login persistente =======================
-- Antes el contador de intentos vivia solo en memoria de la pantalla de login (se reiniciaba
-- cerrando y abriendo la app). Ahora se guarda en la base de datos.
ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS intentos_fallidos INT NOT NULL DEFAULT 0;
ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS bloqueado_hasta TIMESTAMP;
ALTER TABLE usuarios ADD COLUMN IF NOT EXISTS ultimo_acceso TIMESTAMP;
ALTER TABLE usuarios DROP CONSTRAINT IF EXISTS ck_usuarios_intentos;
ALTER TABLE usuarios ADD CONSTRAINT ck_usuarios_intentos CHECK (intentos_fallidos >= 0);

-- ======================= CAJA: estado, arqueo y una sola caja abierta =======================
ALTER TABLE caja ADD COLUMN IF NOT EXISTS estado VARCHAR(10) NOT NULL DEFAULT 'ABIERTA';
ALTER TABLE caja ADD COLUMN IF NOT EXISTS monto_esperado NUMERIC(10, 2);
ALTER TABLE caja ADD COLUMN IF NOT EXISTS diferencia NUMERIC(10, 2);
ALTER TABLE caja ADD COLUMN IF NOT EXISTS usuario_cierre_id BIGINT;
ALTER TABLE caja ADD COLUMN IF NOT EXISTS observaciones VARCHAR(255);
-- 1 mientras la caja esta abierta, NULL al cerrarla. El indice UNICO sobre esta columna garantiza
-- en la propia base de datos que solo puede existir una caja abierta (los NULL no cuentan).
ALTER TABLE caja ADD COLUMN IF NOT EXISTS marca_abierta SMALLINT;

-- Cajas ya cerradas
UPDATE caja SET estado = 'CERRADA' WHERE fecha_cierre IS NOT NULL;
-- Cajas "huerfanas": si hay varias abiertas, se cierran las antiguas y queda abierta la mas reciente.
UPDATE caja SET fecha_cierre = fecha_apertura, monto_final = monto_inicial, monto_esperado = monto_inicial,
    diferencia = 0, estado = 'CERRADA', observaciones = 'Cierre automatico por migracion (caja huerfana)'
WHERE fecha_cierre IS NULL AND id < (SELECT MAX(c2.id) FROM caja c2 WHERE c2.fecha_cierre IS NULL);
UPDATE caja SET marca_abierta = 1 WHERE fecha_cierre IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS ux_caja_una_abierta ON caja (marca_abierta);
CREATE INDEX IF NOT EXISTS ix_caja_usuario ON caja (usuario_id);
CREATE INDEX IF NOT EXISTS ix_caja_apertura ON caja (fecha_apertura);

ALTER TABLE caja DROP CONSTRAINT IF EXISTS fk_caja_usuario_cierre;
ALTER TABLE caja ADD CONSTRAINT fk_caja_usuario_cierre FOREIGN KEY (usuario_cierre_id) REFERENCES usuarios (id);
ALTER TABLE caja DROP CONSTRAINT IF EXISTS ck_caja_estado;
ALTER TABLE caja ADD CONSTRAINT ck_caja_estado CHECK (estado IN ('ABIERTA', 'CERRADA'));
ALTER TABLE caja DROP CONSTRAINT IF EXISTS ck_caja_montos;
ALTER TABLE caja ADD CONSTRAINT ck_caja_montos CHECK (monto_inicial >= 0 AND (monto_final IS NULL OR monto_final >= 0));
ALTER TABLE caja DROP CONSTRAINT IF EXISTS ck_caja_fechas;
ALTER TABLE caja ADD CONSTRAINT ck_caja_fechas CHECK (fecha_cierre IS NULL OR fecha_cierre >= fecha_apertura);
ALTER TABLE caja DROP CONSTRAINT IF EXISTS ck_caja_coherencia;
ALTER TABLE caja ADD CONSTRAINT ck_caja_coherencia CHECK (
    (estado = 'ABIERTA' AND fecha_cierre IS NULL) OR (estado = 'CERRADA' AND fecha_cierre IS NOT NULL));

-- ======================= VENTAS: caja, estado, IGV persistido, cliente obligatorio =======================
ALTER TABLE ventas ADD COLUMN IF NOT EXISTS caja_id BIGINT;
ALTER TABLE ventas ADD COLUMN IF NOT EXISTS estado VARCHAR(10) NOT NULL DEFAULT 'EMITIDA';
ALTER TABLE ventas ADD COLUMN IF NOT EXISTS valor_venta NUMERIC(10, 2);
ALTER TABLE ventas ADD COLUMN IF NOT EXISTS igv NUMERIC(10, 2);
ALTER TABLE ventas ADD COLUMN IF NOT EXISTS fecha_anulacion TIMESTAMP;
ALTER TABLE ventas ADD COLUMN IF NOT EXISTS usuario_anulacion_id BIGINT;
ALTER TABLE ventas ADD COLUMN IF NOT EXISTS motivo_anulacion VARCHAR(200);

-- Ventas antiguas sin cliente: se asignan al cliente generico "VTA PUBLICO" (documento 00000000),
-- porque el DAO siempre exige cliente y el historial las ocultaba (JOIN interno).
INSERT INTO clientes (tipo_cliente, nombre_razon_social, documento)
SELECT 'MINORISTA', 'VTA PUBLICO', '00000000'
WHERE NOT EXISTS (SELECT 1 FROM clientes WHERE documento = '00000000');
UPDATE ventas SET cliente_id = (SELECT MIN(id) FROM clientes WHERE documento = '00000000') WHERE cliente_id IS NULL;
ALTER TABLE ventas ALTER COLUMN cliente_id SET NOT NULL;

-- Desglose de IGV (18%) de ventas antiguas, calculado igual que Venta.getValorVenta()/getIgv().
UPDATE ventas SET valor_venta = ROUND(total / 1.18, 2) WHERE valor_venta IS NULL;
UPDATE ventas SET igv = total - valor_venta WHERE igv IS NULL;
-- Vincular ventas antiguas con la caja que estaba abierta cuando se hicieron.
UPDATE ventas SET caja_id = (
    SELECT c.id FROM caja c
    WHERE ventas.fecha >= c.fecha_apertura AND (c.fecha_cierre IS NULL OR ventas.fecha <= c.fecha_cierre)
    ORDER BY c.fecha_apertura DESC LIMIT 1)
WHERE caja_id IS NULL;

CREATE INDEX IF NOT EXISTS ix_ventas_fecha ON ventas (fecha);
CREATE INDEX IF NOT EXISTS ix_ventas_usuario ON ventas (usuario_id);
CREATE INDEX IF NOT EXISTS ix_ventas_cliente ON ventas (cliente_id);
CREATE INDEX IF NOT EXISTS ix_ventas_caja ON ventas (caja_id);

ALTER TABLE ventas DROP CONSTRAINT IF EXISTS fk_ventas_caja;
ALTER TABLE ventas ADD CONSTRAINT fk_ventas_caja FOREIGN KEY (caja_id) REFERENCES caja (id);
ALTER TABLE ventas DROP CONSTRAINT IF EXISTS fk_ventas_usuario_anulacion;
ALTER TABLE ventas ADD CONSTRAINT fk_ventas_usuario_anulacion FOREIGN KEY (usuario_anulacion_id) REFERENCES usuarios (id);
ALTER TABLE ventas DROP CONSTRAINT IF EXISTS ck_ventas_estado;
ALTER TABLE ventas ADD CONSTRAINT ck_ventas_estado CHECK (estado IN ('EMITIDA', 'ANULADA'));
ALTER TABLE ventas DROP CONSTRAINT IF EXISTS ck_ventas_montos;
ALTER TABLE ventas ADD CONSTRAINT ck_ventas_montos CHECK (subtotal >= 0 AND total >= 0);

-- ======================= DETALLE_VENTAS: integridad y nombre historico =======================
-- El nombre del producto se copia al vender: si despues se renombra el producto, los
-- comprobantes antiguos siguen mostrando lo que realmente se vendio.
ALTER TABLE detalle_ventas ADD COLUMN IF NOT EXISTS nombre_producto VARCHAR(150);
UPDATE detalle_ventas SET nombre_producto = (SELECT p.nombre FROM productos p WHERE p.id = detalle_ventas.producto_id)
WHERE nombre_producto IS NULL;

CREATE INDEX IF NOT EXISTS ix_detalle_ventas_venta ON detalle_ventas (venta_id);
CREATE INDEX IF NOT EXISTS ix_detalle_ventas_producto ON detalle_ventas (producto_id);

ALTER TABLE detalle_ventas DROP CONSTRAINT IF EXISTS ck_detalle_ventas_valores;
ALTER TABLE detalle_ventas ADD CONSTRAINT ck_detalle_ventas_valores CHECK (peso_kg > 0 AND precio_unitario >= 0 AND importe >= 0);

-- ======================= PAGOS, COMPRAS Y PRODUCTOS: restricciones e indices =======================
CREATE INDEX IF NOT EXISTS ix_pagos_venta ON pagos (venta_id);
ALTER TABLE pagos DROP CONSTRAINT IF EXISTS ck_pagos_monto;
ALTER TABLE pagos ADD CONSTRAINT ck_pagos_monto CHECK (monto > 0);

CREATE INDEX IF NOT EXISTS ix_compras_fecha ON compras (fecha);
CREATE INDEX IF NOT EXISTS ix_compras_proveedor ON compras (proveedor_id);
CREATE INDEX IF NOT EXISTS ix_detalle_compras_compra ON detalle_compras (compra_id);
CREATE INDEX IF NOT EXISTS ix_detalle_compras_producto ON detalle_compras (producto_id);
ALTER TABLE compras DROP CONSTRAINT IF EXISTS ck_compras_total;
ALTER TABLE compras ADD CONSTRAINT ck_compras_total CHECK (total >= 0);
ALTER TABLE detalle_compras DROP CONSTRAINT IF EXISTS ck_detalle_compras_valores;
ALTER TABLE detalle_compras ADD CONSTRAINT ck_detalle_compras_valores CHECK (peso_kg > 0 AND costo_unitario >= 0 AND importe >= 0);
ALTER TABLE detalle_compras DROP CONSTRAINT IF EXISTS ck_detalle_compras_fechas;
ALTER TABLE detalle_compras ADD CONSTRAINT ck_detalle_compras_fechas CHECK (
    fecha_produccion IS NULL OR fecha_vencimiento IS NULL OR fecha_vencimiento >= fecha_produccion);

ALTER TABLE productos DROP CONSTRAINT IF EXISTS ck_productos_precios;
ALTER TABLE productos ADD CONSTRAINT ck_productos_precios CHECK (precio_kg_minorista >= 0 AND precio_kg_mayorista >= 0);
