package com.team.shop.exception;

import com.team.shop.dto.ApiResponse;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理：将异常统一映射为 { code, message, data } 结构。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiBusinessException.class)
    public ResponseEntity<ApiResponse<Object>> handleBusinessResponse(ApiBusinessException e) {
        return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getCode(), e.getMessage(), e.getData()));
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnauthorized(UnauthorizedException e) {
        return build(HttpStatus.UNAUTHORIZED, 40101, e.getMessage());
    }

    @ExceptionHandler(AuthenticationFailureException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthenticationFailure(AuthenticationFailureException e) {
        return build(HttpStatus.UNAUTHORIZED, 40102, e.getMessage());
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ApiResponse<Void>> handleForbidden(ForbiddenException e) {
        return build(HttpStatus.FORBIDDEN, 40302, e.getMessage());
    }

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(NotFoundException e) {
        return build(HttpStatus.NOT_FOUND, e.getCode(), e.getMessage());
    }

    @ExceptionHandler(StateConflictException.class)
    public ResponseEntity<ApiResponse<Void>> handleStateConflict(StateConflictException e) {
        return build(HttpStatus.CONFLICT, e.getCode(), e.getMessage());
    }

    @ExceptionHandler(PaginationException.class)
    public ResponseEntity<ApiResponse<Void>> handlePagination(PaginationException e) {
        return build(HttpStatus.BAD_REQUEST, 40003, e.getMessage());
    }

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBiz(BizException e) {
        return build(HttpStatus.BAD_REQUEST, 40001, e.getMessage());
    }

    @ExceptionHandler(ImageTooLargeException.class)
    public ResponseEntity<ApiResponse<Void>> handleImageTooLarge(ImageTooLargeException e) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE, 41301, e.getMessage());
    }

    @ExceptionHandler(UnsupportedImageException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnsupportedImage(UnsupportedImageException e) {
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, 41501, e.getMessage());
    }

    @ExceptionHandler(UnsupportedRichTextException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnsupportedRichText(UnsupportedRichTextException e) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, 42201, e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(fe -> fe.getField() + " " + fe.getDefaultMessage())
                .orElse("参数校验失败");
        return build(HttpStatus.BAD_REQUEST, 40001, msg);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraint(ConstraintViolationException e) {
        String msg = e.getConstraintViolations().stream()
                .findFirst()
                .map(v -> v.getMessage())
                .orElse("参数校验失败");
        return build(HttpStatus.BAD_REQUEST, 40001, msg);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return build(HttpStatus.BAD_REQUEST, 40002, "参数格式不正确：" + e.getName());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleUploadSize(MaxUploadSizeExceededException e) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE, 41301, "单张图片不能超过 5MB");
    }

    @ExceptionHandler({MissingServletRequestPartException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ApiResponse<Void>> handleMissing(Exception e) {
        return build(HttpStatus.BAD_REQUEST, 40001, "缺少必填请求字段");
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, HttpMediaTypeNotSupportedException.class})
    public ResponseEntity<ApiResponse<Void>> handleInvalidBody(Exception e) {
        for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof BizException business) return build(HttpStatus.BAD_REQUEST, 40001, business.getMessage());
            if (cause instanceof ApiBusinessException business) return build(HttpStatus.valueOf(business.getStatus()), business.getCode(), business.getMessage());
        }
        return build(HttpStatus.BAD_REQUEST, 40002, "请求体格式不正确或缺失");
    }

    /** BUG-005：错误 HTTP 方法此前落入兜底 500，改为明确的 405 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return build(HttpStatus.METHOD_NOT_ALLOWED, 405, "请求方法不支持：" + e.getMethod());
    }

    /** A path nothing serves (a typo, an empty id) is the caller's 404, not a server error worth an ERROR log. */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException e) {
        return build(HttpStatus.NOT_FOUND, 404, "接口或资源不存在");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnknown(Exception e) {
        log.error("未处理异常", e);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, 50000, "服务器内部错误");
    }

    private ResponseEntity<ApiResponse<Void>> build(HttpStatus status, int code, String message) {
        return ResponseEntity.status(status).body(ApiResponse.error(code, message));
    }
}
