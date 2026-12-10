package Event_pass.eventos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import Event_pass.eventos.dto.EventoSolicitud;
import Event_pass.eventos.dto.ReservaSolicitud;
import Event_pass.eventos.services.EventoService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
class EventoPersistenciaTests {

    @Autowired
    private EventoService eventos;

    @Test
    void actualizacionConservaReservaPersistidaYRechazaAforoObsoleto() {
        var evento = eventos.crearEvento(new EventoSolicitud("Festival", "2026-12-12", "Santiago", 5L, null));
        Long id = evento.getId();
        var solicitud = new ReservaSolicitud(8201L, 2L);
        var reserva = eventos.reservarCupos(id, solicitud);
        assertEquals(id, reserva.eventoId());
        assertEquals(reserva, eventos.reservarCupos(id, solicitud));
        assertEquals(3L, eventos.buscarEventoPorId(id).orElseThrow().getCupoDisponible());

        var obsoleto = new EventoSolicitud("Festival", "2026-12-12", "Santiago", 5L, 5L);
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> eventos.actualizarEvento(id, obsoleto)).getStatusCode().value());

        var capacidadNueva = new EventoSolicitud("Festival", "2026-12-12", "Santiago", 6L, null);
        assertEquals(4L, eventos.actualizarEvento(id, capacidadNueva).getCupoDisponible());
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> eventos.eliminarEvento(id)).getStatusCode().value());
    }

    @Test
    void rechazaAforoInicialInvalido() {
        var invalido = new EventoSolicitud("Festival", "2026-12-12", "Santiago", 1L, 2L);
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> eventos.crearEvento(invalido)).getStatusCode().value());
    }
}
