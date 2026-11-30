# EventPass — Microservicio de Eventos

Eventos administra la programación y el aforo de los eventos. Mantiene su propia base MySQL y registra las reservas por `ordenId`. En el flujo asíncrono, la Lambda consumidora de SQS solicita una reserva antes de pedir a Tickets la emisión. Este servicio no consulta las bases de Órdenes, Tickets ni Users.

## API

Base local: `http://localhost:8084`. Las rutas antiguas `/eventos` y `/interno/eventos` permanecen temporalmente como alias de las rutas `/api/v1`.

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/v1/eventos` | Listar eventos |
| `GET` | `/api/v1/eventos/{eventoId}` | Consultar un evento |
| `POST` | `/api/v1/eventos` | Crear un evento |
| `PUT` | `/api/v1/eventos/{eventoId}` | Actualizar un evento |
| `DELETE` | `/api/v1/eventos/{eventoId}` | Eliminar un evento |
| `POST` | `/api/v1/interno/eventos/{eventoId}/reservas` | Reservar cupos para una orden |

La reserva exige `X-EventPass-Service-Key` igual a `INTERNAL_SERVICE_KEY`. Una clave vacía o incorrecta responde `401`; una clave configurada debe tener al menos 32 caracteres. Lambda envía esta credencial mediante la red privada, fuera del mensaje SQS y de Git.

```http
POST /api/v1/interno/eventos/45/reservas
X-EventPass-Service-Key: <clave compartida>
Content-Type: application/json
```

```json
{"ordenId":901,"cantidad":2}
```

La respuesta `200` incluye `ordenId`, `eventoId`, `cantidad` y `resultado: RESERVADA`. La reserva es idempotente para el mismo `ordenId`, evento y cantidad. La transacción bloquea la fila del evento al comprobar y descontar cupos, para evitar sobreventa concurrente.

Si no hay aforo, responde `409` con un `ProblemDetail` que incluye `code: AFORO_INSUFICIENTE` y `detail: No hay cupos suficientes`. Si el `ordenId` ya tiene una reserva con datos distintos, el `409` incluye `code: RESERVA_CONFLICTO`. Lambda solo marca la orden `RECHAZADA` ante el primer código; otros errores se reintentan. Identificadores o cantidades inválidos responden `400`; evento inexistente, `404`.

El CRUD de eventos no implementa autorización por usuario todavía. Antes de exponerlo por API Gateway hay que definir qué operaciones serán públicas y cuáles requerirán STAFF. La ruta de reserva sí exige la clave de servicio y no debe exponerse públicamente por Gateway.

## Docker local

El proyecto usa Java 17, Spring Boot 4.1.1, Maven Wrapper, Spring Data JPA y MySQL 8. Su Dockerfile tiene etapa de compilación, etapa JRE Alpine, capas de Spring Boot y ejecución con UID 10001. `.dockerignore` excluye `.env`, pruebas y archivos ajenos al build.

Copia `.env.example` a `.env` y configura la clave de servicio. Las contraseñas de ejemplo son sencillas para el laboratorio; `.env` está ignorado por Git. El Compose local levanta aplicación y MySQL propio, publica puertos solo en `127.0.0.1`, espera la base saludable y ejecuta la aplicación con sistema de archivos de solo lectura, `/tmp` temporal y sin capacidades Linux:

```powershell
docker compose -p eventpass-eventos-ep3 -f compose.local.yaml up -d --build
docker compose -p eventpass-eventos-ep3 -f compose.local.yaml down
```

`down` sin `-v` conserva el volumen MySQL. Los puertos locales son `8084` para HTTP y `3308` para MySQL. El Compose desactiva la autoconfiguración del adaptador de Lambda dentro del contenedor; de otro modo, el JAR inicia Spring y termina sin abrir Tomcat. La Lambda Java HTTP y el contenedor son modos de ejecución diferentes.

En la prueba local del 30-11-2026, MySQL llegó a `healthy`, `GET /api/v1/eventos` respondió `200`, la reserva sin clave respondió `401` y con clave y cuerpo inválido respondió `400`. El proceso corrió como UID 10001. Los contenedores de prueba se detuvieron conservando el volumen.

## Pruebas independientes

```powershell
.\mvnw.cmd test
```

Las pruebas usan H2 únicamente bajo el perfil `test`; no requieren MySQL ni otros microservicios. Cubren arranque, error estable por falta de cupos, conflicto de reserva distinto y rechazo de llamada interna sin clave. H2 en memoria no debe almacenar el aforo del sistema desplegado.

## Despliegue pendiente

El `docker-compose.yml` anterior está orientado a Swarm y todavía requiere ajustes y prueba para la entrega cloud. El `serverless.yml` de la API HTTP Java usa H2 en memoria y un ARN de rol de otra cuenta; esa configuración no sirve como persistencia de reservas del flujo real. La ruta recomendada es desplegar Eventos en Swarm con MySQL persistente y conectar nuestra Lambda consumidora por la red privada. La configuración Swarm, CI/CD y la prueba integral corresponden al siguiente paso del roadmap.
