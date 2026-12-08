package ru.hotel.web;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.ModelAndView;

/** Возвращает безопасные ошибки HTML-форм и JSON-интерфейса. */
@ControllerAdvice
class HotelErrorAdvice {

    @ExceptionHandler(HotelException.class)
    Object hotel(HotelException error, HttpServletRequest request) {
        return render(error.status(), error.getMessage(), List.of(), request);
    }

    @ExceptionHandler(BindException.class)
    Object fields(BindException error, HttpServletRequest request) {
        var fields = error.getFieldErrors().stream().map(field -> {
            String message = field.isBindingFailure() ? "Неверный формат." : field.getDefaultMessage();
            return Map.of("field", field.getField(), "message", message == null ? "Неверное значение." : message);
        }).toList();
        return render(HttpStatus.BAD_REQUEST, "Проверьте обязательные поля, даты и числовые значения.",
                fields, request);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            ServletRequestBindingException.class, HandlerMethodValidationException.class})
    Object invalid(HttpServletRequest request) {
        return render(HttpStatus.BAD_REQUEST, "Проверьте формат и наличие обязательных параметров.", List.of(), request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    Object database(DataIntegrityViolationException error, HttpServletRequest request) {
        Throwable source = error.getMostSpecificCause();
        String message = "Изменение не сохранено. Проверьте состояние выбранной записи.";
        if (source instanceof SQLException sql) {
            message = switch (String.valueOf(sql.getSQLState())) {
                case "23P01" -> "Выбранный период пересекается с действующим бронированием.";
                case "23505" -> "Запись с таким значением уже существует или номер занят.";
                case "23503" -> "Связанная запись отсутствует или была изменена.";
                default -> message;
            };
        }
        return render(HttpStatus.CONFLICT, message, List.of(), request);
    }

    private static Object render(HttpStatus status, String message, List<Map<String, String>> fields,
                                 HttpServletRequest request) {
        if (request.getServletPath().startsWith("/api/")) {
            return ResponseEntity.status(status).body(Map.of("status", status.value(), "message", message, "errors", fields));
        }
        var error = new ModelAndView("error", status);
        error.addObject("status", status.value());
        error.addObject("message", message);
        error.addObject("fields", fields);
        return error;
    }
}
