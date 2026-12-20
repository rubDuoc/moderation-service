package com.foro.moderation_service;

import com.foro.moderation_service.client.ForoClient;
import com.foro.moderation_service.client.UsuarioClient;
import com.foro.moderation_service.client.UsuarioClient.UsuarioRemoto;
import com.foro.moderation_service.dto.ReporteRequest;
import com.foro.moderation_service.dto.ReporteResponse;
import com.foro.moderation_service.exception.AccesoDenegadoException;
import com.foro.moderation_service.exception.ConflictoException;
import com.foro.moderation_service.exception.RecursoNoEncontradoException;
import com.foro.moderation_service.model.EstadoReporte;
import com.foro.moderation_service.model.Reporte;
import com.foro.moderation_service.model.TipoContenido;
import com.foro.moderation_service.repository.ReporteRepository;
import com.foro.moderation_service.service.AutorizacionService;
import com.foro.moderation_service.service.ReporteServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Reportes de usuarios: crear, evitar duplicados, cola del admin y quien puede ver cada reporte
class ReporteServiceTest {

    private ReporteRepository repository;
    private ForoClient foroClient;
    private ReporteServiceImpl service;
    private Reporte reporte;

    @BeforeEach
    void preparar() {
        repository = mock(ReporteRepository.class);
        foroClient = mock(ForoClient.class);
        UsuarioClient usuarioClient = mock(UsuarioClient.class);
        when(usuarioClient.obtenerUsuario(1L)).thenReturn(new UsuarioRemoto(1L, "admin_foro", "ADMIN"));
        when(usuarioClient.obtenerUsuario(4L)).thenReturn(new UsuarioRemoto(4L, "juan_gamer", "USUARIO"));
        when(usuarioClient.obtenerUsuario(3L)).thenReturn(new UsuarioRemoto(3L, "maria_dev", "USUARIO"));
        service = new ReporteServiceImpl(repository, foroClient, new AutorizacionService(usuarioClient));

        reporte = new Reporte();
        reporte.setId(30L);
        reporte.setTipoContenido(TipoContenido.TEMA);
        reporte.setContenidoId(10L);
        reporte.setUsuarioId(4L);
        reporte.setMotivo("Contenido ofensivo");
        reporte.setExtracto("Titulo: texto");
        reporte.setEstado(EstadoReporte.PENDIENTE);
        reporte.setFechaReporte(LocalDateTime.of(2026, 12, 1, 10, 0));
        when(repository.findById(30L)).thenReturn(Optional.of(reporte));
        when(repository.save(any(Reporte.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void usuarioReportaUnContenidoYSeGuardaElExtracto() {
        when(foroClient.obtenerExtracto(TipoContenido.COMENTARIO, 20L)).thenReturn("Texto del comentario");
        ReporteResponse creado = service.reportar(new ReporteRequest(TipoContenido.COMENTARIO, 20L, "Es spam publicitario"), 4L);
        assertThat(creado.estado()).isEqualTo(EstadoReporte.PENDIENTE);
        assertThat(creado.usuarioId()).isEqualTo(4L);
        assertThat(creado.extracto()).isEqualTo("Texto del comentario");
        assertThat(creado.fechaReporte()).isNotNull();
    }

    @Test
    void extractoLargoSeRecortaA500Caracteres() {
        when(foroClient.obtenerExtracto(TipoContenido.TEMA, 10L)).thenReturn("x".repeat(800));
        ReporteResponse creado = service.reportar(new ReporteRequest(TipoContenido.TEMA, 10L, "Es spam publicitario"), 4L);
        assertThat(creado.extracto()).hasSize(500);
    }

    @Test
    void noSePuedeReportarDosVecesElMismoContenidoPendiente() {
        when(repository.existsByUsuarioIdAndTipoContenidoAndContenidoIdAndEstado(4L, TipoContenido.TEMA, 10L, EstadoReporte.PENDIENTE))
                .thenReturn(true);
        ReporteRequest request = new ReporteRequest(TipoContenido.TEMA, 10L, "Es spam publicitario");
        assertThatThrownBy(() -> service.reportar(request, 4L)).isInstanceOf(ConflictoException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void soloElAdminVeLaColaCompletaOPorEstado() {
        when(repository.findAllByOrderByFechaReporteDesc()).thenReturn(List.of(reporte));
        when(repository.findByEstadoOrderByFechaReporteAsc(EstadoReporte.PENDIENTE)).thenReturn(List.of(reporte));

        assertThat(service.listar(null, 1L)).hasSize(1);
        assertThat(service.listar(EstadoReporte.PENDIENTE, 1L)).extracting(ReporteResponse::id).containsExactly(30L);
        assertThatThrownBy(() -> service.listar(null, 4L)).isInstanceOf(AccesoDenegadoException.class);
    }

    @Test
    void elAutorDelReporteOUnAdminPuedenVerlo() {
        when(repository.findByUsuarioIdOrderByFechaReporteDesc(4L)).thenReturn(List.of(reporte));

        assertThat(service.obtenerPorId(30L, 4L).motivo()).isEqualTo("Contenido ofensivo");
        assertThat(service.obtenerPorId(30L, 1L).id()).isEqualTo(30L);
        assertThat(service.obtenerPorUsuario(4L, 4L)).hasSize(1);
        assertThatThrownBy(() -> service.obtenerPorId(30L, 3L)).isInstanceOf(AccesoDenegadoException.class);
        assertThatThrownBy(() -> service.obtenerPorUsuario(4L, 3L)).isInstanceOf(AccesoDenegadoException.class);
        assertThatThrownBy(() -> service.obtenerPorId(99L, 1L)).isInstanceOf(RecursoNoEncontradoException.class);
    }

    @Test
    void soloElAdminEliminaReportes() {
        assertThatThrownBy(() -> service.eliminar(30L, 4L)).isInstanceOf(AccesoDenegadoException.class);
        service.eliminar(30L, 1L);
        verify(repository).delete(reporte);
    }
}
