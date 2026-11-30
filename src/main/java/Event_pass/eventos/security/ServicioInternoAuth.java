package Event_pass.eventos.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class ServicioInternoAuth {

    private final byte[] expectedKey;

    @Autowired
    public ServicioInternoAuth(@Value("${app.internal.service-key:}") String serviceKey) {
        if (!serviceKey.isBlank() && serviceKey.length() < 32) {
            throw new IllegalArgumentException("INTERNAL_SERVICE_KEY debe tener al menos 32 caracteres");
        }
        expectedKey = serviceKey.getBytes(StandardCharsets.UTF_8);
    }

    public void requireKey(String suppliedKey) {
        if (expectedKey.length == 0 || suppliedKey == null || !MessageDigest.isEqual(
                expectedKey, suppliedKey.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Credencial de servicio inválida");
        }
    }
}
