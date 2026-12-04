package com.dontoribio.pos.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;

/**
 * Crea/actualiza las tablas (schema.sql) en cada arranque y siembra el catalogo inicial
 * (productos.sql) solo en el primer arranque de cada instalacion, para que el comprador
 * nunca tenga que correr SQL a mano (antes habia que ejecutar estos scripts por consola
 * contra Postgres). schema.sql es idempotente (CREATE TABLE IF NOT EXISTS, ALTER TABLE ADD
 * COLUMN IF NOT EXISTS) y se vuelve a correr siempre, para que una instalacion ya existente
 * tambien reciba tablas/columnas nuevas de una version mas reciente; productos.sql no lo es
 * (inserta filas) y solo corre si la tabla "usuarios" todavia no existia.
 */
public final class SchemaInitializer {

    private static final Logger LOG = LoggerFactory.getLogger(SchemaInitializer.class);

    /**
     * Imagenes por defecto de los cortes de mayor rotacion (ver
     * MainPOSController#CORTES_RAPIDOS), empaquetadas en el classpath bajo
     * src/main/resources/img/productos/. Se usa para completar instalaciones que ya
     * existian antes de que productos.sql incluyera imagen_path (ver backfillImagenes).
     */
    private static final Map<String, String> IMAGENES_POR_DEFECTO = Map.of(
            "CER-001", "img/productos/panceta de cerdo.JPG",
            "CER-002", "img/productos/chuleta de cerdo.JPG",
            "CER-003", "img/productos/pierna de cerdo.JPG",
            "CER-004", "img/productos/brazo de cerdo.JPG",
            "CER-006", "img/productos/cerdo entero.JPG",
            "RES-002", "img/productos/lomo fino.JPG"
    );

    private SchemaInitializer() {
    }

    /**
     * Prepara la base de datos y devuelve true si esta instalacion no tenia ningun usuario
     * todavia (base de datos nueva: hay que mostrar el asistente de configuracion inicial en
     * vez del login, ver MainApp#start). Una instalacion que ya tenia usuarios (de una
     * version anterior a este asistente) sigue yendo directo al login normalmente.
     */
    public static boolean inicializarSiFalta() {
        try (Connection conn = DatabaseConnection.getConnection()) {
            boolean primerArranque = !existeTabla(conn, "USUARIOS");

            if (!Boolean.parseBoolean(PropertiesLoader.get("db.schema.initialize", "true"))) {
                if (primerArranque) {
                    throw new SQLException("Produccion requiere el esquema preparado por el administrador");
                }
                return false;
            }
            ejecutarScript(conn, "/db/schema.sql");
            aplicarMigraciones(conn);
            if (primerArranque) {
                LOG.info("Primer arranque: sembrando el catalogo inicial de productos");
                ejecutarScript(conn, "/db/productos.sql");
            }
            backfillImagenesPorDefecto(conn);
            return primerArranque;
        } catch (SQLException | IOException e) {
            throw new RuntimeException("No se pudo preparar la base de datos en el primer arranque", e);
        }
    }

    /**
     * Completa imagen_path de instalaciones ya existentes (creadas antes de que
     * productos.sql incluyera esa columna), sin tocar nada si el producto ya tiene una
     * imagen asignada (propia o por defecto). Corre en cada arranque; es barato (solo
     * actualiza filas con imagen_path nulo) y seguro de repetir.
     */
    private static void backfillImagenesPorDefecto(Connection conn) throws SQLException {
        String sql = "UPDATE productos SET imagen_path = ? WHERE codigo = ? AND imagen_path IS NULL";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (Map.Entry<String, String> entrada : IMAGENES_POR_DEFECTO.entrySet()) {
                ps.setString(1, entrada.getValue());
                ps.setString(2, entrada.getKey());
                ps.executeUpdate();
            }
        }
    }

    /**
     * Migraciones versionadas (db/migrations/V{n}__*.sql). La version aplicada se guarda en la
     * tabla "configuracion" (clave schema_version), asi cada migracion corre una sola vez por
     * instalacion y las instalaciones antiguas reciben los cambios al actualizar el programa.
     */
    private static final String CLAVE_VERSION_ESQUEMA = "schema_version";
    private static final String[] MIGRACIONES = {"/db/migrations/V2__caja_usuarios_ventas.sql"};

    private static void aplicarMigraciones(Connection conn) throws SQLException, IOException {
        int versionActual = leerVersionEsquema(conn);
        for (int i = 0; i < MIGRACIONES.length; i++) {
            int version = i + 2; // V1 es schema.sql
            if (version <= versionActual) {
                continue;
            }
            LOG.info("Aplicando migracion de base de datos {}", MIGRACIONES[i]);
            ejecutarScript(conn, MIGRACIONES[i]);
            guardarVersionEsquema(conn, version);
        }
    }

    private static int leerVersionEsquema(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT valor FROM configuracion WHERE clave = ?")) {
            ps.setString(1, CLAVE_VERSION_ESQUEMA);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Integer.parseInt(rs.getString(1)) : 1;
            }
        }
    }

    private static void guardarVersionEsquema(Connection conn, int version) throws SQLException {
        try (PreparedStatement upd = conn.prepareStatement("UPDATE configuracion SET valor = ? WHERE clave = ?")) {
            upd.setString(1, String.valueOf(version));
            upd.setString(2, CLAVE_VERSION_ESQUEMA);
            if (upd.executeUpdate() > 0) {
                return;
            }
        }
        try (PreparedStatement ins = conn.prepareStatement("INSERT INTO configuracion (clave, valor) VALUES (?, ?)")) {
            ins.setString(1, CLAVE_VERSION_ESQUEMA);
            ins.setString(2, String.valueOf(version));
            ins.executeUpdate();
        }
    }

    private static boolean existeTabla(Connection conn, String nombreTabla) throws SQLException {
        try (ResultSet rs = conn.getMetaData().getTables(null, null, nombreTabla, null)) {
            return rs.next();
        }
    }

    private static void ejecutarScript(Connection conn, String recurso) throws IOException, SQLException {
        String sql = leerRecursoSinComentarios(recurso);
        try (Statement st = conn.createStatement()) {
            for (String sentencia : sql.split(";")) {
                String limpio = sentencia.strip();
                if (limpio.isEmpty()) {
                    continue;
                }
                try {
                    st.execute(limpio);
                } catch (SQLException e) {
                    // Una restriccion nueva (CHECK/FK) puede fallar si hay datos antiguos que no
                    // la cumplen: se avisa y se sigue, para no dejar al negocio sin sistema.
                    if (limpio.toUpperCase().contains("ADD CONSTRAINT")) {
                        LOG.warn("No se pudo aplicar la restriccion (datos antiguos incompatibles): {} -> {}",
                                limpio.replaceAll("\\s+", " "), e.getMessage());
                    } else {
                        throw e;
                    }
                }
            }
        }
    }

    /** Lee un .sql del classpath quitando las lineas de comentario completas ("-- ..."). */
    private static String leerRecursoSinComentarios(String recurso) throws IOException {
        try (InputStream input = SchemaInitializer.class.getResourceAsStream(recurso)) {
            if (input == null) {
                throw new IOException("No se encontro el recurso " + recurso + " en el classpath");
            }
            StringBuilder contenido = new StringBuilder();
            try (BufferedReader lector = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                String linea;
                while ((linea = lector.readLine()) != null) {
                    if (!linea.strip().startsWith("--")) {
                        contenido.append(linea).append('\n');
                    }
                }
            }
            return contenido.toString();
        }
    }
}
