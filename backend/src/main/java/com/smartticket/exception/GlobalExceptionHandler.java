package com.smartticket.exception;

import com.smartticket.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public Result<Void> handleBusinessException(BusinessException exception) {
        return Result.error(exception.getMessage());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result<Void> handleNoResourceFoundException(NoResourceFoundException exception) {
        log.warn("请求资源不存在: {}", exception.getResourcePath());
        return Result.error("请求资源不存在");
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
