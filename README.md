# EventPass — Microservicio de Eventos

Eventos administra la programación y el aforo de los eventos. Mantiene su propia base MySQL y registra las reservas por `ordenId`. En el flujo asíncrono, la Lambda consumidora de SQS solicita una reserva antes de pedir a Tickets la emisión. Este servicio no consulta las bases de Órdenes, Tickets ni Users.

## API

Base local: `http://localhost:8084`. Las rutas antiguas `/eventos` y `/interno/eventos` permanecen temporalmente como alias de las rutas `/api/v1`.

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/v1/eventos` | Listar eventos |
| `GET` | `/api/v1/eventos/{eventoId}` | Consultar un evento |
| `POST` | `/api/v1/eventos` | Crear un evento; requiere clave de servicio |
| `PUT` | `/api/v1/eventos/{eventoId}` | Actualizar un evento; requiere clave de servicio |
| `DELETE` | `/api/v1/eventos/{eventoId}` | Eliminar un evento; requiere clave de servicio |
| `POST` | `/api/v1/interno/eventos/{eventoId}/reservas` | Reservar cupos para una orden |

La reserva y las escrituras de eventos exigen `X-EventPass-Service-Key` igual a `INTERNAL_SERVICE_KEY`, tanto en `/api/v1` como en los alias antiguos. Una clave ausente o incorrecta responde `401`; una clave configurada debe tener al menos 32 caracteres. Lambda envía esta credencial para reservar mediante la red privada, fuera del mensaje SQS y de Git. Los `GET` siguen siendo públicos. La clave de servicio es para procesos internos; no debe enviarse a compradores ni exponerse por API Gateway.

```http
POST /api/v1/interno/eventos/45/reservas
X-EventPass-Service-Key: <clave compartida>
Content-Type: application/json
```

```json
{"ordenId":901,"cantidad":2}
```

La respuesta `200` incluye `ordenId`, `eventoId`, `cantidad` y `resultado: RESERVADA`. La reserva es idempotente para el mismo `ordenId`, evento y cantidad. La transacción bloquea la fila del evento al comprobar y descontar cupos, para evitar sobreventa concurrente.

## Integridad del aforo

- La creación exige nombre, fecha, lugar y aforo total no negativo. Si se omite el cupo disponible, toma el valor del total. Un cupo disponible fuera del rango devuelve `400`.
- El PUT toma el mismo bloqueo del evento que la reserva. Recalcula el disponible a partir del total nuevo y el cupo ocupado persistido. Si se envía un disponible explícito, debe coincidir con el cálculo. Un cambio que desconozca cupos ya ocupados devuelve `409`.
- Cada reserva se vincula con su evento mediante `@ManyToOne` y la columna existente `reservas_evento.evento_id`. El DELETE devuelve `409` cuando existen reservas. El ID de orden cruza el límite de servicio como dato.
- En una base existente, comprueba que la siguiente consulta devuelva cero filas antes de desplegar y verifica después que MySQL haya creado la clave foránea. Si aparecen filas, revisa los casos con sus datos originales.

```sql
SELECT r.orden_id, r.evento_id
FROM reservas_evento r
LEFT JOIN eventos e ON e.id = r.evento_id
WHERE e.id IS NULL;
```

Si no hay aforo, responde `409` con un `ProblemDetail` que incluye `code: AFORO_INSUFICIENTE` y `detail: No hay cupos suficientes`. Si el `ordenId` ya tiene una reserva con datos distintos, el `409` incluye `code: RESERVA_CONFLICTO`. Lambda solo marca la orden `RECHAZADA` ante el primer código; otros errores se reintentan. Identificadores o cantidades inválidos responden `400`; evento inexistente, `404`.

Las escrituras de eventos están protegidas dentro del clúster con la clave de servicio; no se exponen por API Gateway. Si se desea administración desde clientes STAFF en el futuro, hará falta una ruta separada con autorización por rol. La reserva interna tampoco debe exponerse públicamente por Gateway.

Para comprobar la protección en el despliegue AWS, con el manager encendido y AWS CLI configurado:

```sh
python scripts/smoke-write-auth-ssm.py
```

La sonda usa la clave del `.env` privado del manager sin imprimirla. Comprueba `GET 200`, `POST`/`PUT`/`DELETE 401` sin clave o con clave incorrecta, y `PUT 404` para un ID inexistente con clave válida. No crea, modifica ni elimina eventos. El 30-11-2026 pasó en SSM `55d128d1-6366-44ad-aafb-c447b56f1c72`; la sonda de Lambda también siguió alcanzando la reserva autenticada. [CI](https://github.com/git-john-droid/backend_eventPass_evento/actions/runs/46513895171) y [CD](https://github.com/git-john-droid/backend_eventPass_evento/actions/runs/46513895159) del push `0ea8c0d` terminaron correctamente y desplegaron Eventos `2/2` con MySQL `1/1`.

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

## Swarm y CI/CD del laboratorio

`stack.swarm.yaml` define dos réplicas de Eventos, una MySQL con volumen `mysql-data` fijada al nodo `eventpass_db=true`, red overlay y actualizaciones con rollback. La aplicación usa filesystem de solo lectura, `/tmp` temporal y `/actuator/health` como healthcheck. MySQL no publica su puerto. El volumen local persiste en el manager, pero no se replica al worker. El stack desactiva la autoconfiguración serverless para ejecutar Tomcat.

En el manager se guarda `/opt/eventpass/eventos/.env` con permisos `600`. Copia `.env.swarm.example` a `.env.swarm` **local**, completa la misma clave interna de Lambda/Tickets y ejecuta con AWS Academy activo:

```powershell
python scripts/configure-manager-env.py --service eventos
python scripts/deploy-aws-ssm.py --service eventos --image <CUENTA>.dkr.ecr.us-east-1.amazonaws.com/eventpass-eventos:<SHA_COMPLETO>
```

El primer script envía configuración por SSM sin imprimir valores; `.env.swarm` queda fuera de Git. El segundo transfiere stack y script al manager, inicia sesión en ECR, despliega y comprueba `2/2` de aplicación y `1/1` de MySQL. Requiere la imagen previamente publicada en ECR. Las variables Swarm son visibles para administradores del clúster; los valores sencillos son solo para el laboratorio.

`CI Eventos` prueba Maven y construye Docker desde `develop`. `CD Eventos` solo despliega desde `git-john-droid/backend_eventPass_evento`, con secretos temporales `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` y `AWS_SESSION_TOKEN`, manager activo y ECR de `us-east-1`. Provisiona ECR, publica una imagen con etiqueta SHA y actualiza Swarm mediante SSM. `workflow_dispatch` permite lanzamiento manual; la variable `CD_ENABLED=true` habilita CD automático por push. La cuenta principal conserva un fork para atribución sin modificar el original del compañero.

El `serverless.yml` de la API HTTP Java usa H2 en memoria y un ARN de rol de otra cuenta; no se usa en el flujo de reservas desplegado. La prueba integrada con la Lambda consumidora y SQS se realizó en el laboratorio. API Gateway expone únicamente las consultas de Eventos; el CRUD y la reserva no tienen ruta pública. Las escrituras internas exigen clave de servicio.

### Evidencia del laboratorio (30-11-2026)

- `develop` se publicó en `JuanCerda0/backend_eventPass_evento` y `git-john-droid/backend_eventPass_evento`; el repositorio original `lukasv27/backend_eventPass_evento` no se modificó.
- ECR `eventpass-eventos` usa etiquetas inmutables y escaneo. La imagen `c45753daf5c052f08fed0dadf840bc1fdff5816e` se publicó desde [CD manual](https://github.com/git-john-droid/backend_eventPass_evento/actions/runs/46370052200). Esa ejecución falló esperando la primera inicialización MySQL; el stack quedó recuperado después con esa misma imagen.
- Swarm alcanzó Eventos `2/2` y MySQL `1/1`. Desde el worker, `/actuator/health` y el listado respondieron `200`; la reserva sin clave respondió `401`.
- Se creó el evento de laboratorio `id=1`, se renovaron las réplicas de la API y el mismo evento siguió disponible desde el worker. Eventos escaló de `2/2` a `3/3`, respondió `200`, y volvió a `2/2`. Esto comprueba persistencia de MySQL y escalado de la aplicación, no alta disponibilidad de la base.
- Para alojar los cuatro stacks, el manager se amplió de `t3.small` a `t3.medium`. El puerto `8084` está permitido solo desde el grupo de seguridad del clúster. La [CI de corrección](https://github.com/git-john-droid/backend_eventPass_evento/actions/runs/46414934307) terminó en éxito.
- Con `CD_ENABLED=true` en el fork de Actions, el push de `develop` lanzó [CI](https://github.com/git-john-droid/backend_eventPass_evento/actions/runs/46415917167) y [CD](https://github.com/git-john-droid/backend_eventPass_evento/actions/runs/46415917187) automáticamente; ambos terminaron en éxito. CD publicó la imagen `ddafd4a882115e27dfef297b767d879616b1d6c1` y actualizó Swarm por SSM. Eventos quedó `2/2`, MySQL `1/1`, healthcheck `200` y el evento `id=1` siguió disponible desde el worker tras reiniciar el laboratorio.
- Los tres secrets temporales de AWS Academy deben renovarse en el fork cuando roten. El `.env` del manager permanece en su disco; el manager `t3.medium` consume créditos mientras siga encendido.
- El orquestador de `Tickets-EventPass/scripts/deploy-all-aws-ssm.py` muestra un plan y, con `--apply`, reconcilia los cuatro stacks Swarm ya instalados sin unir bases ni `.env`. La prueba dejó Eventos `2/2` distribuido entre manager y worker, MySQL `1/1` y su misma imagen ECR; las otras tres APIs también quedaron `2/2`.
- API Gateway `https://mgwgf1bfod.execute-api.us-east-1.amazonaws.com` expone únicamente `GET /api/v1/eventos` y `GET /api/v1/eventos/{eventoId}` mediante VPC Link y ALB interno. `POST`/`PUT`/`DELETE`, la reserva `/api/v1/interno/eventos/*` y Actuator no tienen ruta externa; `8084` no admite CIDR públicos. La consulta del evento `1` respondió `200` desde Internet y la orden `4` redujo su aforo de `2` a `1` por la reserva privada de Lambda; la orden `5` fue rechazada sin cambio de aforo. Dentro del clúster, las escrituras exigen ahora la misma clave de servicio que la reserva.
- La Lambda consumidora llamó a la ruta privada de reserva con la clave de servicio. Para la orden `1`, reservó dos cupos del evento `1` (`5→3`) y permitió emitir dos tickets. Para la orden `2`, una solicitud de nueve cupos produjo `AFORO_INSUFICIENTE`: la orden terminó rechazada, sin tickets y con aforo `3`. El duplicado correcto de la orden `1` fue reconocido como finalizado sin nueva reserva. MySQL conservó el aforo entre réplicas y llamadas.
- Durante el escalado de Eventos, la orden `10` se aceptó y terminó `EMITIDA` con un ticket y aforo `3→2` cuando el servicio aún mostraba `2/3` réplicas. Tras llegar a `3/3` y restaurar `2/2`, la orden `11` también se emitió y dejó un cupo. La prueba reproducible está en `Tickets-EventPass/infra/aws/flow_scale_lab.py`.
