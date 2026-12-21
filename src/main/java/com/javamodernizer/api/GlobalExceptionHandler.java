package com.javamodernizer.api;

import com.javamodernizer.api.dto.ConvertResponse;
import com.javamodernizer.engine.ConversionError;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Locale;

/**
 * Global error handling. API requests ({@code /convert}, {@code /health},
 * {@code /actuator/**}) always receive the {@link ConvertResponse} JSON shape
 * with no stack traces; browser page requests receive the friendly error page.
 */
@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ConvertResponse> handleApiException(ApiException ex) {
        return json(ex.status(), ex.error());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ConvertResponse> handleUnreadable(HttpMessageNotReadableException ex) {
        log.debug("Unreadable request body: {}", ex.getMessage());
        return json(HttpStatus.BAD_REQUEST, ConversionError.of(
                "Request body is missing or is not valid JSON. Expected {\"code\": \"...\", \"targetVersion\": 17, \"enabledRules\": [...]}."));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ConvertResponse> handleMediaType(HttpMediaTypeNotSupportedException ex) {
        return json(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ConversionError.of("Content-Type must be application/json."));
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ConvertResponse> handleBadParameter(Exception ex) {
        return json(HttpStatus.BAD_REQUEST, ConversionError.of("Invalid request parameter."));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public Object handleNotFound(NoResourceFoundException ex, HttpServletRequest request) {
        if (isApiRequest(request)) {
            return json(HttpStatus.NOT_FOUND, ConversionError.of("Resource not found."));
        }
        return errorView(HttpStatus.NOT_FOUND, "Page not found", "The page you requested does not exist.", request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public Object handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        if (isApiRequest(request)) {
            return json(HttpStatus.METHOD_NOT_ALLOWED, ConversionError.of("HTTP method not supported for this endpoint."));
        }
        return errorView(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed", "That HTTP method is not supported here.", request);
    }

    @ExceptionHandler(Exception.class)
    public Object handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled error while processing {} {}", request.getMethod(), request.getRequestURI(), ex);
        if (isApiRequest(request)) {
            return json(HttpStatus.INTERNAL_SERVER_ERROR, ConversionError.of("Unexpected server error. Please try again."));
        }
        return errorView(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong",
                "An unexpected error occurred. Please try again.", request);
    }

    private ResponseEntity<ConvertResponse> json(HttpStatus status, ConversionError error) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ConvertResponse.failure(error));
    }

    private ModelAndView errorView(HttpStatus status, String title, String message, HttpServletRequest request) {
        ModelAndView view = new ModelAndView("error");
        view.setStatus(status);
        view.addObject("status", status.value());
        view.addObject("error", title);
        view.addObject("message", message);
        view.addObject("path", request.getRequestURI());
        return view;
    }

    private boolean isApiRequest(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.equals("/convert") || path.equals("/convert-project") || path.equals("/health")
                || path.startsWith("/actuator") || path.startsWith("/api/")) {
            return true;
        }
        String accept = request.getHeader("Accept");
        if (accept == null) {
            return false;
        }
        String lower = accept.toLowerCase(Locale.ROOT);
        return lower.contains("application/json") && !lower.contains("text/html");
    }
}
