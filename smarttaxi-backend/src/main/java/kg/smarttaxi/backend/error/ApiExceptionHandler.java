package kg.smarttaxi.backend.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Превращает ApiException в JSON {status, error, message} с правильным
 * HTTP-кодом. Раньше любая ошибка (нет маршрута, пустой адрес) давала
 * HTTP 500 без текста, и клиент показывал пользователю мусор.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> integrityConflict(DataIntegrityViolationException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError(409, "Conflict",
                        "Операция конфликтует с существующими данными или ограничениями."));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiError> databaseUnavailable(DataAccessException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ApiError(503, "Service Unavailable",
                        "Не удалось выполнить запрос к базе данных."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> invalid(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(new ApiError(400,"Bad Request",e.getMessage()));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> handleApiException(ApiException e) {

        HttpStatus status = e.getStatus();

        return ResponseEntity
                .status(status)
                .body(new ApiError(
                        status.value(),
                        status.getReasonPhrase(),
                        e.getMessage()
                ));
    }
}
