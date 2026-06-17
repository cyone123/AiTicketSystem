package com.smartticket.exception;

import com.smartticket.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public Result<Void> handleBusinessException(BusinessException exception) {
        return Result.error(exception.getMessage());
    }

    @ExceptionHandler({
            AccountNotFoundException.class,
            InvalidPasswordException.class,
            PasswordErrorException.class,
            IllegalArgumentException.class
    })
    public Result<Void> handleKnownException(RuntimeException exception) {
        return Result.error(exception.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public Result<Void> handleException(Exception exception) {
        log.error("系统异常", exception);
        return Result.error("系统繁忙，请稍后重试");
    }
}
