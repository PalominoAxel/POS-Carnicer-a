package com.dontoribio.pos.service;

import com.dontoribio.pos.dao.ClienteDAO;
import com.dontoribio.pos.dao.VentaDAO;
import com.dontoribio.pos.dao.impl.ClienteDAOImpl;
import com.dontoribio.pos.dao.impl.VentaDAOImpl;
import com.dontoribio.pos.model.Cliente;
import com.dontoribio.pos.model.DetalleVenta;
import com.dontoribio.pos.model.MetodoPago;
import com.dontoribio.pos.model.Pago;
import com.dontoribio.pos.model.TipoCliente;
import com.dontoribio.pos.model.TipoComprobante;
import com.dontoribio.pos.model.Usuario;
import com.dontoribio.pos.model.Venta;
import com.dontoribio.pos.model.Caja;
import com.dontoribio.pos.util.PosMonitoringServer;
import com.google.common.base.Preconditions;
import com.google.common.base.Strings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;

/** Reglas de negocio de registro de venta: resolucion de cliente y armado/persistencia de la venta. */
public class VentaService {

    private static final Logger LOG = LoggerFactory.getLogger(VentaService.class);
    private static final String DOCUMENTO_CLIENTE_GENERICO = "00000000";

    private final VentaDAO ventaDAO;
    private final ClienteDAO clienteDAO;
    private Cliente clienteGenerico;

    public VentaService() {
        this(new VentaDAOImpl(), new ClienteDAOImpl());
    }

    public VentaService(VentaDAO ventaDAO, ClienteDAO clienteDAO) {
        this.ventaDAO = ventaDAO;
        this.clienteDAO = clienteDAO;
    }

    /** Cliente por defecto ("VTA PUBLICO") usado cuando la venta no tiene un cliente identificado. */
    public Cliente obtenerClienteGenerico() {
        if (clienteGenerico != null) {
            return clienteGenerico;
        }
        Optional<Cliente> existente = clienteDAO.buscarPorDocumento(DOCUMENTO_CLIENTE_GENERICO);
        if (existente.isPresent()) {
            clienteGenerico = existente.get();
            return clienteGenerico;
        }
        Cliente nuevo = new Cliente();
        nuevo.setTipoCliente(TipoCliente.MINORISTA);
        nuevo.setNombreRazonSocial("VTA PUBLICO");
        nuevo.setDocumento(DOCUMENTO_CLIENTE_GENERICO);
        clienteGenerico = clienteDAO.guardar(nuevo);
        return clienteGenerico;
    }

    /** Resuelve el cliente de la venta a partir del nombre ingresado, o el cliente generico si esta vacio. */
    public Cliente resolverClientePorNombre(String nombreCliente, TipoCliente tipoCliente) {
        // Guava: Strings.nullToEmpty evita el chequeo manual de null antes de trim()
        if (Strings.nullToEmpty(nombreCliente).trim().isEmpty()) {
            return obtenerClienteGenerico();
        }
        return clienteDAO.buscarPorNombre(nombreCliente).orElseGet(() -> {
            Cliente nuevo = new Cliente();
            nuevo.setNombreRazonSocial(nombreCliente);
            nuevo.setTipoCliente(tipoCliente != null ? tipoCliente : TipoCliente.MINORISTA);
            return clienteDAO.guardar(nuevo);
        });
    }

    public Venta construirVenta(Usuario usuario, Cliente cliente, TipoComprobante tipoComprobante,
                                 String documentoCliente, List<DetalleVenta> items, MetodoPago metodoPago) {
        // Guava Preconditions: falla rapido y con mensaje claro si llega una venta mal armada
        Preconditions.checkNotNull(usuario, "La venta requiere un usuario (cajero)");
        Preconditions.checkNotNull(cliente, "La venta requiere un cliente");
        Preconditions.checkNotNull(metodoPago, "La venta requiere un metodo de pago");
        Preconditions.checkArgument(items != null && !items.isEmpty(), "La venta debe tener al menos un producto");
        Venta venta = new Venta();
        venta.setUsuario(usuario);
        venta.setCliente(cliente);
        venta.setTipoComprobante(tipoComprobante);
        venta.setDocumentoCliente(documentoCliente);
        items.forEach(venta::agregarDetalle);
        venta.agregarPago(new Pago(metodoPago, venta.getTotal(), null));
        return venta;
    }

    /** Anula una venta emitida (solo administradores) y devuelve el stock. */
    public void anularVenta(Usuario solicitante, Long ventaId, String motivo) {
        Preconditions.checkArgument(solicitante != null && solicitante.getRol() == com.dontoribio.pos.model.Rol.ADMINISTRADOR
                && solicitante.isActivo(), "Solo un administrador activo puede anular ventas");
        Preconditions.checkArgument(motivo != null && !motivo.isBlank(), "El motivo de anulacion es obligatorio");
        ventaDAO.anularVenta(ventaId, solicitante.getId(), motivo.trim());
        LOG.info("Venta anulada (ventaId={}, usuario={})", ventaId, solicitante.getId());
    }

    public void registrarVenta(Venta venta) {
        Preconditions.checkNotNull(venta, "La venta es obligatoria");
        Caja caja = venta.getCaja();
        Preconditions.checkState(caja != null && caja.getId() != null && caja.estaAbierta(),
                "No se puede vender sin una caja abierta");
        Preconditions.checkArgument(venta.getPagos().stream()
                        .map(Pago::getMonto).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add)
                        .compareTo(venta.getTotal()) == 0,
                "La suma de los pagos debe ser igual al total de la venta");
        try {
            ventaDAO.registrarVenta(venta);
            PosMonitoringServer.VENTAS_OK.increment();
        } catch (RuntimeException e) {
            PosMonitoringServer.VENTAS_ERROR.increment();
            throw e;
        }
        LOG.info("Venta registrada (usuario={}, total={})", venta.getUsuario().getId(), venta.getTotal());
    }
}
