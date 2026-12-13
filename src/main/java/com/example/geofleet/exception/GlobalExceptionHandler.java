package com.example.geofleet.exception;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

@Slf4j
@ControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(RateLimitExceededException.class)
    public Object handleRateLimit(RateLimitExceededException ex,
                                  HttpServletRequest request,
                                  RedirectAttributes redirectAttributes) {
        return buildResponse(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage(), request, redirectAttributes);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public Object handleNotFound(ResourceNotFoundException ex,
                                 HttpServletRequest request,
                                 RedirectAttributes redirectAttributes) {
        return buildResponse(HttpStatus.NOT_FOUND, ex.getMessage(), request, redirectAttributes);
    }

    @ExceptionHandler({OrderStateException.class, InvalidOtpException.class, IllegalArgumentException.class})
    public Object handleBadRequest(RuntimeException ex,
                                   HttpServletRequest request,
                                   RedirectAttributes redirectAttributes) {
        return buildResponse(HttpStatus.BAD_REQUEST, ex.getMessage(), request, redirectAttributes);
    }

    @ExceptionHandler(NoRiderAvailableException.class)
    public Object handleNoRider(NoRiderAvailableException ex,
                                HttpServletRequest request,
                                RedirectAttributes redirectAttributes) {
        return buildResponse(HttpStatus.CONFLICT, ex.getMessage(), request, redirectAttributes);
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public Object handleLockTimeout(PessimisticLockingFailureException ex,
                                    HttpServletRequest request,
                                    RedirectAttributes redirectAttributes) {
        log.warn("Pessimistic lock contention on path={}: {}", request.getRequestURI(), ex.getMessage());
        return buildResponse(
                HttpStatus.CONFLICT,
                "Resource is currently busy due to a concurrent update. Please try again.",
                request,
                redirectAttributes
        );
    }

    @ExceptionHandler(AccessDeniedException.class)
    public Object handleAccessDenied(AccessDeniedException ex,
                                     HttpServletRequest request,
                                     RedirectAttributes redirectAttributes) {
        return buildResponse(HttpStatus.FORBIDDEN, "You are not authorized to perform this action.", request, redirectAttributes);
    }

    private Object buildResponse(HttpStatus status,
                                 String message,
                                 HttpServletRequest request,
                                 RedirectAttributes redirectAttributes) {
        if (isApiRequest(request)) {
            return ResponseEntity.status(status).body(Map.of(
                    "timestamp", Instant.now().toString(),
                    "status", status.value(),
                    "error", status.getReasonPhrase(),
                    "message", message,
                    "path", request.getRequestURI()
            ));
        }

        redirectAttributes.addFlashAttribute("errorMessage", message);
        return "redirect:" + resolveSafeRedirectPath(request);
    }

    private boolean isApiRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String accept = request.getHeader("Accept");
        return uri.startsWith("/api/") || (accept != null && accept.contains("application/json"));
    }

    private String resolveSafeRedirectPath(HttpServletRequest request) {
        String referer = request.getHeader("Referer");
        if (referer != null && !referer.isBlank()) {
            try {
                URI uri = URI.create(referer);
                String path = uri.getPath();
                if (path != null && path.startsWith("/") && !path.startsWith("//")) {
                    return uri.getQuery() != null ? path + "?" + uri.getQuery() : path;
                }
            } catch (IllegalArgumentException ignored) {
                // Fall back to /dashboard below
            }
        }
        return "/dashboard";
    }
}