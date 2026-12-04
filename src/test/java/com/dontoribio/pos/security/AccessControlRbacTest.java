package com.dontoribio.pos.security;

import com.dontoribio.pos.dao.ClienteDAO;
import com.dontoribio.pos.dao.UsuarioDAO;
import com.dontoribio.pos.dao.VentaDAO;
import com.dontoribio.pos.model.Rol;
import com.dontoribio.pos.model.Usuario;
import com.dontoribio.pos.service.UsuarioService;
import com.dontoribio.pos.service.VentaService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** OWASP A01 (control de acceso): se prueban las reglas reales de los servicios, no copias de ellas. */
class AccessControlRbacTest {

    private static Usuario usuario(Rol rol, boolean activo) {
        Usuario u = new Usuario();
        u.setId(1L);
        u.setUsername("u1");
        u.setRol(rol);
        u.setActivo(activo);
        return u;
    }

    @Test
    @DisplayName("CAJERO, inactivo o null no son administradores")
    void soloAdministradorActivoEsAdministrador() {
        UsuarioService servicio = new UsuarioService(mock(UsuarioDAO.class));
        assertTrue(servicio.esAdministrador(usuario(Rol.ADMINISTRADOR, true)));
        assertFalse(servicio.esAdministrador(usuario(Rol.CAJERO, true)));
        assertFalse(servicio.esAdministrador(usuario(Rol.ADMINISTRADOR, false)));
        assertFalse(servicio.esAdministrador(null));
    }

    @Test
    @DisplayName("Un admin degradado en la BD pierde el poder aunque su sesion siga abierta")
    void adminRevocadoNoConservaPoderDeSupervisor() {
        UsuarioDAO dao = mock(UsuarioDAO.class);
        when(dao.buscarPorUsername("u1")).thenReturn(Optional.of(usuario(Rol.CAJERO, true)));
        UsuarioService servicio = new UsuarioService(dao);
        assertFalse(servicio.esAdministradorVigente(usuario(Rol.ADMINISTRADOR, true)));
    }

    @Test
    @DisplayName("Un cajero no puede anular ventas")
    void cajeroNoAnulaVentas() {
        VentaDAO ventaDAO = mock(VentaDAO.class);
        VentaService servicio = new VentaService(ventaDAO, mock(ClienteDAO.class));
        assertThrows(IllegalArgumentException.class,
                () -> servicio.anularVenta(usuario(Rol.CAJERO, true), 1L, "motivo"));
        verify(ventaDAO, never()).anularVenta(anyLong(), anyLong(), anyString());
    }
}
