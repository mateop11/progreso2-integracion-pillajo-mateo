package edu.udla.integracion.progreso2.controller;

import edu.udla.integracion.progreso2.model.CitaRequest;
import edu.udla.integracion.progreso2.service.CitaValidationService;
import org.apache.camel.ProducerTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/citas")
public class CitaController {

    private final ProducerTemplate producerTemplate;
    private final CitaValidationService validationService;

    public CitaController(ProducerTemplate producerTemplate, CitaValidationService validationService) {
        this.producerTemplate = producerTemplate;
        this.validationService = validationService;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> registrarCita(@RequestBody CitaRequest request) {
        List<String> errors = validationService.validate(request);
        if (!errors.isEmpty()) {
            validationService.registerRejected(request, errors);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("estado", "RECHAZADA");
            response.put("idCita", request != null ? request.getIdCita() : null);
            response.put("errores", errors);
            return ResponseEntity
                    .status(HttpStatus.BAD_REQUEST)
                    .body(response);
        }

        Map<String, Object> response = producerTemplate.requestBody(
                "direct:procesar-cita-confirmada",
                request,
                Map.class
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
