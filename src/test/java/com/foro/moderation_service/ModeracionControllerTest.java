package com.foro.moderation_service;

import com.foro.moderation_service.controller.ModeracionController;
import com.foro.moderation_service.controller.ReporteController;
import com.foro.moderation_service.dto.ErrorResponse;
import com.foro.moderation_service.dto.ModeracionRequest;
import com.foro.moderation_service.dto.ModeracionResponse;
import com.foro.moderation_service.dto.ReporteRequest;
import com.foro.moderation_service.dto.ReporteResponse;
import com.foro.moderation_service.exception.AccesoDenegadoException;
import com.foro.moderation_service.exception.ConflictoException;
import com.foro.moderation_service.exception.GlobalExceptionHandler;
import com.foro.moderation_service.exception.RecursoNoEncontradoException;
import com.foro.moderation_service.exception.ServicioNoDisponibleException;
import com.foro.moderation_service.model.EstadoReporte;
import com.foro.moderation_service.model.TipoAccion;
import com.foro.moderation_service.model.TipoContenido;
import com.foro.moderation_service.service.ModeracionService;
import com.foro.moderation_service.service.ReporteService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.MissingServletRequestParameterException;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Capa web de moderacion sin base de datos: servicios mock, cada endpoint y cada respuesta de error
@WebMvcTest({ReporteController.class, ModeracionController.class})
@TestPropertySource(properties = "cors.origenes-permitidos=http://localhost:4200")
class ModeracionControllerTest {

    private static final String ACTOR = "X-Usuario-Id";
    private static final String JSON_REPORTE = "{\"tipoContenido\":\"TEMA\",\"contenidoId\":10,\"motivo\":\"Contenido ofensivo\"}";
    private static final String JSON_MODERACION = "{\"accion\":\"BANEAR\",\"reporteId\":30,\"motivo\":\"Spam\"}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ReporteService reporteService;
    @MockitoBean
    private ModeracionService moderacionService;

    private final ReporteResponse reporte = ReporteResponse.builder().id(30L).tipoContenido(TipoContenido.TEMA)
            .contenidoId(10L).usuarioId(4L).motivo("Contenido ofensivo").extracto("Titulo: texto")
            .estado(EstadoReporte.PENDIENTE).fechaReporte(LocalDateTime.of(2026, 12, 1, 10, 0)).build();
    private final ModeracionResponse moderacion = ModeracionResponse.builder().id(40L).tipoContenido(TipoContenido.TEMA)
            .contenidoId(10L).accion(TipoAccion.BANEAR).adminId(1L).motivo("Spam").reporteId(30L)
            .fecha(LocalDateTime.of(2026, 12, 2, 9, 0)).build();

    @Test
    void endpointsDeReportes() throws Exception {
        when(reporteService.reportar(any(ReporteRequest.class), eq(4L))).thenReturn(reporte);
        when(reporteService.listar(isNull(), eq(1L))).thenReturn(List.of(reporte));
        when(reporteService.listar(EstadoReporte.PENDIENTE, 1L)).thenReturn(List.of(reporte));
        when(reporteService.obtenerPorId(30L, 4L)).thenReturn(reporte);
        when(reporteService.obtenerPorUsuario(4L, 4L)).thenReturn(List.of(reporte));

        mvc.perform(post("/api/reportes").header(ACTOR, "4").contentType(MediaType.APPLICATION_JSON).content(JSON_REPORTE))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.estado").value("PENDIENTE"));
        mvc.perform(get("/api/reportes").header(ACTOR, "1")).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(30));
        mvc.perform(get("/api/reportes").param("estado", "PENDIENTE").header(ACTOR, "1")).andExpect(status().isOk());
        mvc.perform(get("/api/reportes/30").header(ACTOR, "4")).andExpect(status().isOk()).andExpect(jsonPath("$.extracto").value("Titulo: texto"));
        mvc.perform(get("/api/reportes/usuario/4").header(ACTOR, "4")).andExpect(status().isOk());
        mvc.perform(delete("/api/reportes/30").header(ACTOR, "1")).andExpect(status().isNoContent());
        verify(reporteService).eliminar(30L, 1L);
    }

    @Test
    void endpointsDeModeracion() throws Exception {
        when(moderacionService.moderar(any(ModeracionRequest.class), eq(1L))).thenReturn(moderacion);
        when(moderacionService.historial(1L)).thenReturn(List.of(moderacion));
        when(moderacionService.historialDeContenido(TipoContenido.TEMA, 10L, 1L)).thenReturn(List.of(moderacion));

        mvc.perform(post("/api/moderaciones").header(ACTOR, "1").contentType(MediaType.APPLICATION_JSON).content(JSON_MODERACION))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.accion").value("BANEAR"));
        mvc.perform(get("/api/moderaciones").header(ACTOR, "1")).andExpect(status().isOk()).andExpect(jsonPath("$[0].reporteId").value(30));
        mvc.perform(get("/api/moderaciones/TEMA/10").header(ACTOR, "1")).andExpect(status().isOk());
    }

    @Test
    void erroresDeNegocioSeTraducenAlCodigoHttp() throws Exception {
        when(reporteService.obtenerPorId(99L, 1L)).thenThrow(new RecursoNoEncontradoException("No existe un reporte con id 99"));
        when(reporteService.reportar(any(ReporteRequest.class), eq(4L))).thenThrow(new ConflictoException("Ya reportaste"));
        when(moderacionService.historial(4L)).thenThrow(new AccesoDenegadoException("Esta operacion requiere rol ADMIN"));
        doThrow(new ServicioNoDisponibleException("Sin foro")).when(reporteService).eliminar(30L, 1L);

        mvc.perform(get("/api/reportes/99").header(ACTOR, "1")).andExpect(status().isNotFound());
        mvc.perform(post("/api/reportes").header(ACTOR, "4").contentType(MediaType.APPLICATION_JSON).content(JSON_REPORTE))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.mensaje").value("Ya reportaste"));
        mvc.perform(get("/api/moderaciones").header(ACTOR, "4")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/reportes/30").header(ACTOR, "1")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void validacionesYSolicitudesMalFormadas() throws Exception {
        mvc.perform(post("/api/reportes").header(ACTOR, "4").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contenidoId\":0,\"motivo\":\"corto\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detalles.tipoContenido").exists())
                .andExpect(jsonPath("$.detalles.contenidoId").value("El contenidoId debe ser positivo"))
                .andExpect(jsonPath("$.detalles.motivo").exists());
        mvc.perform(get("/api/reportes")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value("Falta el header X-Usuario-Id"));
        mvc.perform(get("/api/moderaciones/VIDEO/10").header(ACTOR, "1")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/moderaciones").header(ACTOR, "1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accion\":\"BORRAR\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje").value("La solicitud tiene un formato o valor invalido"));
    }

    @Test
    void parametroObligatorioYErrorInesperado() throws Exception {
        when(moderacionService.historial(1L)).thenThrow(new IllegalStateException("detalle interno"));
        mvc.perform(get("/api/moderaciones").header(ACTOR, "1")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.mensaje").value("Ocurrio un error interno"));

        // Hoy ningun endpoint tiene parametros obligatorios: el manejador se prueba directamente
        ResponseEntity<ErrorResponse> respuesta = new GlobalExceptionHandler()
                .parametroFaltante(new MissingServletRequestParameterException("estado", "String"));
        assertThat(respuesta.getStatusCode().value()).isEqualTo(400);
        assertThat(respuesta.getBody().mensaje()).isEqualTo("Falta el parametro estado");
    }

    @Test
    void corsPermiteSoloElFrontendConfigurado() throws Exception {
        mvc.perform(get("/api/reportes").header(ACTOR, "1").header("Origin", "http://localhost:4200"))
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4200"));
        mvc.perform(get("/api/reportes").header(ACTOR, "1").header("Origin", "http://malicioso.com"))
                .andExpect(status().isForbidden());
    }
}
