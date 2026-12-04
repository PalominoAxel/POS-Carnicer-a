# Arquitectura

```mermaid
flowchart LR
  FXML[Vistas FXML] --> C[Controladores JavaFX]
  C --> S[Servicios: reglas de negocio]
  S --> D[DAO: interfaces]
  D --> I[DAO JDBC impl]
  I --> DB[(H2 / PostgreSQL)]
  S --> B[Balanza real o simulada]
  S -. métricas .-> M[/health y /prometheus/]
```

| Patrón / principio | Dónde se ve |
|---|---|
| **MVC** | Modelo `model/`, Vista `*.fxml`, Controlador `controller/` |
| **DAO** | Interfaces en `dao/`, implementaciones JDBC en `dao/impl/` |
| **SOLID — S** | Cada servicio tiene una responsabilidad (`CajaService`, `VentaService`, `UsuarioService`) |
| **SOLID — O/L** | `IBalanzaService` con `BalanzaRealService` y `BalanzaSimuladaService` intercambiables |
| **SOLID — D** | Los servicios reciben el DAO por constructor (inyección manual), por eso se prueban con Mockito |
| **TDD** | Reglas nuevas con prueba primero en `src/test` (arqueo, bloqueo de login, caja obligatoria) |
| **Seguridad en la arquitectura** | RBAC en servicios, contraseñas con BCrypt, transacciones, `PreparedStatement`, sin secretos en el código |

## Librerías Java usadas
| Librería | Uso |
|---|---|
| Google Guava | `Preconditions` en servicios, `Strings`, `ImmutableList` en reportes |
| Apache POI | Exportación a Excel (`ReporteExcelService`) |
| Apache Commons Lang3 | `StringUtils` en `ReporteVentasExcelService` |
| Logback + SLF4J | Registro en consola y archivo rotativo |
| HikariCP | Pool de conexiones |
| jBCrypt | Hash de contraseñas |
| Micrometer + Prometheus | Métricas |

## Control de versiones
GitHub Flow con ramas `feature/*` y `fix/*`, Conventional Commits, Pull Request con plantilla y CI. Detalle en `CONTRIBUTING.md`.
