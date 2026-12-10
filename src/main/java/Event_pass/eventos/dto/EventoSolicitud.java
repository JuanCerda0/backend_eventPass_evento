package Event_pass.eventos.dto;

public record EventoSolicitud(String nombre, String fecha, String lugar,
                             Long cupoTotal, Long cupoDisponible) {
}
