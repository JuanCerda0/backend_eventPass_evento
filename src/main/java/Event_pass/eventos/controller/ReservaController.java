
package Event_pass.eventos.controller;

import Event_pass.eventos.dto.ReservaRespuesta;
import Event_pass.eventos.dto.ReservaSolicitud;
import Event_pass.eventos.services.EventoService;
import Event_pass.eventos.security.ServicioInternoAuth;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/interno/eventos", "/interno/eventos"})
public class ReservaController {

    private final EventoService eventoService;
    private final ServicioInternoAuth auth;

    @Autowired
    public ReservaController(EventoService eventoService, ServicioInternoAuth auth) {
        this.eventoService = eventoService;
        this.auth = auth;
    }

    @PostMapping("/{eventoId}/reservas")
    public ResponseEntity<ReservaRespuesta> reservarCupos(
            @PathVariable Long eventoId,
            @RequestHeader(value = "X-EventPass-Service-Key", required = false) String key,
            @RequestBody ReservaSolicitud reserva) {

        auth.requireKey(key);
        return ResponseEntity.ok(eventoService.reservarCupos(eventoId, reserva));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> responderErrorReserva(ResponseStatusException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                exception.getStatusCode(), exception.getReason() == null ? "Error de reserva" : exception.getReason());
        if (exception.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
            String code = "No hay cupos suficientes".equals(exception.getReason())
                    ? "AFORO_INSUFICIENTE" : "RESERVA_CONFLICTO";
            problem.setProperty("code", code);
        }
        return ResponseEntity.status(exception.getStatusCode()).body(problem);
    }
}
