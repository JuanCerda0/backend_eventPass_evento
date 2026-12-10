package Event_pass.eventos.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import Event_pass.eventos.model.Evento;
import Event_pass.eventos.dto.EventoSolicitud;
import Event_pass.eventos.security.ServicioInternoAuth;
import Event_pass.eventos.services.EventoService;

class EventoControllerTest {

    private static final String KEY = "eventpass-service-test-key-32-chars";
    private static final String BODY = "{\"nombre\":\"Festival\",\"fecha\":\"2026-12-01\",\"lugar\":\"Santiago\",\"cupoTotal\":5}";

    @Test
    void consultasSiguenPublicas() throws Exception {
        EventoService service = mock(EventoService.class);
        when(service.listarEventos()).thenReturn(List.of());
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new EventoController(service, new ServicioInternoAuth(KEY))).build();

        mvc.perform(get("/api/v1/eventos")).andExpect(status().isOk());
    }

    @Test
    void escrituraSinClaveOConClaveIncorrectaNoLlegaAlServicio() throws Exception {
        EventoService service = mock(EventoService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new EventoController(service, new ServicioInternoAuth(KEY))).build();

        mvc.perform(post("/api/v1/eventos").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/eventos").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/eventos/1").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/eventos/1").header("X-EventPass-Service-Key", "incorrecta"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void claveValidaPermiteEscritura() throws Exception {
        EventoService service = mock(EventoService.class);
        Evento result = new Evento(1L, "Festival", "2026-12-01", "Santiago");
        when(service.crearEvento(any(EventoSolicitud.class))).thenReturn(result);
        when(service.actualizarEvento(eq(1L), any(EventoSolicitud.class))).thenReturn(result);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new EventoController(service, new ServicioInternoAuth(KEY))).build();

        mvc.perform(post("/api/v1/eventos").header("X-EventPass-Service-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated());
        mvc.perform(put("/api/v1/eventos/1").header("X-EventPass-Service-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/eventos/1").header("X-EventPass-Service-Key", KEY))
                .andExpect(status().isNoContent());
        verify(service).eliminarEvento(1L);
    }
}
