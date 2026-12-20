package com.foro.moderation_service;

import com.foro.moderation_service.client.ForoClient;
import com.foro.moderation_service.client.UsuarioClient;
import com.foro.moderation_service.exception.AccesoDenegadoException;
import com.foro.moderation_service.exception.RecursoNoEncontradoException;
import com.foro.moderation_service.exception.ServicioNoDisponibleException;
import com.foro.moderation_service.model.TipoContenido;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Comunicacion con forum-service y user-service: se simulan con un servidor HTTP local
class ClientesHttpTest {

    private HttpServer servidor;
    private ForoClient foroClient;
    private UsuarioClient usuarioClient;
    private final List<String> peticiones = new ArrayList<>();

    @BeforeEach
    void iniciar() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        servidor.createContext("/api/temas/", this::foro);
        servidor.createContext("/api/comentarios/", this::foro);
        servidor.createContext("/api/usuarios/", this::usuarios);
        servidor.start();
        String url = "http://localhost:" + servidor.getAddress().getPort();
        foroClient = new ForoClient(url);
        usuarioClient = new UsuarioClient(url);
    }

    @AfterEach
    void detener() {
        servidor.stop(0);
    }

    // Ids: 10/20 existen, 404 no existe, 403 sin permiso, cualquier otro responde 500
    private void foro(HttpExchange intercambio) throws IOException {
        String ruta = intercambio.getRequestURI().getPath();
        String cuerpo = new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        peticiones.add(intercambio.getRequestMethod() + " " + ruta + " " + intercambio.getRequestHeaders().getFirst("X-Usuario-Id") + " " + cuerpo);
        String id = ruta.replaceAll("^/api/(temas|comentarios)/(\\d+).*$", "$2");
        switch (id) {
            case "10" -> responder(intercambio, 200, "{\"titulo\":\"Mejor juego\",\"contenido\":\"Opinen\"}");
            case "20" -> responder(intercambio, 200, "{\"contenido\":\"Comentario ofensivo\"}");
            case "404" -> responder(intercambio, 404, "{}");
            case "403" -> responder(intercambio, 403, "{}");
            default -> responder(intercambio, 500, "{}");
        }
    }

    private void usuarios(HttpExchange intercambio) throws IOException {
        String id = intercambio.getRequestURI().getPath().replace("/api/usuarios/", "");
        switch (id) {
            case "1" -> responder(intercambio, 200, "{\"id\":1,\"username\":\"admin_foro\",\"rol\":\"ADMIN\"}");
            case "999" -> responder(intercambio, 404, "{}");
            default -> responder(intercambio, 500, "{}");
        }
    }

    private static void responder(HttpExchange intercambio, int status, String cuerpo) throws IOException {
        byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
        intercambio.getResponseHeaders().add("Content-Type", "application/json");
        intercambio.sendResponseHeaders(status, bytes.length);
        try (OutputStream salida = intercambio.getResponseBody()) {
            salida.write(bytes);
        }
    }

    @Test
    void obtieneElExtractoDeTemasYComentarios() {
        assertThat(foroClient.obtenerExtracto(TipoContenido.TEMA, 10L)).isEqualTo("Mejor juego: Opinen");
        assertThat(foroClient.obtenerExtracto(TipoContenido.COMENTARIO, 20L)).isEqualTo("Comentario ofensivo");
    }

    @Test
    void extractoDeContenidoInexistenteOForoCaido() {
        assertThatThrownBy(() -> foroClient.obtenerExtracto(TipoContenido.COMENTARIO, 404L))
                .isInstanceOf(RecursoNoEncontradoException.class).hasMessageContaining("comentario");
        assertThatThrownBy(() -> foroClient.obtenerExtracto(TipoContenido.TEMA, 7L))
                .isInstanceOf(ServicioNoDisponibleException.class);
    }

    @Test
    void moderaEnNombreDelAdmin() {
        assertThatCode(() -> foroClient.moderar(TipoContenido.TEMA, 10L, true, "Spam", 1L)).doesNotThrowAnyException();
        assertThatCode(() -> foroClient.moderar(TipoContenido.COMENTARIO, 20L, false, null, 1L)).doesNotThrowAnyException();
        assertThat(peticiones.get(0)).startsWith("PATCH /api/temas/10/moderacion 1").contains("\"baneado\":true", "Spam");
        assertThat(peticiones.get(1)).startsWith("PATCH /api/comentarios/20/moderacion 1").contains("\"baneado\":false");
    }

    @Test
    void moderarTraduceLosErroresDelForo() {
        assertThatThrownBy(() -> foroClient.moderar(TipoContenido.TEMA, 404L, true, "Spam", 1L))
                .isInstanceOf(RecursoNoEncontradoException.class);
        assertThatThrownBy(() -> foroClient.moderar(TipoContenido.TEMA, 403L, true, "Spam", 1L))
                .isInstanceOf(AccesoDenegadoException.class);
        assertThatThrownBy(() -> foroClient.moderar(TipoContenido.COMENTARIO, 7L, true, "Spam", 1L))
                .isInstanceOf(ServicioNoDisponibleException.class);
    }

    @Test
    void consultaUsuariosEnUserService() {
        assertThat(usuarioClient.obtenerUsuario(1L).esAdmin()).isTrue();
        assertThatThrownBy(() -> usuarioClient.obtenerUsuario(999L)).isInstanceOf(AccesoDenegadoException.class);
        assertThatThrownBy(() -> usuarioClient.obtenerUsuario(5L)).isInstanceOf(ServicioNoDisponibleException.class);
    }
}
