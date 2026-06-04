package edu.udla.integracion.progreso2.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.udla.integracion.progreso2.model.CitaRequest;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

@Service
public class CitaValidationService {

    private static final Path ERROR_LOG = Paths.get("data", "errors", "citas-rechazadas.log");
    private static final DateTimeFormatter ERROR_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ObjectMapper objectMapper;

    public CitaValidationService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<String> validate(CitaRequest request) {
        List<String> errors = new ArrayList<>();

        if (request == null) {
            errors.add("El payload es obligatorio.");
            return errors;
        }

        requireText(request.getIdCita(), "idCita", errors);
        requireText(request.getPaciente(), "paciente", errors);
        requireText(request.getCorreo(), "correo", errors);
        requireText(request.getEspecialidad(), "especialidad", errors);
        requireText(request.getFechaCita(), "fechaCita", errors);
        requireText(request.getSede(), "sede", errors);

        if (request.getValor() == null || request.getValor().compareTo(BigDecimal.ZERO) <= 0) {
            errors.add("valor debe ser mayor a 0.");
        }

        if (hasText(request.getFechaCita())) {
            try {
                LocalDate.parse(request.getFechaCita());
            } catch (DateTimeParseException exception) {
                errors.add("fechaCita debe tener formato ISO yyyy-MM-dd.");
            }
        }

        return errors;
    }

    public void registerRejected(CitaRequest request, List<String> errors) {
        StringJoiner reasonJoiner = new StringJoiner(" | ");
        for (String error : errors) {
            reasonJoiner.add(error);
        }
        registerError(request, reasonJoiner.toString());
    }

    public void registerError(Object payload, String reason) {
        try {
            Files.createDirectories(ERROR_LOG.getParent());
            String idCita = extractIdCita(payload);
            String line = "%s | idCita=%s | motivo=%s | payload=%s%n".formatted(
                    LocalDateTime.now().format(ERROR_DATE_FORMAT),
                    idCita,
                    reason,
                    toJson(payload)
            );
            Files.writeString(
                    ERROR_LOG,
                    line,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            );
        } catch (IOException exception) {
            throw new IllegalStateException("No se pudo registrar el error de la cita.", exception);
        }
    }

    private void requireText(String value, String field, List<String> errors) {
        if (!hasText(value)) {
            errors.add(field + " es obligatorio.");
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String extractIdCita(Object payload) {
        if (payload instanceof CitaRequest request && hasText(request.getIdCita())) {
            return request.getIdCita();
        }
        return "SIN_ID";
    }

    private String toJson(Object payload) {
        if (payload == null) {
            return "null";
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            return String.valueOf(payload);
        }
    }
}
