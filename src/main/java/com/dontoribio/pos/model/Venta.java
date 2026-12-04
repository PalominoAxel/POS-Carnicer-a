package com.dontoribio.pos.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Venta consolidada a partir del cierre de una lista de atencion. */
public class Venta {

    /** El IGV (18%, Peru) ya viene incluido en los precios; esto solo lo desglosa para mostrarlo/imprimirlo. */
    private static final BigDecimal DIVISOR_IGV = new BigDecimal("1.18");

    private Long id;
    private LocalDateTime fecha;
    private Cliente cliente;
    private Usuario usuario;
    private List<DetalleVenta> detalles = new ArrayList<>();
    private List<Pago> pagos = new ArrayList<>();
    private BigDecimal subtotal = BigDecimal.ZERO;
    private BigDecimal total = BigDecimal.ZERO;
    private TipoComprobante tipoComprobante = TipoComprobante.TICKET_SIMPLE;
    private String documentoCliente;
    private Caja caja;
    private EstadoVenta estado = EstadoVenta.EMITIDA;

    /** Turno de caja en el que se cobro la venta (ventas.caja_id). */
    public Caja getCaja() {
        return caja;
    }

    public void setCaja(Caja caja) {
        this.caja = caja;
    }

    public EstadoVenta getEstado() {
        return estado;
    }

    public void setEstado(EstadoVenta estado) {
        this.estado = estado;
    }

    public Venta() {
    }

    public void agregarDetalle(DetalleVenta detalle) {
        detalles.add(detalle);
        recalcularTotales();
    }

    public void agregarPago(Pago pago) {
        pagos.add(pago);
    }

    private void recalcularTotales() {
        subtotal = detalles.stream()
                .map(DetalleVenta::getImporte)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        total = subtotal; // MVP: sin descuentos/impuestos adicionales
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public LocalDateTime getFecha() {
        return fecha;
    }

    public void setFecha(LocalDateTime fecha) {
        this.fecha = fecha;
    }

    public Cliente getCliente() {
        return cliente;
    }

    public void setCliente(Cliente cliente) {
        this.cliente = cliente;
    }

    public Usuario getUsuario() {
        return usuario;
    }

    public void setUsuario(Usuario usuario) {
        this.usuario = usuario;
    }

    public List<DetalleVenta> getDetalles() {
        return detalles;
    }

    public void setDetalles(List<DetalleVenta> detalles) {
        this.detalles = detalles;
        recalcularTotales();
    }

    public List<Pago> getPagos() {
        return pagos;
    }

    public void setPagos(List<Pago> pagos) {
        this.pagos = pagos;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public BigDecimal getTotal() {
        return total;
    }

    /** Valor de venta (total sin IGV), para desglosar en Boleta/Factura. Ver {@link #getIgv()}. */
    public BigDecimal getValorVenta() {
        return total.divide(DIVISOR_IGV, 2, RoundingMode.HALF_UP);
    }

    /** IGV (18%) ya incluido en el total; se calcula por diferencia para que ambos sumen exacto. */
    public BigDecimal getIgv() {
        return total.subtract(getValorVenta());
    }

    /** Restaura subtotal/total ya persistidos al reconstruir una venta desde la BD (sin recalcular desde detalles). */
    public void setTotalesPersistidos(BigDecimal subtotal, BigDecimal total) {
        this.subtotal = subtotal;
        this.total = total;
    }

    public TipoComprobante getTipoComprobante() {
        return tipoComprobante;
    }

    public void setTipoComprobante(TipoComprobante tipoComprobante) {
        this.tipoComprobante = tipoComprobante;
    }

    public String getDocumentoCliente() {
        return documentoCliente;
    }

    public void setDocumentoCliente(String documentoCliente) {
        this.documentoCliente = documentoCliente;
    }
}
