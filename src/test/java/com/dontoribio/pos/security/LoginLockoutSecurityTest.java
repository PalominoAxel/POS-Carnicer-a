package com.dontoribio.pos.security;

import com.dontoribio.pos.dao.UsuarioDAO;
import com.dontoribio.pos.model.Rol;
import com.dontoribio.pos.model.Usuario;
import com.dontoribio.pos.service.UsuarioService;
import com.dontoribio.pos.service.UsuarioService.Resultado;
import com.dontoribio.pos.util.PasswordUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** OWASP A07 (fallos de autenticacion): el bloqueo por intentos vive en la BD, no en la pantalla. */
class LoginLockoutSecurityTest {

    private UsuarioDAO dao;
    private UsuarioService servicio;
    private Usuario usuario;

    @BeforeEach
    void preparar() {
        dao = mock(UsuarioDAO.class);
        servicio = new UsuarioService(dao);
        usuario = new Usuario();
        usuario.setId(1L);
        usuario.setUsername("cajero1");
        usuario.setRol(Rol.CAJERO);
        usuario.setActivo(true);
        usuario.setPasswordHash(PasswordUtil.hashPassword("correcta123"));
        when(dao.buscarPorUsername("cajero1")).thenReturn(Optional.of(usuario));
    }

    @Test
    @DisplayName("Un fallo incrementa el contador guardado en la BD")
    void falloIncrementaContador() {
        assertEquals(Resultado.CREDENCIALES_INVALIDAS, servicio.autenticar("cajero1", "mala").resultado());
        verify(dao).actualizarEstadoLogin(eq(1L), eq(1), eq(null), any());
    }

    @Test
    @DisplayName("Al llegar al maximo de fallos la cuenta se bloquea")
    void cuartoFalloBloquea() {
        usuario.setIntentosFallidos(UsuarioService.MAX_INTENTOS_FALLIDOS - 1);
        var auth = servicio.autenticar("cajero1", "mala");
        assertEquals(Resultado.BLOQUEADO, auth.resultado());
        assertNotNull(auth.bloqueadoHasta());
        ArgumentCaptor<LocalDateTime> hasta = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(dao).actualizarEstadoLogin(eq(1L), eq(0), hasta.capture(), any());
        assertNotNull(hasta.getValue());
    }

    @Test
    @DisplayName("Cuenta bloqueada rechaza incluso la contrasena correcta")
    void bloqueadaRechazaPasswordCorrecta() {
        usuario.setBloqueadoHasta(LocalDateTime.now().plusMinutes(1));
        var auth = servicio.autenticar("cajero1", "correcta123");
        assertEquals(Resultado.BLOQUEADO, auth.resultado());
        assertNull(auth.usuario());
        verify(dao, never()).actualizarEstadoLogin(anyLong(), anyInt(), any(), any());
    }

    @Test
    @DisplayName("Login correcto reinicia el contador y registra el ultimo acceso")
    void exitoReiniciaContador() {
        usuario.setIntentosFallidos(2);
        var auth = servicio.autenticar("cajero1", "correcta123");
        assertEquals(Resultado.OK, auth.resultado());
        verify(dao).actualizarEstadoLogin(eq(1L), eq(0), eq(null), any(LocalDateTime.class));
    }

    @Test
    @DisplayName("Bloqueo vencido permite entrar de nuevo")
    void bloqueoVencidoPermiteEntrar() {
        usuario.setBloqueadoHasta(LocalDateTime.now().minusSeconds(1));
        assertEquals(Resultado.OK, servicio.autenticar("cajero1", "correcta123").resultado());
    }

    @Test
    @DisplayName("Usuario inactivo o inexistente no entra y no revela cual de los dos es")
    void inactivoEInexistenteDanElMismoResultado() {
        usuario.setActivo(false);
        assertEquals(Resultado.CREDENCIALES_INVALIDAS, servicio.autenticar("cajero1", "correcta123").resultado());
        when(dao.buscarPorUsername("nadie")).thenReturn(Optional.empty());
        assertEquals(Resultado.CREDENCIALES_INVALIDAS, servicio.autenticar("nadie", "x").resultado());
    }

    @Test
    @DisplayName("Desbloquear limpia intentos y bloqueo")
    void desbloquearLimpiaEstado() {
        servicio.desbloquear("cajero1");
        verify(dao).actualizarEstadoLogin(eq(1L), eq(0), eq(null), any());
    }
}
