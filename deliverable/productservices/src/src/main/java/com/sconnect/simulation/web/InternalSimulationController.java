package com.sconnect.simulation.web;

import com.sconnect.simulation.config.SimulationProperties;
import com.sconnect.simulation.model.SimulationContracts;
import com.sconnect.simulation.model.SimulationContracts.BuiltInCaseDescriptor;
import com.sconnect.simulation.model.SimulationContracts.CancelResponse;
import com.sconnect.simulation.model.SimulationContracts.EngineInfo;
import com.sconnect.simulation.model.SimulationContracts.EngineMetadata;
import com.sconnect.simulation.model.SimulationContracts.Features;
import com.sconnect.simulation.model.SimulationContracts.InternalSimulationErrorResponse;
import com.sconnect.simulation.model.SimulationContracts.ModelValidationRequest;
import com.sconnect.simulation.model.SimulationContracts.ModelValidationResponse;
import com.sconnect.simulation.model.SimulationContracts.SimulationTaskStatusView;
import com.sconnect.simulation.model.SimulationException;
import com.sconnect.simulation.service.BuiltInCaseService;
import com.sconnect.simulation.service.ModelValidationService;
import com.sconnect.simulation.service.PowSyBlLoadFlowSolver;
import com.sconnect.simulation.service.SimTaskOrchestrator;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Internal REST endpoints served by simulation-service on the internal Docker network only.
 * Every request is authenticated by {@link InternalTokenFilter} (X-Internal-Token).
 */
@RestController
@RequestMapping("/internal/simulation/v1")
public class InternalSimulationController {

    private final SimulationProperties properties;
    private final BuiltInCaseService builtInCaseService;
    private final SimTaskOrchestrator orchestrator;
    private final ModelValidationService modelValidationService;

    public InternalSimulationController(SimulationProperties properties,
                                       BuiltInCaseService builtInCaseService,
                                       SimTaskOrchestrator orchestrator,
                                       ModelValidationService modelValidationService) {
        this.properties = properties;
        this.builtInCaseService = builtInCaseService;
        this.orchestrator = orchestrator;
        this.modelValidationService = modelValidationService;
    }

    @GetMapping("/engine")
    public EngineInfo engine() {
        List<String> taskTypes = new ArrayList<>();
        taskTypes.add(SimulationContracts.SimulationTaskType.LOAD_FLOW.name());
        if (properties.isN1Enabled()) {
            taskTypes.add(SimulationContracts.SimulationTaskType.N1_SECURITY_ANALYSIS.name());
        }
        List<String> formats = new ArrayList<>();
        formats.add("XIIDM");
        if (properties.isCustomModelEnabled()) {
            formats.add("IEEE_CDF");
            formats.add("MATPOWER");
        }
        Features features = new Features(
                properties.isCustomModelEnabled(),
                true,
                properties.isN1Enabled(),
                properties.isDiagramEnabled(),
                properties.isCancelEnabled());
        EngineMetadata metadata = PowSyBlLoadFlowSolver.engineMetadata();
        return new EngineInfo(
                PowSyBlLoadFlowSolver.SERVICE_VERSION,
                metadata.powsyblVersion(),
                metadata.solverName(),
                metadata.solverVersion(),
                metadata.jvmVersion(),
                List.copyOf(taskTypes),
                List.copyOf(formats),
                features);
    }

    @GetMapping("/tasks/{taskId}/status")
    public SimulationTaskStatusView taskStatus(@PathVariable String taskId) {
        return orchestrator.getStatus(taskId)
                .orElseThrow(() -> new SimulationException("SIM-404-002",
                        "Task status not found in simulation-service memory",
                        false,
                        "INTERNAL_ERROR",
                        Map.of("taskId", taskId)));
    }

    @PostMapping("/tasks/{taskId}/cancel")
    public ResponseEntity<CancelResponse> cancel(@PathVariable String taskId) {
        if (!properties.isCancelEnabled()) {
            throw new SimulationException("SIM-501-001",
                    "Cancel is not available in this release",
                    false,
                    "INTERNAL_ERROR",
                    Map.of("field", "cancelEnabled"));
        }
        SimulationTaskStatusView view = orchestrator.getStatus(taskId).orElse(null);
        if (view != null && view.status() != SimulationContracts.SimulationTaskStatus.RUNNING) {
            throw new SimulationException("SIM-409-001",
                    "Task is already in a terminal state",
                    false,
                    "INTERNAL_ERROR",
                    Map.of("taskId", taskId, "status", view.status().name()));
        }
        String state = view == null ? "UNKNOWN" : "RUNNING";
        CancelResponse response = new CancelResponse(
                taskId,
                true,
                state,
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    @GetMapping("/built-in")
    public List<BuiltInCaseDescriptor> listBuiltIn() {
        return builtInCaseService.listDescriptors();
    }

    @GetMapping("/built-in/{caseCode}/xiidm")
    public ResponseEntity<byte[]> builtInXiidm(@PathVariable String caseCode) {
        BuiltInCaseService.BuiltInCase builtInCase = builtInCaseService.findCase(caseCode)
                .orElseThrow(() -> new SimulationException("SIM-404-001",
                        "Built-in case not found",
                        false,
                        "INVALID_MODEL",
                        Map.of("caseCode", caseCode)));
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_XML)
                .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(builtInCase.xiidmBytes().length))
                .header("X-Model-Sha256", builtInCase.descriptor().sha256())
                .body(builtInCase.xiidmBytes());
    }

    @PostMapping("/models/validate")
    public ModelValidationResponse validateModel(@RequestBody(required = false) ModelValidationRequest request) {
        return modelValidationService.validate(request);
    }

    @ExceptionHandler(SimulationException.class)
    public ResponseEntity<InternalSimulationErrorResponse> handleSimulationException(SimulationException e,
                                                                                    HttpServletRequest request) {
        return ResponseEntity.status(e.httpStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(e.toInternalResponse(traceId(request)));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<InternalSimulationErrorResponse> handleUnexpected(Exception e,
                                                                           HttpServletRequest request) {
        InternalSimulationErrorResponse body = new InternalSimulationErrorResponse(
                "SIM-500-001",
                "Unexpected internal error",
                traceId(request),
                true,
                Map.of());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    private static String traceId(HttpServletRequest request) {
        String traceId = request.getHeader(InternalTokenFilter.TRACE_HEADER);
        return traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
    }
}
