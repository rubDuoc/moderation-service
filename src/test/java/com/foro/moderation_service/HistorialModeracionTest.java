package com.foro.moderation_service;

import com.foro.moderation_service.client.UsuarioClient;
import com.foro.moderation_service.client.UsuarioClient.UsuarioRemoto;
import com.foro.moderation_service.dto.ModeracionRequest;
import com.foro.moderation_service.dto.ModeracionResponse;
import com.foro.moderation_service.exception.AccesoDenegadoException;
import com.foro.moderation_service.exception.ConflictoException;
import com.foro.moderation_service.exception.RecursoNoEncontradoException;
import com.foro.moderation_service.model.Moderacion;
import com.foro.moderation_service.model.TipoAccion;
import com.foro.moderation_service.model.TipoContenido;
import com.foro.moderation_service.repository.ModeracionRepository;
import com.foro.moderation_service.repository.ReporteRepository;
import com.foro.moderation_service.service.AutorizacionService;
import com.foro.moderation_service.service.ModeracionServiceImpl;
import com.foro.moderation_service.service.accion.AccionModeracionFactory;
import com.foro.moderation_service.service.accion.ContextoModeracion;
import com.foro.moderation_service.service.accion.DescartarAccion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// Historial de moderacion (solo ADMIN) y casos limite de la fabrica de acciones
class HistorialModeracionTest {

    private ModeracionRepository moderaciones;
    private ReporteRepository reportes;
    private ModeracionServiceImpl service;
    private Moderacion baneo;

    @BeforeEach
    void preparar() {
        moderaciones = mock(ModeracionRepository.class);
        reportes = mock(ReporteRepository.class);
        UsuarioClient usuarioClient = mock(UsuarioClient.class);
        when(usuarioClient.obtenerUsuario(1L)).thenReturn(new UsuarioRemoto(1L, "admin_foro", "ADMIN"));
        when(usuarioClient.obtenerUsuario(4L)).thenReturn(new UsuarioRemoto(4L, "juan_gamer", "USUARIO"));
        service = new ModeracionServiceImpl(new AccionModeracionFactory(List.of(new DescartarAccion(reportes))),
                reportes, moderaciones, new AutorizacionService(usuarioClient));

        baneo = new Moderacion();
        baneo.setId(40L);
        baneo.setTipoContenido(TipoContenido.TEMA);
        baneo.setContenidoId(10L);
        baneo.setAccion(TipoAccion.BANEAR);
        baneo.setAdminId(1L);
        baneo.setMotivo("Spam");
        baneo.setReporteId(30L);
        baneo.setFecha(LocalDateTime.of(2026, 12, 2, 9, 0));
    }

    @Test
    void adminConsultaElHistorialCompletoYPorContenido() {
        when(moderaciones.findAllByOrderByFechaDesc()).thenReturn(List.of(baneo));
        when(moderaciones.findByTipoContenidoAndContenidoIdOrderByFechaDesc(TipoContenido.TEMA, 10L)).thenReturn(List.of(baneo));

        assertThat(service.historial(1L)).extracting(ModeracionResponse::accion).containsExactly(TipoAccion.BANEAR);
        ModeracionResponse registro = service.historialDeContenido(TipoContenido.TEMA, 10L, 1L).get(0);
        assertThat(registro.reporteId()).isEqualTo(30L);
        assertThat(registro.adminId()).isEqualTo(1L);
    }

    @Test
    void usuarioSinRolNoVeElHistorial() {
        assertThatThrownBy(() -> service.historial(4L)).isInstanceOf(AccesoDenegadoException.class);
        assertThatThrownBy(() -> service.historialDeContenido(TipoContenido.TEMA, 10L, 4L))
                .isInstanceOf(AccesoDenegadoException.class);
    }

    @Test
    void moderarRequiereReporteExistenteOContenidoIndicado() {
        assertThatThrownBy(() -> service.moderar(new ModeracionRequest(TipoAccion.DESCARTAR, 99L, null, null, null), 1L))
                .isInstanceOf(RecursoNoEncontradoException.class);
        assertThatThrownBy(() -> service.moderar(new ModeracionRequest(TipoAccion.BANEAR, null, TipoContenido.TEMA, null, null), 1L))
                .isInstanceOf(ConflictoException.class);
        assertThatThrownBy(() -> service.moderar(new ModeracionRequest(TipoAccion.BANEAR, null, null, 10L, null), 1L))
                .isInstanceOf(ConflictoException.class);
    }

    @Test
    void descartarSinReporteNoSePermite() {
        DescartarAccion descartar = new DescartarAccion(reportes);
        ContextoModeracion sinReporte = new ContextoModeracion(TipoContenido.TEMA, 10L, null, 1L, null);
        assertThatThrownBy(() -> descartar.ejecutar(sinReporte)).isInstanceOf(ConflictoException.class);
    }

    @Test
    void laFabricaRechazaUnaAccionNoRegistrada() {
        AccionModeracionFactory soloDescartar = new AccionModeracionFactory(List.of(new DescartarAccion(reportes)));
        assertThatThrownBy(() -> soloDescartar.crear(TipoAccion.BANEAR))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("BANEAR");
    }
}
