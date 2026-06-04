# Progreso 2 - Integracion Salud360

## 1. Estudiante

Mateo Pillajo Guijarro

## 2. Descripcion breve de la solucion

Esta solucion implementa una integracion minima para Salud360. Una API REST recibe solicitudes de cita medica, valida los datos obligatorios y, si la cita es valida, Apache Camel orquesta el flujo hacia RabbitMQ y hacia un archivo CSV usado por el sistema legado de auditoria.

El flujo automatiza:

- Registro de citas confirmadas desde `POST /api/citas`.
- Envio de un comando unico de facturacion a `billing.queue`.
- Publicacion del evento `CITA_CONFIRMADA` en el exchange `appointments.events`.
- Recepcion del mismo evento por `notifications.queue` y `analytics.queue`.
- Escritura de auditoria en `data/outbox/auditoria-citas.csv`.
- Registro de errores en `data/errors/citas-rechazadas.log`.

## 3. Tecnologias utilizadas

- Java 17
- Spring Boot 3.4.5
- Apache Camel 4.10.2
- RabbitMQ
- Docker Compose
- Maven

## 4. Levantar RabbitMQ

Desde la raiz del proyecto:

```bash
docker compose up -d
```

RabbitMQ queda disponible en:

- Broker AMQP: `localhost:5672`
- Consola web: `http://localhost:15672`
- Usuario: `guest`
- Contrasena: `guest`

## 5. Ejecutar la aplicacion

Con RabbitMQ levantado, ejecutar:

```bash
mvn spring-boot:run
```

La aplicacion inicia en:

```text
http://localhost:8080
```

## 6. Endpoint disponible

```http
POST /api/citas
Content-Type: application/json
```

## 7. Ejemplo de request valido

```bash
curl -X POST http://localhost:8080/api/citas \
  -H "Content-Type: application/json" \
  -d '{
    "idCita": "CITA-1001",
    "paciente": "Ana Torres",
    "correo": "ana.torres@email.com",
    "especialidad": "Cardiologia",
    "fechaCita": "2026-06-15",
    "sede": "Centro Norte",
    "valor": 45.50
  }'
```

Respuesta esperada:

```json
{
  "estado": "PROCESADA",
  "idCita": "CITA-1001",
  "mensaje": "Cita confirmada integrada correctamente.",
  "pointToPoint": "billing.queue",
  "publishSubscribe": "appointments.events -> notifications.queue, analytics.queue",
  "auditoriaCsv": "data/outbox/auditoria-citas.csv"
}
```

## 8. Ejemplo de request invalido

```bash
curl -X POST http://localhost:8080/api/citas \
  -H "Content-Type: application/json" \
  -d '{
    "idCita": "",
    "paciente": "Ana Torres",
    "correo": "",
    "especialidad": "Cardiologia",
    "fechaCita": "2026-06-15",
    "sede": "Centro Norte",
    "valor": 0
  }'
```

Respuesta esperada:

```json
{
  "estado": "RECHAZADA",
  "idCita": "",
  "errores": [
    "idCita es obligatorio.",
    "correo es obligatorio.",
    "valor debe ser mayor a 0."
  ]
}
```

## 9. Patrones de integracion aplicados

### Point-to-Point Channel

Se aplica en la ruta Camel que envia el comando `COMANDO_FACTURAR_CITA` a la cola `billing.queue`. Esta cola representa un canal punto a punto porque el mensaje debe ser atendido una sola vez por un unico consumidor de facturacion.

Mensaje enviado:

```json
{
  "idCita": "CITA-1001",
  "paciente": "Ana Torres",
  "especialidad": "Cardiologia",
  "valor": 45.50,
  "tipoMensaje": "COMANDO_FACTURAR_CITA"
}
```

### Publish/Subscribe Channel

Se aplica en el exchange fanout `appointments.events`. Apache Camel publica el evento `CITA_CONFIRMADA` una sola vez y RabbitMQ lo distribuye a las colas `notifications.queue` y `analytics.queue`.

Evento publicado:

```json
{
  "idCita": "CITA-1001",
  "paciente": "Ana Torres",
  "correo": "ana.torres@email.com",
  "especialidad": "Cardiologia",
  "fechaCita": "2026-06-15",
  "sede": "Centro Norte",
  "tipoEvento": "CITA_CONFIRMADA"
}
```

### Transferencia de archivos

Se aplica para integrar el sistema legado de auditoria. Como este sistema no tiene API ni conexion a mensajeria, Camel agrega una linea por cada cita valida en:

```text
data/outbox/auditoria-citas.csv
```

Formato:

```csv
idCita,paciente,correo,especialidad,fechaCita,sede,valor
CITA-1001,Ana Torres,ana.torres@email.com,Cardiologia,2026-06-15,Centro Norte,45.50
```

### Manejo de errores

La API valida campos obligatorios y que `valor` sea mayor a cero. Tambien valida que `fechaCita` tenga formato `yyyy-MM-dd`.

Cuando una solicitud es invalida:

- No se envia a `billing.queue`.
- No se publica en `appointments.events`.
- No se escribe como cita valida en el CSV de auditoria.
- Se registra evidencia en `data/errors/citas-rechazadas.log`.

Cada registro de error contiene:

- Fecha y hora.
- `idCita`, si existe.
- Motivo del rechazo.
- Payload recibido o una referencia del payload.

## 10. Evidencia esperada para verificar funcionamiento

1. Ejecutar RabbitMQ:

```bash
docker compose up -d
```

2. Ejecutar la aplicacion:

```bash
mvn spring-boot:run
```

3. Enviar el request valido con `curl` o Postman.

4. Verificar en RabbitMQ Management (`http://localhost:15672`):

- Existe `billing.queue`.
- Existe el exchange `appointments.events`.
- Existen `notifications.queue` y `analytics.queue`.

5. Verificar archivos generados:

- `data/outbox/auditoria-citas.csv` contiene una linea con la cita valida.
- `data/outbox/notificaciones.log` contiene la recepcion del evento por Notificaciones.
- `data/outbox/analitica.log` contiene la recepcion del evento por Analitica.

6. Enviar el request invalido y verificar:

- La API responde `400 Bad Request`.
- `data/errors/citas-rechazadas.log` contiene el motivo del rechazo.
- La cita invalida no aparece en `data/outbox/auditoria-citas.csv`.

## 11. Estructura del proyecto

```text
progreso2-integracion-pillajo-mateo/
|-- README.md
|-- docker-compose.yml
|-- pom.xml
|-- src/
|   `-- main/
|       |-- java/
|       |   `-- edu/udla/integracion/progreso2/
|       |       |-- Progreso2Application.java
|       |       |-- config/
|       |       |   `-- RabbitTopologyConfig.java
|       |       |-- controller/
|       |       |   `-- CitaController.java
|       |       |-- exception/
|       |       |   `-- ApiExceptionHandler.java
|       |       |-- model/
|       |       |   `-- CitaRequest.java
|       |       |-- routes/
|       |       |   `-- CitaIntegrationRoute.java
|       |       `-- service/
|       |           `-- CitaValidationService.java
|       `-- resources/
|           `-- application.properties
|-- data/
|   |-- outbox/
|   |   `-- auditoria-citas.csv
|   `-- errors/
|       `-- citas-rechazadas.log
`-- docs/
    `-- capturas/
```
