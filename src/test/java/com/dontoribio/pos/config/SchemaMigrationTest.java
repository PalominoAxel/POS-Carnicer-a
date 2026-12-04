package com.dontoribio.pos.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Ejecuta schema.sql + la migracion V2 sobre una base H2 en memoria (modo PostgreSQL, igual
 * que la app) para comprobar que el SQL es valido y que las reglas nuevas se cumplen
 * (una sola caja abierta, restricciones CHECK, migracion de datos antiguos).
 */
class SchemaMigrationTest {

    private Connection conn;

    @BeforeEach
    void abrir() throws Exception {
        conn = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
    }

    @AfterEach
    void cerrar() throws Exception {
        conn.close();
    }

    private void ejecutar(String recurso) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (InputStream in = getClass().getResourceAsStream(recurso)) {
            for (String linea : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (!linea.strip().startsWith("--")) {
                    sb.append(linea).append('\n');
                }
            }
        }
        try (Statement st = conn.createStatement()) {
            for (String s : sb.toString().split(";")) {
                if (!s.isBlank()) {
                    st.execute(s.strip());
                }
            }
        }
    }

    private void sql(String s) throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.execute(s);
        }
    }

    private long contar(String s) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private void usuarioBase() throws SQLException {
        sql("INSERT INTO usuarios (username, password_hash, nombre_completo, rol) VALUES ('u1', 'x', 'Uno', 'ADMINISTRADOR')");
    }

    @Test
    void esquemaYMigracionSeAplicanSinErrores() throws Exception {
        ejecutar("/db/schema.sql");
        ejecutar("/db/migrations/V2__caja_usuarios_ventas.sql");
        assertEquals(0, contar("SELECT COUNT(*) FROM caja"));
    }

    @Test
    void soloPuedeHaberUnaCajaAbierta() throws Exception {
        ejecutar("/db/schema.sql");
        ejecutar("/db/migrations/V2__caja_usuarios_ventas.sql");
        usuarioBase();
        String abrir = "INSERT INTO caja (usuario_id, monto_inicial, estado, marca_abierta) VALUES (1, 10, 'ABIERTA', 1)";
        sql(abrir);
        assertThrows(SQLException.class, () -> sql(abrir));
        sql("UPDATE caja SET estado = 'CERRADA', fecha_cierre = NOW(), marca_abierta = NULL");
        sql(abrir); // al cerrar la anterior se puede abrir otra
    }

    @Test
    void restriccionesRechazanDatosInvalidos() throws Exception {
        ejecutar("/db/schema.sql");
        ejecutar("/db/migrations/V2__caja_usuarios_ventas.sql");
        usuarioBase();
        assertThrows(SQLException.class, () -> sql(
                "INSERT INTO caja (usuario_id, monto_inicial, estado, marca_abierta) VALUES (1, -5, 'ABIERTA', 1)"));
        // La migracion ya crea el cliente generico "VTA PUBLICO" (id 1).
        assertEquals(1, contar("SELECT COUNT(*) FROM clientes WHERE documento = '00000000'"));
        sql("INSERT INTO productos (codigo, nombre, precio_kg_minorista, precio_kg_mayorista) VALUES ('P1', 'Prod', 10, 9)");
        sql("INSERT INTO ventas (cliente_id, usuario_id, subtotal, total) VALUES (1, 1, 10, 10)");
        assertThrows(SQLException.class, () -> sql(
                "INSERT INTO detalle_ventas (venta_id, producto_id, peso_kg, precio_unitario, importe) VALUES (1, 1, 0, 10, 0)"));
        assertThrows(SQLException.class, () -> sql(
                "INSERT INTO pagos (venta_id, metodo_pago, monto) VALUES (1, 'EFECTIVO', 0)"));
        assertThrows(SQLException.class, () -> sql(
                "INSERT INTO ventas (cliente_id, usuario_id, subtotal, total, estado) VALUES (1, 1, 10, 10, 'RARA')"));
    }

    @Test
    void migracionArreglaDatosAntiguos() throws Exception {
        ejecutar("/db/schema.sql"); // estado de una instalacion anterior (V1)
        usuarioBase();
        sql("INSERT INTO caja (usuario_id, fecha_apertura, monto_inicial) VALUES (1, TIMESTAMP '2026-01-01 08:00:00', 10)");
        sql("INSERT INTO caja (usuario_id, fecha_apertura, monto_inicial) VALUES (1, TIMESTAMP '2026-01-02 08:00:00', 20)");
        sql("INSERT INTO productos (codigo, nombre, precio_kg_minorista, precio_kg_mayorista) VALUES ('P1', 'Prod', 10, 9)");
        sql("INSERT INTO ventas (cliente_id, usuario_id, subtotal, total, fecha) VALUES (NULL, 1, 118, 118, TIMESTAMP '2026-01-02 09:00:00')");
        sql("INSERT INTO detalle_ventas (venta_id, producto_id, peso_kg, precio_unitario, importe) VALUES (1, 1, 1, 118, 118)");

        ejecutar("/db/migrations/V2__caja_usuarios_ventas.sql");

        assertEquals(1, contar("SELECT COUNT(*) FROM caja WHERE estado = 'ABIERTA'"));
        assertEquals(2, contar("SELECT id FROM caja WHERE estado = 'ABIERTA'"));
        assertEquals(2, contar("SELECT caja_id FROM ventas WHERE id = 1"));
        assertEquals(1, contar("SELECT COUNT(*) FROM ventas v JOIN clientes c ON c.id = v.cliente_id WHERE c.documento = '00000000'"));
        assertEquals(100, contar("SELECT CAST(valor_venta AS INT) FROM ventas WHERE id = 1"));
        assertEquals(18, contar("SELECT CAST(igv AS INT) FROM ventas WHERE id = 1"));
        assertEquals(1, contar("SELECT COUNT(*) FROM detalle_ventas WHERE nombre_producto = 'Prod'"));
    }

    @Test
    void migracionEsRepetibleSinFallar() throws Exception {
        ejecutar("/db/schema.sql");
        ejecutar("/db/migrations/V2__caja_usuarios_ventas.sql");
        ejecutar("/db/migrations/V2__caja_usuarios_ventas.sql");
    }
}