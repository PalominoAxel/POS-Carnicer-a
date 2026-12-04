package com.dontoribio.pos.security;

import com.dontoribio.pos.dao.ConfiguracionDAO;
import com.dontoribio.pos.service.ConfiguracionService;
import com.dontoribio.pos.util.PasswordUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** OWASP A02/A07: la clave de recuperacion se guarda con hash y no existe clave maestra en el codigo. */
class RecoveryKeySecurityTest {

    @AfterEach
    void limpiar() {
        System.clearProperty("pos.soporte.clave");
    }

    @Test
    @DisplayName("La clave de recuperacion se guarda como hash BCrypt, nunca en texto plano")
    void seGuardaHasheada() {
        ConfiguracionDAO dao = mock(ConfiguracionDAO.class);
        new ConfiguracionService(dao).cambiarClaveRecuperacion("MiClave-2026");
        ArgumentCaptor<String> valor = ArgumentCaptor.forClass(String.class);
        verify(dao).guardar(eq(ConfiguracionService.CLAVE_RECUPERACION), valor.capture());
        assertNotEquals("MiClave-2026", valor.getValue());
        assertTrue(PasswordUtil.verificarPassword("MiClave-2026", valor.getValue()));
    }

    @Test
    @DisplayName("Valida contra el hash y rechaza claves incorrectas")
    void validaContraElHash() {
        ConfiguracionDAO dao = mock(ConfiguracionDAO.class);
        when(dao.obtener(ConfiguracionService.CLAVE_RECUPERACION))
                .thenReturn(Optional.of(PasswordUtil.hashPassword("MiClave-2026")));
        ConfiguracionService servicio = new ConfiguracionService(dao);
        assertTrue(servicio.esClaveDeRecuperacionValida("MiClave-2026"));
        assertFalse(servicio.esClaveDeRecuperacionValida("otra"));
        assertFalse(servicio.esClaveDeRecuperacionValida(null));
    }

    @Test
    @DisplayName("Una clave antigua en texto plano sigue valiendo una vez y se migra a hash")
    void migraClaveAntiguaEnTextoPlano() {
        ConfiguracionDAO dao = mock(ConfiguracionDAO.class);
        when(dao.obtener(ConfiguracionService.CLAVE_RECUPERACION)).thenReturn(Optional.of("vieja-clave"));
        ConfiguracionService servicio = new ConfiguracionService(dao);
        assertTrue(servicio.esClaveDeRecuperacionValida("vieja-clave"));
        verify(dao).guardar(eq(ConfiguracionService.CLAVE_RECUPERACION), anyString());
        assertFalse(new ConfiguracionService(mockConPlano("vieja-clave")).esClaveDeRecuperacionValida("mala"));
    }

    private ConfiguracionDAO mockConPlano(String plano) {
        ConfiguracionDAO dao = mock(ConfiguracionDAO.class);
        when(dao.obtener(ConfiguracionService.CLAVE_RECUPERACION)).thenReturn(Optional.of(plano));
        return dao;
    }

    @Test
    @DisplayName("Sin configuracion externa no existe clave maestra de soporte")
    void sinClaveMaestraPorDefecto() {
        ConfiguracionDAO dao = mock(ConfiguracionDAO.class);
        when(dao.obtener(ConfiguracionService.CLAVE_RECUPERACION)).thenReturn(Optional.empty());
        ConfiguracionService servicio = new ConfiguracionService(dao);
        assertFalse(servicio.esClaveMaestraSoporte("Soporte-7F3K9QXZ21LM"));
        assertFalse(servicio.esClaveDeRecuperacionValida("Soporte-7F3K9QXZ21LM"));
    }

    @Test
    @DisplayName("La clave maestra solo funciona si se define fuera del codigo")
    void claveMaestraConfigurable() {
        System.setProperty("pos.soporte.clave", "definida-por-el-instalador");
        ConfiguracionDAO dao = mock(ConfiguracionDAO.class);
        when(dao.obtener(ConfiguracionService.CLAVE_RECUPERACION)).thenReturn(Optional.empty());
        assertTrue(new ConfiguracionService(dao).esClaveDeRecuperacionValida("definida-por-el-instalador"));
    }
}
