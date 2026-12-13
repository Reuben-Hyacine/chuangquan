package cn.chuangquan;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

@RestControllerAdvice
public class ApiErrors {
    private static final Logger LOGGER = LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> domain(ApiException error) {
        return error(error.status(), error.getMessage());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> responseStatus(ResponseStatusException error) {
        return error(error.getStatusCode().value(), error.getReason() == null ? "请检查操作条件" : error.getReason());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingRequestValueException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, Object>> input(Exception error) {
        return error(400, "请检查提交内容和字段格式");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> tooLarge(MaxUploadSizeExceededException error) {
        return error(413, "请选择较小的图片重新上传");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> missing(Exception error) {
        return error(404, "请检查访问地址");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> unexpected(Exception error) {
        String trace = java.util.UUID.randomUUID().toString();
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String detail = root.getMessage() == null ? "" : root.getMessage().replace('\n', ' ');
        if (detail.length() > 400) detail = detail.substring(0, 400);
        LOGGER.error("Request failure [{}] ({}) {}", trace, error.getClass().getSimpleName(), detail);
        Map<String, Object> body = Api.body(50000, "服务处理遇到问题，请稍后重试", null);
        body.put("traceId", trace);
        return ResponseEntity.internalServerError().body(body);
    }

    private ResponseEntity<Map<String, Object>> error(int status, String message) {
        return ResponseEntity.status(status).body(Api.body(status * 100 + 1, message, null));
    }
}
