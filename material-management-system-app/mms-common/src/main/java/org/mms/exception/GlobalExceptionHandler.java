package org.mms.exception;

import org.mms.pojo.util.ResponseMessage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    @ResponseBody
    public ResponseMessage<?> handleBusinessException(Exception e,
                                                     HttpServletRequest request,
                                                     HttpServletResponse response) {

        logger.warn("an business exception occurred: \n\t{}", e.toString());

        response.setStatus(HttpStatus.BAD_REQUEST.value());
        return ResponseMessage.error(HttpStatus.BAD_REQUEST.value(), e.getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    @ResponseBody
    public ResponseMessage<?> handleDataIntegrityViolationException(DataIntegrityViolationException e,
                                                                     HttpServletRequest request,
                                                                     HttpServletResponse response) {

        int code = e.getMostSpecificCause() instanceof java.sql.SQLException sql ? sql.getErrorCode() : 0;
        String message = switch (code) {
            case 1062 -> "唯一字段重复，请检查数据";
            case 1451, 1452 -> "关联记录不存在或仍在使用";
            case 3819 -> "数据不符合约束";
            default -> "数据完整性校验失败";
        };
        response.setStatus(HttpStatus.CONFLICT.value());
        return ResponseMessage.error(HttpStatus.CONFLICT.value(), message);
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseMessage<?> handleStatus(org.springframework.web.server.ResponseStatusException e,
                                            HttpServletResponse response) {
        response.setStatus(e.getStatusCode().value());
        return ResponseMessage.error(e.getStatusCode().value(), e.getReason());
    }

    @ExceptionHandler(Exception.class)
    @ResponseBody
    public ResponseMessage<?> handleException(Exception e,
                                             HttpServletRequest request,
                                             HttpServletResponse response) {

        String trace = request.getHeader("X-Request-Id");
        if (trace == null || !trace.matches("[a-f0-9-]{36}")) trace = java.util.UUID.randomUUID().toString();
        logger.error("Unhandled request error {}", trace, e);
        response.setStatus(HttpStatus.INTERNAL_SERVER_ERROR.value());
        return ResponseMessage.error(HttpStatus.INTERNAL_SERVER_ERROR.value(), "服务异常，追踪号 " + trace);
    }
}
