package com.dontoribio.pos.controller;

import com.dontoribio.pos.dao.VentaDAO;
import com.dontoribio.pos.dao.impl.VentaDAOImpl;
import com.dontoribio.pos.model.Pago;
import com.dontoribio.pos.model.Venta;
import com.dontoribio.pos.service.ReporteExcelService;
import com.dontoribio.pos.service.TicketGeneratorService;
import com.dontoribio.pos.service.ReporteVentasExcelService;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.scene.control.Alert;
import java.io.File;
import java.io.IOException;

import java.io.File;
import java.io.IOException;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;


/** Controlador del historial de ventas del dia, con opcion para reimprimir el comprobante de cada venta. */
public class HistorialVentasController {

    private static final DateTimeFormatter FORMATO_HORA = DateTimeFormatter.ofPattern("HH:mm:ss");

    @FXML
    private TableView<Venta> tablaVentas;
    @FXML
    private TableColumn<Venta, String> colHora;
    @FXML
    private TableColumn<Venta, String> colCliente;
    @FXML
    private TableColumn<Venta, String> colTotal;
    @FXML
    private TableColumn<Venta, String> colMetodoPago;
    @FXML
    private TableColumn<Venta, String> colComprobante;
    @FXML
    private TableColumn<Venta, Void> colVer;
    @FXML
    private Label labelResumen;

    private final VentaDAO ventaDAO = new VentaDAOImpl();
    private final ReporteVentasExcelService reportesService = new ReporteVentasExcelService();

    @FXML
    private void initialize() {
        colHora.setCellValueFactory(data ->
                new javafx.beans.property.SimpleStringProperty(data.getValue().getFecha().format(FORMATO_HORA)));
        colCliente.setCellValueFactory(data ->
                new javafx.beans.property.SimpleStringProperty(data.getValue().getCliente().getNombreRazonSocial()));
        colTotal.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                "S/ " + data.getValue().getTotal().setScale(2, RoundingMode.HALF_UP)));
        colMetodoPago.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(
                data.getValue().getPagos().stream()
                        .map(Pago::getMetodoPago)
                        .map(Enum::name)
                        .collect(Collectors.joining(" + "))));
        colComprobante.setCellValueFactory(data ->
                new javafx.beans.property.SimpleStringProperty(data.getValue().getTipoComprobante().name()
                        + (data.getValue().getEstado() == com.dontoribio.pos.model.EstadoVenta.ANULADA ? " (ANULADA)" : "")));

        colVer.setCellFactory(columna -> new TableCell<>() {
            private final Button boton = new Button("Ver");

            {
                boton.setOnAction(e -> verComprobante(getTableView().getItems().get(getIndex())));
            }

            @Override
            protected void updateItem(Void valor, boolean vacio) {
                super.updateItem(valor, vacio);
                setGraphic(vacio ? null : boton);
            }
        });

        cargarVentasDelDia();
    }

    /** Carga las ventas reales de hoy desde la base de datos (antes mostraba datos de prueba fijos). */
    private void cargarVentasDelDia() {
        List<Venta> ventas;
        try {
            ventas = ventaDAO.listarPorFecha(LocalDate.now());
        } catch (RuntimeException e) {
            new Alert(Alert.AlertType.ERROR, "No se pudo cargar el historial de ventas: " + e.getMessage()).showAndWait();
            ventas = new java.util.ArrayList<>();
        }
        tablaVentas.setItems(FXCollections.observableArrayList(ventas));
        var total = ventas.stream()
                .filter(v -> v.getEstado() != com.dontoribio.pos.model.EstadoVenta.ANULADA)
                .map(Venta::getTotal)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        labelResumen.setText(ventas.size() + " venta(s) hoy - Total: S/ " + total.setScale(2, RoundingMode.HALF_UP));
    }

    private void verComprobante(Venta ventaResumen) {
        ventaDAO.buscarVentaCompleta(ventaResumen.getId()).ifPresentOrElse(ventaCompleta -> {
            String ticket = TicketGeneratorService.generar(ventaCompleta, ventaCompleta.getUsuario(), null, null);
            TicketGeneratorService.mostrarVistaPrevia(ticket);
        }, () -> new Alert(Alert.AlertType.ERROR, "No se pudo cargar el comprobante de la venta").showAndWait());
    }
    @FXML
private void onExportarExcelClicked() {
    FileChooser fileChooser = new FileChooser();
    fileChooser.setTitle("Guardar Reporte de Ventas en Excel");
    fileChooser.getExtensionFilters().add(
            new FileChooser.ExtensionFilter("Archivos Excel (*.xlsx)", "*.xlsx")
    );
    fileChooser.setInitialFileName("reporte_ventas_dontoribio.xlsx");

    // Tomamos la ventana actual a través de la tabla de ventas
    Stage stage = (Stage) tablaVentas.getScene().getWindow();
    File destino = fileChooser.showSaveDialog(stage);

    if (destino != null) {
        try {
            // tablaVentas.getItems() obtiene la lista de ventas que se está mostrando actualmente
            reportesService.exportarHistorialVentas(tablaVentas.getItems(), destino);
            
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle("Exportación Exitosa");
            alert.setHeaderText(null);
            alert.setContentText("El reporte Excel se guardó correctamente en:\n" + destino.getAbsolutePath());
            alert.showAndWait();

        } catch (IOException e) {
            Alert alertError = new Alert(Alert.AlertType.ERROR);
            alertError.setTitle("Error de Exportación");
            alertError.setHeaderText("No se pudo generar el archivo");
            alertError.setContentText("Detalle técnico: " + e.getMessage());
            alertError.showAndWait();
        }
    }
    }
}