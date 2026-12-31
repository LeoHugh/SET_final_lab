// SPDX-FileCopyrightText: Copyright SConnect, Inc.
// SPDX-License-Identifier: BUSL-1.1
package com.sconnect.server.simulation.web;

import com.sconnect.server.queue.util.ScCoreComponent;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorCode;
import com.sconnect.server.simulation.model.CoreSimulationContracts.SimulationErrorResponse;
import com.sconnect.server.simulation.model.CoreSimulationException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Maps every exception raised by {@link SimulationController} to the 7-field frozen
 * {@link SimulationErrorResponse}. Never leaks stack traces or filesystem paths to clients.
 */
@ScCoreComponent
@RestControllerAdvice(assignableTypes = {SimulationController.class, SimulationAdminController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SimulationExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(SimulationExceptionHandler.class);
    private static final String TRACE_HEADER = "X-Trace-Id";

    @ExceptionHandler(CoreSimulationException.class)
    public ResponseEntity<SimulationErrorResponse> handleSimulationException(CoreSimulationException e,
                                                                              HttpServletRequest request) {
        return respond(e.getHttpStatus(), e.toErrorResponse(traceId(request)));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<SimulationErrorResponse> handleAccessDenied(AccessDeniedException e,
                                                                      HttpServletRequest request) {
        CoreSimulationException forbidden = CoreSimulationException.forbiddenRole();
        return respond(forbidden.getHttpStatus(), forbidden.toErrorResponse(traceId(request)));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            MissingServletRequestPartException.class,
            MultipartException.class})
    public ResponseEntity<SimulationErrorResponse> handleBadRequest(Exception e, HttpServletRequest request) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (e instanceof MethodArgumentTypeMismatchException mismatch) {
            details.put("field", mismatch.getName());
        } else if (e instanceof MissingServletRequestParameterException missing) {
            details.put("field", missing.getParameterName());
        } else if (e instanceof MissingServletRequestPartException missingPart) {
            details.put("field", missingPart.getRequestPartName());
        } else if (e instanceof MultipartException) {
            details.put("field", "file");
        }
        CoreSimulationException invalidArgument = new CoreSimulationException(SimulationErrorCode.INVALID_ARGUMENT,
                "Invalid request parameter or body", details);
        return respond(invalidArgument.getHttpStatus(), invalidArgument.toErrorResponse(traceId(request)));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<SimulationErrorResponse> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException e,
                                                                                HttpServletRequest request) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("field", "file");
        CoreSimulationException tooLarge = new CoreSimulationException(SimulationErrorCode.MODEL_FILE_TOO_LARGE,
                "Uploaded model file exceeds the 20 MB limit", details);
        return respond(tooLarge.getHttpStatus(), tooLarge.toErrorResponse(traceId(request)));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<SimulationErrorResponse> handleUnexpected(Exception e, HttpServletRequest request) {
        String traceId = traceId(request);
        log.error("Unhandled simulation error [traceId={}]", traceId, e);
        CoreSimulationException internal = CoreSimulationException.internalError();
        return respond(internal.getHttpStatus(), internal.toErrorResponse(traceId));
    }

    private static ResponseEntity<SimulationErrorResponse> respond(int status, SimulationErrorResponse body) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    static String traceId(HttpServletRequest request) {
        String header = request == null ? null : request.getHeader(TRACE_HEADER);
        return header == null || header.isBlank() ? UUID.randomUUID().toString() : header;
    }
}
