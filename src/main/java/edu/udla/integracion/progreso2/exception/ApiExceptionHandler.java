package edu.udla.integracion.progreso2.exception;

import edu.udla.integracion.progreso2.service.CitaValidationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    private final CitaValidationService validationService;

    public ApiExceptionHandler(CitaValidationService validationService) {
        this.validationService = validationService;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleMalformedJson(HttpMessageNotReadableException exception) {
        String reason = "Payload JSON invalido o con tipos de datos incorrectos.";
        validationService.registerError("PAYLOAD_NO_DESERIALIZADO", reason);
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(Map.of(
                        "estado", "RECHAZADA",
                        "motivo", reason
                ));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleProcessingError(Exception exception) {
        validationService.registerError("ERROR_PROCESAMIENTO", exception.getMessage());
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of(
                        "estado", "ERROR",
                        "motivo", "No se pudo procesar la cita. Revise data/errors/citas-rechazadas.log."
                ));
    }
}
