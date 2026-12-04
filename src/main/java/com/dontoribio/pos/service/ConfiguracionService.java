package com.dontoribio.pos.service;

import com.dontoribio.pos.dao.ConfiguracionDAO;
import com.dontoribio.pos.util.PasswordUtil;
import com.dontoribio.pos.dao.impl.ConfiguracionDAOImpl;

import java.util.Optional;

/**
 * Datos propios de esta instalacion: nombre del negocio y clave de recuperacion del negocio
 * (ambos elegidos por el cliente en {@code ConfiguracionInicialController}, la primera vez
 * que abre la app). Se usan en vez de valores fijos en el codigo para que el mismo instalador
 * sirva para cualquier negocio que compre el sistema, no solo para Don Toribio S.A.C.
 */
public class ConfiguracionService {

    public static final String CLAVE_NOMBRE_NEGOCIO = "nombre_negocio";
    public static final String CLAVE_RECUPERACION = "clave_recuperacion";

    /**
     * Clave maestra de soporte (opcional). Ya NO esta escrita en el codigo: cualquiera que
     * descompilara el .jar la habria obtenido y podria saltarse el bloqueo de login. Ahora solo
     * existe si quien instala el sistema la define fuera del programa, en la variable de entorno
     * POS_SOPORTE_CLAVE o en la propiedad de JVM -Dpos.soporte.clave. Si no se define, no hay
     * clave maestra.
     */
    static String claveMaestraSoporte() {
        String valor = System.getProperty("pos.soporte.clave");
        if (valor == null || valor.isBlank()) {
            valor = System.getenv("POS_SOPORTE_CLAVE");
        }
        return valor == null || valor.isBlank() ? null : valor;
    }

    /** true si el texto coincide con la clave maestra de soporte configurada (comparacion en tiempo constante). */
    public boolean esClaveMaestraSoporte(String ingresada) {
        String maestra = claveMaestraSoporte();
        return maestra != null && ingresada != null && java.security.MessageDigest.isEqual(
                maestra.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                ingresada.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private final ConfiguracionDAO configuracionDAO;

    public ConfiguracionService() {
        this(new ConfiguracionDAOImpl());
    }

    public ConfiguracionService(ConfiguracionDAO configuracionDAO) {
        this.configuracionDAO = configuracionDAO;
    }

    public String obtenerNombreNegocio() {
        return configuracionDAO.obtener(CLAVE_NOMBRE_NEGOCIO).orElse("Mi Negocio");
    }

    public void guardarConfiguracionInicial(String nombreNegocio, String claveRecuperacion) {
        configuracionDAO.guardar(CLAVE_NOMBRE_NEGOCIO, nombreNegocio);
        configuracionDAO.guardar(CLAVE_RECUPERACION, PasswordUtil.hashPassword(claveRecuperacion));
    }

    public void guardarNombreNegocio(String nombreNegocio) {
        configuracionDAO.guardar(CLAVE_NOMBRE_NEGOCIO, nombreNegocio);
    }

    public void cambiarClaveRecuperacion(String nuevaClave) {
        configuracionDAO.guardar(CLAVE_RECUPERACION, PasswordUtil.hashPassword(nuevaClave));
    }

    /**
     * true si el codigo ingresado es valido para una accion de recuperacion: la propia clave
     * del negocio (elegida por el cliente) o la clave maestra de soporte (del vendedor).
     */
    public boolean esClaveDeRecuperacionValida(String ingresada) {
        if (ingresada == null) {
            return false;
        }
        if (esClaveMaestraSoporte(ingresada)) {
            return true;
        }
        Optional<String> guardada = configuracionDAO.obtener(CLAVE_RECUPERACION);
        if (guardada.isEmpty()) {
            return false;
        }
        String valor = guardada.get();
        if (valor.startsWith("$2")) {
            return PasswordUtil.verificarPassword(ingresada, valor);
        }
        // Instalaciones antiguas guardaban la clave en texto plano: se acepta una vez y se
        // reemplaza por su hash BCrypt.
        if (valor.equals(ingresada)) {
            configuracionDAO.guardar(CLAVE_RECUPERACION, PasswordUtil.hashPassword(ingresada));
            return true;
        }
        return false;
    }
}
