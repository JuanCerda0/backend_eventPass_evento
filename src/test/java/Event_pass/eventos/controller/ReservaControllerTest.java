package Event_pass.eventos.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import Event_pass.eventos.dto.ReservaSolicitud;
import Event_pass.eventos.services.EventoService;
import Event_pass.eventos.security.ServicioInternoAuth;

class ReservaControllerTest {

    private static final String KEY = "eventpass-service-test-key-32-chars";

    @Test
    void faltaDeCuposDevuelveCodigoEstable() throws Exception {
        EventoService service = mock(EventoService.class);
        when(service.reservarCupos(eq(45L), any(ReservaSolicitud.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "No hay cupos suficientes"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ReservaController(service, new ServicioInternoAuth(KEY))).build();

        mvc.perform(post("/api/v1/interno/eventos/45/reservas")
                .header("X-EventPass-Service-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ordenId\":901,\"cantidad\":2}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AFORO_INSUFICIENTE"))
                .andExpect(jsonPath("$.detail").value("No hay cupos suficientes"));
    }

    @Test
    void reservaInconsistenteNoPareceFaltaDeCupos() throws Exception {
        EventoService service = mock(EventoService.class);
        when(service.reservarCupos(eq(45L), any(ReservaSolicitud.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT,
                        "El orden ya tiene una reserva con datos diferentes"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ReservaController(service, new ServicioInternoAuth(KEY))).build();

        mvc.perform(post("/interno/eventos/45/reservas")
                .header("X-EventPass-Service-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ordenId\":901,\"cantidad\":2}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESERVA_CONFLICTO"));
    }

    @Test
    void reservaInternaExigeClaveDeServicio() throws Exception {
        EventoService service = mock(EventoService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ReservaController(service, new ServicioInternoAuth(KEY))).build();

        mvc.perform(post("/api/v1/interno/eventos/45/reservas")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ordenId\":901,\"cantidad\":2}"))
                .andExpect(status().isUnauthorized());
        org.mockito.Mockito.verifyNoInteractions(service);
    }
}
