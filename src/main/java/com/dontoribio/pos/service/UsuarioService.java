package com.dontoribio.pos.service;

import com.dontoribio.pos.dao.UsuarioDAO;
import com.dontoribio.pos.dao.impl.UsuarioDAOImpl;
import com.dontoribio.pos.model.Rol;
import com.dontoribio.pos.model.Usuario;
import com.dontoribio.pos.util.PasswordUtil;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Reglas de negocio de cuentas de acceso: roles, autorizacion y manejo de contrasenas. */
public class UsuarioService {

    private final UsuarioDAO usuarioDAO;

    public UsuarioService() {
        this(new UsuarioDAOImpl());
    }

    public UsuarioService(UsuarioDAO usuarioDAO) {
        this.usuarioDAO = usuarioDAO;
    }

    public static final int MAX_INTENTOS_FALLIDOS = 4;
    public static final long MINUTOS_BLOQUEO = 1;

    public enum Resultado { OK, CREDENCIALES_INVALIDAS, BLOQUEADO }

    /** Resultado de un intento de login; bloqueadoHasta solo aplica cuando resultado == BLOQUEADO. */
    public record Autenticacion(Resultado resultado, Usuario usuario, LocalDateTime bloqueadoHasta) {
    }

    /**
     * Valida usuario y contrasena con bloqueo persistente en la base de datos: tras
     * {@value #MAX_INTENTOS_FALLIDOS} fallos la cuenta queda bloqueada {@value #MINUTOS_BLOQUEO} minuto(s),
     * aunque se cierre y vuelva a abrir el programa.
     */
    public Autenticacion autenticar(String username, String password) {
        LocalDateTime ahora = LocalDateTime.now();
        Optional<Usuario> opt = usuarioDAO.buscarPorUsername(username);
        if (opt.isEmpty() || !opt.get().isActivo()) {
            return new Autenticacion(Resultado.CREDENCIALES_INVALIDAS, null, null);
        }
        Usuario u = opt.get();
        if (u.estaBloqueado(ahora)) {
            return new Autenticacion(Resultado.BLOQUEADO, null, u.getBloqueadoHasta());
        }
        if (PasswordUtil.verificarPassword(password, u.getPasswordHash())) {
            usuarioDAO.actualizarEstadoLogin(u.getId(), 0, null, ahora);
            u.setIntentosFallidos(0);
            u.setBloqueadoHasta(null);
            u.setUltimoAcceso(ahora);
            return new Autenticacion(Resultado.OK, u, null);
        }
        int intentos = u.getIntentosFallidos() + 1;
        if (intentos >= MAX_INTENTOS_FALLIDOS) {
            LocalDateTime hasta = ahora.plusMinutes(MINUTOS_BLOQUEO);
            usuarioDAO.actualizarEstadoLogin(u.getId(), 0, hasta, u.getUltimoAcceso());
            return new Autenticacion(Resultado.BLOQUEADO, null, hasta);
        }
        usuarioDAO.actualizarEstadoLogin(u.getId(), intentos, null, u.getUltimoAcceso());
        return new Autenticacion(Resultado.CREDENCIALES_INVALIDAS, null, null);
    }

    /** Quita el bloqueo de una cuenta (clave de recuperacion validada antes por quien llama). */
    public void desbloquear(String username) {
        usuarioDAO.buscarPorUsername(username)
                .ifPresent(u -> usuarioDAO.actualizarEstadoLogin(u.getId(), 0, null, u.getUltimoAcceso()));
    }

    public boolean esAdministrador(Usuario usuario) {
        return usuario != null && usuario.getRol() == Rol.ADMINISTRADOR && usuario.isActivo();
    }

    /**
     * Igual que {@link #esAdministrador}, pero vuelve a consultar el estado actual en la base
     * en lugar de confiar en el objeto Usuario de la sesion (que puede estar desactualizado).
     * Sin esto, si a un administrador le revocan el acceso (lo desactivan o lo bajan a CAJERO)
     * mientras su sesion del POS sigue abierta, esa sesion seguiria pudiendo autorizar acciones
     * de supervisor indefinidamente porque nunca vuelve a leer su estado real.
     */
    public boolean esAdministradorVigente(Usuario usuarioSesion) {
        if (usuarioSesion == null || usuarioSesion.getUsername() == null) {
            return false;
        }
        return usuarioDAO.buscarPorUsername(usuarioSesion.getUsername())
                .filter(this::esAdministrador)
                .isPresent();
    }

    /** Verifica que exista un administrador activo con ese usuario y contrasena. */
    public boolean verificarCredencialesAdministrador(String username, String password) {
        return usuarioDAO.buscarPorUsername(username)
                .filter(Usuario::isActivo)
                .filter(this::esAdministrador)
                .filter(u -> PasswordUtil.verificarPassword(password, u.getPasswordHash()))
                .isPresent();
    }

    /** Cambia la contrasena del propio usuario, validando primero la contrasena actual. */
    public boolean cambiarPasswordPropia(Usuario usuarioSesion, String passwordActual, String passwordNueva) {
        if (!PasswordUtil.verificarPassword(passwordActual, usuarioSesion.getPasswordHash())) {
            return false;
        }
        String hash = PasswordUtil.hashPassword(passwordNueva);
        usuarioDAO.actualizarPassword(usuarioSesion.getId(), hash);
        usuarioSesion.setPasswordHash(hash);
        return true;
    }

    /** Restablece la contrasena de cualquier usuario sin requerir la anterior (uso de administrador). */
    public void resetearPassword(Long usuarioId, String passwordNueva) {
        usuarioDAO.actualizarPassword(usuarioId, PasswordUtil.hashPassword(passwordNueva));
    }

    public List<Usuario> listarTodos() {
        return usuarioDAO.listarTodos();
    }

    public Optional<Usuario> buscarPorUsername(String username) {
        return usuarioDAO.buscarPorUsername(username);
    }

    public Usuario crearUsuario(String nombreCompleto, String username, String password, Rol rol) {
        Usuario usuario = new Usuario();
        usuario.setNombreCompleto(nombreCompleto);
        usuario.setUsername(username);
        usuario.setPasswordHash(PasswordUtil.hashPassword(password));
        usuario.setRol(rol);
        usuario.setActivo(true);
        return usuarioDAO.guardar(usuario);
    }

    public void actualizarDatos(Usuario usuario) {
        usuarioDAO.actualizar(usuario);
    }
}
