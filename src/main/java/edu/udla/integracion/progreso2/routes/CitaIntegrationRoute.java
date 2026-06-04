package edu.udla.integracion.progreso2.routes;

import edu.udla.integracion.progreso2.config.RabbitTopologyConfig;
import edu.udla.integracion.progreso2.model.CitaRequest;
import edu.udla.integracion.progreso2.service.CitaValidationService;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;
import org.springframework.stereotype.Component;

import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class CitaIntegrationRoute extends RouteBuilder {

    private static final String BILLING_ENDPOINT =
            "spring-rabbitmq:" + RabbitTopologyConfig.BILLING_EXCHANGE
                    + "?routingKey=" + RabbitTopologyConfig.BILLING_QUEUE;

    private static final String APPOINTMENTS_EVENTS_ENDPOINT =
            "spring-rabbitmq:" + RabbitTopologyConfig.APPOINTMENTS_EVENTS_EXCHANGE;

    private static final String NOTIFICATIONS_ENDPOINT =
            "spring-rabbitmq:" + RabbitTopologyConfig.APPOINTMENTS_EVENTS_EXCHANGE
                    + "?queues=" + RabbitTopologyConfig.NOTIFICATIONS_QUEUE + "&autoDeclare=false";

    private static final String ANALYTICS_ENDPOINT =
            "spring-rabbitmq:" + RabbitTopologyConfig.APPOINTMENTS_EVENTS_EXCHANGE
                    + "?queues=" + RabbitTopologyConfig.ANALYTICS_QUEUE + "&autoDeclare=false";

    private static final DateTimeFormatter LOG_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final CitaValidationService validationService;

    public CitaIntegrationRoute(CitaValidationService validationService) {
        this.validationService = validationService;
    }

    @Override
    public void configure() {
        onException(Exception.class)
                .process(exchange -> {
                    CitaRequest cita = exchange.getProperty("citaOriginal", CitaRequest.class);
                    Exception exception = exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
                    String reason = exception != null ? exception.getMessage() : "Error desconocido al procesar la cita.";
                    validationService.registerError(cita, reason);
                })
                .log(LoggingLevel.ERROR, "Error procesando cita: ${exception.message}")
                .handled(false);

        from("direct:procesar-cita-confirmada")
                .routeId("ruta-cita-confirmada")
                .setProperty("citaOriginal", body())
                .log("Cita valida recibida: ${body.idCita}")
                .process(this::buildBillingCommand)
                .marshal().json(JsonLibrary.Jackson)
                .to(ExchangePattern.InOnly, BILLING_ENDPOINT)
                .log("Comando de facturacion enviado a billing.queue")
                .setBody(exchangeProperty("citaOriginal"))
                .process(this::buildAppointmentEvent)
                .marshal().json(JsonLibrary.Jackson)
                .to(ExchangePattern.InOnly, APPOINTMENTS_EVENTS_ENDPOINT)
                .log("Evento CITA_CONFIRMADA publicado en appointments.events")
                .setBody(exchangeProperty("citaOriginal"))
                .process(this::buildAuditCsvLine)
                .to("file:data/outbox?fileName=auditoria-citas.csv&fileExist=Append&charset=utf-8")
                .setBody(exchangeProperty("citaOriginal"))
                .process(this::buildSuccessResponse);

        from(NOTIFICATIONS_ENDPOINT)
                .routeId("consumidor-notificaciones")
                .process(exchange -> appendConsumerTrace(exchange, "NOTIFICACIONES"))
                .to("file:data/outbox?fileName=notificaciones.log&fileExist=Append&charset=utf-8")
                .log("Sistema de Notificaciones recibio evento: ${body}");

        from(ANALYTICS_ENDPOINT)
                .routeId("consumidor-analitica")
                .process(exchange -> appendConsumerTrace(exchange, "ANALITICA"))
                .to("file:data/outbox?fileName=analitica.log&fileExist=Append&charset=utf-8")
                .log("Sistema de Analitica recibio evento: ${body}");
    }

    private void buildBillingCommand(Exchange exchange) {
        CitaRequest cita = exchange.getProperty("citaOriginal", CitaRequest.class);
        Map<String, Object> command = new LinkedHashMap<>();
        command.put("idCita", cita.getIdCita());
        command.put("paciente", cita.getPaciente());
        command.put("especialidad", cita.getEspecialidad());
        command.put("valor", cita.getValor());
        command.put("tipoMensaje", "COMANDO_FACTURAR_CITA");
        exchange.getMessage().setBody(command);
    }

    private void buildAppointmentEvent(Exchange exchange) {
        CitaRequest cita = exchange.getProperty("citaOriginal", CitaRequest.class);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("idCita", cita.getIdCita());
        event.put("paciente", cita.getPaciente());
        event.put("correo", cita.getCorreo());
        event.put("especialidad", cita.getEspecialidad());
        event.put("fechaCita", cita.getFechaCita());
        event.put("sede", cita.getSede());
        event.put("tipoEvento", "CITA_CONFIRMADA");
        exchange.getMessage().setBody(event);
    }

    private void buildAuditCsvLine(Exchange exchange) {
        CitaRequest cita = exchange.getProperty("citaOriginal", CitaRequest.class);
        String value = cita.getValor().setScale(2, RoundingMode.HALF_UP).toPlainString();
        String line = String.join(",",
                csv(cita.getIdCita()),
                csv(cita.getPaciente()),
                csv(cita.getCorreo()),
                csv(cita.getEspecialidad()),
                csv(cita.getFechaCita()),
                csv(cita.getSede()),
                value
        ) + System.lineSeparator();
        exchange.getMessage().setBody(line);
    }

    private void buildSuccessResponse(Exchange exchange) {
        CitaRequest cita = exchange.getProperty("citaOriginal", CitaRequest.class);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("estado", "PROCESADA");
        response.put("idCita", cita.getIdCita());
        response.put("mensaje", "Cita confirmada integrada correctamente.");
        response.put("pointToPoint", "billing.queue");
        response.put("publishSubscribe", "appointments.events -> notifications.queue, analytics.queue");
        response.put("auditoriaCsv", "data/outbox/auditoria-citas.csv");
        exchange.getMessage().setBody(response);
    }

    private void appendConsumerTrace(Exchange exchange, String consumerName) {
        String payload = exchange.getMessage().getBody(String.class);
        String line = "%s | consumidor=%s | payload=%s%n".formatted(
                LocalDateTime.now().format(LOG_DATE_FORMAT),
                consumerName,
                payload
        );
        exchange.getMessage().setBody(line);
    }

    private String csv(String value) {
        String safeValue = value == null ? "" : value;
        boolean mustQuote = safeValue.contains(",") || safeValue.contains("\"")
                || safeValue.contains("\n") || safeValue.contains("\r");
        if (!mustQuote) {
            return safeValue;
        }
        return "\"" + safeValue.replace("\"", "\"\"") + "\"";
    }
}
