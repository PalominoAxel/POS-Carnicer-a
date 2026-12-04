package com.dontoribio.pos.service;

import com.dontoribio.pos.dao.CajaDAO;
import com.dontoribio.pos.dao.impl.CajaDAOImpl;
import com.dontoribio.pos.model.Caja;
import com.dontoribio.pos.model.EstadoCaja;
import com.dontoribio.pos.model.MetodoPago;
import com.dontoribio.pos.model.Usuario;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import com.google.common.base.Preconditions;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

/** Reglas de negocio de apertura/cierre de caja y resumen de ventas del turno. */
public class CajaService {

    private static final Logger LOG = LoggerFactory.getLogger(CajaService.class);

    private final CajaDAO cajaDAO;

    public CajaService() {
        this(new CajaDAOImpl());
    }

    public CajaService(CajaDAO cajaDAO) {
        this.cajaDAO = cajaDAO;
    }

    public Optional<Caja> buscarCajaAbierta() {
        return cajaDAO.buscarCajaAbierta();
    }

    public Caja abrirCaja(Usuario usuario, BigDecimal montoInicial) {
        Preconditions.checkNotNull(usuario, "La apertura de caja requiere un usuario");
        Preconditions.checkArgument(montoInicial != null && montoInicial.signum() >= 0,
                "El monto inicial debe ser un numero no negativo");
        Caja caja = new Caja();
        caja.setUsuario(usuario);
        caja.setMontoInicial(montoInicial.setScale(2, RoundingMode.HALF_UP));
        Caja abierta = cajaDAO.abrirCaja(caja);
        LOG.info("Caja abierta (usuario={}, montoInicial={})", usuario.getId(), caja.getMontoInicial());
        return abierta;
    }

    /**
     * Cierra el turno con arqueo: compara el efectivo contado por el cajero contra el esperado
     * (inicial + cobros en efectivo de ESTA caja) y guarda la diferencia (faltante/sobrante).
     */
    public Caja cerrarCaja(Caja caja, Usuario usuarioCierre, BigDecimal efectivoContado, String observaciones) {
        Preconditions.checkNotNull(caja, "No hay una caja que cerrar");
        Preconditions.checkNotNull(usuarioCierre, "El cierre requiere un usuario");
        Preconditions.checkArgument(efectivoContado != null && efectivoContado.signum() >= 0,
                "El efectivo contado debe ser un numero no negativo");
        BigDecimal contado = efectivoContado.setScale(2, RoundingMode.HALF_UP);
        BigDecimal esperado = efectivoEsperado(caja, resumenVentas(caja));
        LocalDateTime fechaCierre = LocalDateTime.now();
        cajaDAO.cerrarCaja(caja.getId(), fechaCierre, contado, esperado, usuarioCierre.getId(), observaciones);
        caja.setFechaCierre(fechaCierre);
        caja.setMontoFinal(contado);
        caja.setMontoEsperado(esperado);
        caja.setDiferencia(contado.subtract(esperado));
        caja.setUsuarioCierre(usuarioCierre);
        caja.setObservaciones(observaciones);
        caja.setEstado(EstadoCaja.CERRADA);
        LOG.info("Caja cerrada (cajaId={}, contado={}, esperado={}, diferencia={})",
                caja.getId(), contado, esperado, caja.getDiferencia());
        return caja;
    }

    /** Ventas cobradas en ese turno, por metodo de pago (solo ventas EMITIDAS de esa caja). */
    public Map<MetodoPago, BigDecimal> resumenVentas(Caja caja) {
        return cajaDAO.resumenVentasPorCaja(caja.getId());
    }

    /** Suma lo cobrado por todos los metodos de pago del resumen. */
    public BigDecimal totalVentas(Map<MetodoPago, BigDecimal> resumen) {
        BigDecimal total = BigDecimal.ZERO;
        for (MetodoPago metodo : MetodoPago.values()) {
            total = total.add(resumen.getOrDefault(metodo, BigDecimal.ZERO));
        }
        return total;
    }

    /** Efectivo que deberia haber en caja: monto inicial + lo cobrado en efectivo. */
    public BigDecimal efectivoEsperado(Caja caja, Map<MetodoPago, BigDecimal> resumen) {
        BigDecimal efectivo = resumen.getOrDefault(MetodoPago.EFECTIVO, BigDecimal.ZERO);
        return caja.getMontoInicial().add(efectivo).setScale(2, RoundingMode.HALF_UP);
    }
}
