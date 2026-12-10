package Event_pass.eventos.services;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import Event_pass.eventos.model.Evento;
import Event_pass.eventos.model.Reserva;
import Event_pass.eventos.dto.EventoSolicitud;
import Event_pass.eventos.dto.ReservaRespuesta;
import Event_pass.eventos.dto.ReservaSolicitud;
import Event_pass.eventos.repository.EventoRepository;
import Event_pass.eventos.repository.ReservaRepository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EventoService {

    private final EventoRepository eventoRepository;
    private final ReservaRepository reservaRepository;

    @Autowired
    public EventoService(EventoRepository eventoRepository, ReservaRepository reservaRepository) {
        this.eventoRepository = eventoRepository;
        this.reservaRepository = reservaRepository;
    }

    // Listar todos los eventos
    public List<Evento> listarEventos() {
        return eventoRepository.findAll();
    }

    // Buscar evento por ID
    public Optional<Evento> buscarEventoPorId(Long eventoId) {
        return eventoRepository.findById(eventoId);
    }

    // Crear evento
    public Evento crearEvento(EventoSolicitud solicitud) {
        validarEvento(solicitud);
        Evento evento = new Evento(null, solicitud.nombre(), solicitud.fecha(), solicitud.lugar());
        evento.setCupoTotal(solicitud.cupoTotal());
        evento.setCupoDisponible(solicitud.cupoDisponible() == null
                ? solicitud.cupoTotal() : solicitud.cupoDisponible());
        return eventoRepository.save(evento);
    }

    // Actualizar evento
    @Transactional
    public Evento actualizarEvento(Long eventoId, EventoSolicitud solicitud) {
        Evento evento = bloquearEvento(eventoId);
        validarEvento(solicitud);

        if (evento.getCupoTotal() == null || evento.getCupoDisponible() == null
                || evento.getCupoDisponible() < 0 || evento.getCupoDisponible() > evento.getCupoTotal()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El evento tiene un aforo previo inconsistente");
        }
        long cuposOcupados = evento.getCupoTotal() - evento.getCupoDisponible();
        long disponible = solicitud.cupoTotal() - cuposOcupados;
        if (disponible < 0 || (solicitud.cupoDisponible() != null && solicitud.cupoDisponible() != disponible)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La actualización debe conservar los cupos ocupados");
        }

        evento.setNombre(solicitud.nombre());
        evento.setFecha(solicitud.fecha());
        evento.setLugar(solicitud.lugar());
        evento.setCupoTotal(solicitud.cupoTotal());
        evento.setCupoDisponible(disponible);

        return eventoRepository.save(evento);
    }

    // Eliminar evento
    @Transactional
    public void eliminarEvento(Long eventoId) {
        Evento evento = bloquearEvento(eventoId);
        if (reservaRepository.existsByEvento_Id(eventoId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El evento tiene reservas");
        }
        eventoRepository.delete(evento);
    }

    private Evento bloquearEvento(Long eventoId) {
        return eventoRepository.buscarParaReserva(eventoId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Evento no encontrado"));
    }

    private void validarEvento(EventoSolicitud solicitud) {
        if (solicitud == null || vacio(solicitud.nombre()) || vacio(solicitud.fecha()) || vacio(solicitud.lugar())
                || solicitud.cupoTotal() == null || solicitud.cupoTotal() < 0
                || (solicitud.cupoDisponible() != null && (solicitud.cupoDisponible() < 0
                        || solicitud.cupoDisponible() > solicitud.cupoTotal()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Los datos del evento o su aforo no son válidos");
        }
    }

    private boolean vacio(String texto) {
        return texto == null || texto.isBlank();
    }

    // Reservar cupos
    @Transactional
    public ReservaRespuesta reservarCupos(Long eventoId, ReservaSolicitud solicitud) {
        if (eventoId == null || eventoId <= 0
                || solicitud == null
                || solicitud.ordenId() == null || solicitud.ordenId() <= 0
                || solicitud.cantidad() == null || solicitud.cantidad() <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "eventoId, ordenId y cantidad deben ser valores positivos"
            );
        }

        Reserva existente = reservaRepository.findById(solicitud.ordenId()).orElse(null);
        if (existente != null) {
            return validarReservaRepetida(existente, eventoId, solicitud.cantidad());
        }

        Evento evento = bloquearEvento(eventoId);

        // Releer bajo bloqueo por si otra solicitud con el mismo ordenId terminó
        // mientras esta esperaba el bloqueo del evento.
        existente = reservaRepository.buscarParaActualizar(solicitud.ordenId()).orElse(null);
        if (existente != null) {
            return validarReservaRepetida(existente, eventoId, solicitud.cantidad());
        }

        if (evento.getCupoDisponible() == null || evento.getCupoDisponible() < solicitud.cantidad()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No hay cupos suficientes");
        }

        evento.setCupoDisponible(evento.getCupoDisponible() - solicitud.cantidad());
        eventoRepository.save(evento);

        Reserva reserva = new Reserva();
        reserva.setOrdenId(solicitud.ordenId());
        reserva.setEvento(evento);
        reserva.setCantidad(solicitud.cantidad());
        reserva.setResultado("RESERVADA");
        return respuesta(reservaRepository.save(reserva));
    }

    private ReservaRespuesta validarReservaRepetida(Reserva existente, Long eventoId, Long cantidad) {
        if (!existente.getEventoId().equals(eventoId) || !existente.getCantidad().equals(cantidad)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "El orden ya tiene una reserva con datos diferentes"
            );
        }
        return respuesta(existente);
    }

    private ReservaRespuesta respuesta(Reserva reserva) {
        return new ReservaRespuesta(reserva.getOrdenId(), reserva.getEventoId(),
                reserva.getCantidad(), reserva.getResultado());
    }
}
