package com.dontoribio.pos.dao;

import com.dontoribio.pos.model.Caja;
import com.dontoribio.pos.model.MetodoPago;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

/** Persistencia de arqueos de caja (apertura/cierre de turno). */
public interface CajaDAO {

    Caja abrirCaja(Caja caja);

    /** Ultima caja sin cerrar (fecha_cierre nula), si existe. */
    Optional<Caja> buscarCajaAbierta();

    /**
     * Cierra el turno con su arqueo: efectivo contado (montoFinal), efectivo esperado, diferencia,
     * usuario que cierra y observaciones. Libera la marca de "caja abierta".
     */
    void cerrarCaja(Long id, LocalDateTime fechaCierre, BigDecimal montoFinal, BigDecimal montoEsperado,
                    Long usuarioCierreId, String observaciones);

    /** Suma lo cobrado por metodo de pago en las ventas EMITIDAS de esa caja (ventas.caja_id). */
    Map<MetodoPago, BigDecimal> resumenVentasPorCaja(Long cajaId);
}
