package cn.chuangquan.media;

import cn.chuangquan.Api;
import cn.chuangquan.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

@RestController
public class MediaController {
    private final AuthService auth;
    private final MediaAssets assets;
    private final MediaTickets tickets;
    private final JdbcTemplate database;
    private final String scope;
    private final boolean local;

    public MediaController(AuthService auth, MediaAssets assets, MediaTickets tickets, JdbcTemplate database,
                           @Value("${app.scope}") String scope, @Value("${app.auth.mode}") String authMode) {
        this.auth = auth;
        this.assets = assets;
        this.tickets = tickets;
        this.database = database;
        this.scope = scope;
        this.local = "local".equals(authMode);
    }

    @PostMapping("/api/app/v1/media/ticket")
    public Object issueTicket(HttpServletRequest request) {
        long ownerId = auth.appUser(request);
        requireCloud();
        String id = UUID.randomUUID().toString();
        String ticket = tickets.issue("upload", id, ownerId);
        return Api.ok(Map.of("ticket", ticket, "cloudPath", MediaAssets.stagingKey(id)));
    }

    @PostMapping("/api/app/v1/media/complete")
    public Object complete(HttpServletRequest request, @RequestBody UploadCompletion completion) {
        long ownerId = auth.appUser(request);
        requireCloud();
        MediaTickets.Ticket grant = tickets.read(completion.ticket(), "upload");
        if (grant.ownerId() != ownerId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "请使用当前账号的图片上传凭证");
        }
        return Api.ok(Map.of("fileId", assets.completeCloudUpload(grant.fileId(), ownerId, completion.cloudFileId())));
    }

    @PostMapping(path = "/api/app/v1/media/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Object localUpload(HttpServletRequest request, @RequestParam("file") MultipartFile file) {
        if (!local) {
            throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "请使用微信云存储上传图片");
        }
        return save(UUID.randomUUID().toString(), "APP", auth.appUser(request), file);
    }

    @PostMapping(path = "/api/admin/v1/media/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Object staffUpload(HttpServletRequest request, @RequestParam("file") MultipartFile file) {
        return save(UUID.randomUUID().toString(), "ADMIN", auth.adminWrite(request), file);
    }

    @GetMapping("/api/app/v1/media/url")
    public Object appCover(HttpServletRequest request, @RequestParam String fileId) {
        auth.appUser(request);
        assets.requireExists(fileId);
        Long count = database.queryForObject(
                "SELECT COUNT(*) FROM article WHERE cover_file_id = ? AND status = 'PUBLISHED'", Long.class, fileId);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "请选择已发布的风采图片");
        }
        return Api.ok(Map.of("url", displayUrl(fileId)));
    }

    /** 志愿者头像等本人上传的图片，只对上传者本人可见。 */
    @GetMapping("/api/app/v1/media/avatar")
    public Object avatar(HttpServletRequest request, @RequestParam String fileId) {
        long ownerId = auth.appUser(request);
        assets.requireOwned(fileId, ownerId);
        return Api.ok(Map.of("url", displayUrl(fileId)));
    }

    private String displayUrl(String fileId) {
        return local ? contentUrl(fileId) : assets.presignedUrl(fileId);
    }

    @GetMapping("/api/admin/v1/media/url")
    public Object staffPreview(HttpServletRequest request, @RequestParam String fileId) {
        auth.adminUser(request);
        assets.requireExists(fileId);
        return Api.ok(Map.of("url", contentUrl(fileId)));
    }

    @GetMapping(path = "/api/media/content", produces = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<byte[]> content(@RequestParam String ticket) {
        gateway();
        MediaTickets.Ticket grant = tickets.read(ticket, "view");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .body(assets.read(grant.fileId()));
    }

    private Object save(String id, String kind, long ownerId, MultipartFile file) {
        return Api.ok(Map.of("fileId", assets.save(id, kind, ownerId, ImageSanitizer.jpeg(file))));
    }

    private String contentUrl(String fileId) {
        return "/api/media/content?ticket=" + tickets.issue("view", fileId, 0);
    }

    private void requireCloud() {
        if (local) {
            throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "本机演示请使用本机图片上传入口");
        }
    }

    private void gateway() {
        if ("app".equals(scope)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "请使用管理后台图片网关");
        }
    }

    public record UploadCompletion(String ticket, String cloudFileId) { }
}
