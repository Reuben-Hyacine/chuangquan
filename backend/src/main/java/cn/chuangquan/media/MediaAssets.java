package cn.chuangquan.media;

import com.qcloud.cos.COSClient;
import com.qcloud.cos.ClientConfig;
import com.qcloud.cos.auth.BasicCOSCredentials;
import com.qcloud.cos.exception.CosServiceException;
import com.qcloud.cos.http.HttpMethodName;
import com.qcloud.cos.http.HttpProtocol;
import com.qcloud.cos.model.COSObject;
import com.qcloud.cos.model.ObjectMetadata;
import com.qcloud.cos.region.Region;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.Duration;
import java.net.URI;
import java.util.Date;
import java.util.UUID;

@Service
public class MediaAssets {
    private static final Logger LOGGER = LoggerFactory.getLogger(MediaAssets.class);
    private final JdbcTemplate database;
    private final TransactionTemplate transactions;
    private final Path folder;
    private final String bucket;
    private final COSClient cloud;

    public MediaAssets(JdbcTemplate database, TransactionTemplate transactions,
                       @Value("${CQ_MEDIA_PATH:./data/media}") String folder,
                       @Value("${CQ_COS_BUCKET:}") String bucket,
                       @Value("${CQ_COS_REGION:}") String region,
                       @Value("${CQ_COS_SECRET_ID:}") String secretId,
                       @Value("${CQ_COS_SECRET_KEY:}") String secretKey,
                       @Value("${app.auth.mode}") String authMode) {
        this.database = database;
        this.transactions = transactions;
        this.folder = Path.of(folder).toAbsolutePath().normalize();
        this.bucket = bucket;
        if ("cloud".equals(authMode) && (bucket.isBlank() || region.isBlank() || secretId.isBlank() || secretKey.isBlank())) {
            throw new IllegalArgumentException("请补全云端私有 COS 存储配置");
        }
        if (bucket.isBlank()) {
            cloud = null;
        } else {
            ClientConfig client = new ClientConfig(new Region(region));
            client.setHttpProtocol(HttpProtocol.https);
            cloud = new COSClient(new BasicCOSCredentials(secretId, secretKey), client);
        }
    }

    @PostConstruct
    void prepare() throws IOException {
        if (cloud == null) {
            Files.createDirectories(folder);
        }
        database.execute("""
                CREATE TABLE IF NOT EXISTS media_asset (
                    id VARCHAR(36) PRIMARY KEY,
                    owner_kind VARCHAR(12) NOT NULL,
                    owner_id BIGINT NOT NULL,
                    uploaded_at BIGINT NOT NULL
                )
                """);
    }

    @PreDestroy
    void close() {
        if (cloud != null) {
            cloud.shutdown();
        }
    }

    public void requireOwned(String fileId, long userId) {
        requireOwner(fileId, "APP", userId);
    }

    public void requireAdminUpload(String fileId, long adminId) {
        requireOwner(fileId, "ADMIN", adminId);
    }

    public void requireOwner(String fileId, String ownerKind, long ownerId) {
        validateId(fileId);
        if (!existsOwned(fileId, ownerKind, ownerId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "请选择当前账号上传的图片");
        }
    }

    private boolean existsOwned(String fileId, String ownerKind, long ownerId) {
        Long count = database.queryForObject(
                "SELECT COUNT(*) FROM media_asset WHERE id = ? AND owner_kind = ? AND owner_id = ?",
                Long.class, fileId, ownerKind, ownerId);
        return count != null && count > 0;
    }

    public void requireExists(String fileId) {
        validateId(fileId);
        Long count = database.queryForObject("SELECT COUNT(*) FROM media_asset WHERE id = ?", Long.class, fileId);
        if (count == null || count == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "请刷新图片列表");
        }
    }

    public String save(String fileId, String kind, long ownerId, byte[] image) {
        validateId(fileId);
        try {
            transactions.executeWithoutResult(status -> {
                database.update("INSERT INTO media_asset (id, owner_kind, owner_id, uploaded_at) VALUES (?, ?, ?, ?)",
                        fileId, kind, ownerId, Instant.now().getEpochSecond());
                write(fileId, image);
            });
        } catch (DuplicateKeyException existing) {
            requireOwner(fileId, kind, ownerId);
        }
        return fileId;
    }

    static String stagingKey(String fileId) {
        validateId(fileId);
        return "cq-staging/" + objectName(fileId);
    }

    String completeCloudUpload(String fileId, long ownerId, String cloudFileId) {
        String key = stagingKey(fileId);
        requireCloudPath(cloudFileId, key);
        if (cloud == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "请配置微信云存储关联存储桶");
        }
        if (existsOwned(fileId, "APP", ownerId)) {
            deleteStaging(key);
            return fileId;
        }

        byte[] clean;
        try (COSObject object = cloud.getObject(bucket, key)) {
            ImageSanitizer.checkSize(object.getObjectMetadata().getContentLength());
            byte[] bounded = object.getObjectContent().readNBytes(ImageSanitizer.MAX_BYTES + 1);
            ImageSanitizer.checkSize(bounded.length);
            clean = ImageSanitizer.jpeg(new ByteArrayInputStream(bounded));
        } catch (ResponseStatusException invalid) {
            deleteStaging(key);
            throw invalid;
        } catch (CosServiceException failure) {
            if (failure.getStatusCode() == 404) {
                if (existsOwned(fileId, "APP", ownerId)) {
                    return fileId;
                }
                throw new ResponseStatusException(HttpStatus.CONFLICT, "请完成云存储上传后重试");
            }
            throw storageUnavailable();
        } catch (IOException | RuntimeException failure) {
            throw storageUnavailable();
        }

        String saved = save(fileId, "APP", ownerId, clean);
        deleteStaging(key);
        return saved;
    }

    String publishedCoverUrl(String fileId) {
        return presignedUrl(fileId);
    }

    String presignedUrl(String fileId) {
        validateId(fileId);
        if (cloud == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "请配置图片的云存储");
        }
        try {
            Date expiry = Date.from(Instant.now().plus(Duration.ofMinutes(5)));
            return cloud.generatePresignedUrl(bucket, finalKey(fileId), expiry, HttpMethodName.GET).toExternalForm();
        } catch (RuntimeException failure) {
            throw storageUnavailable();
        }
    }

    private static void requireCloudPath(String cloudFileId, String key) {
        if (cloudFileId != null && cloudFileId.length() <= 400) {
            try {
                URI id = URI.create(cloudFileId);
                if ("cloud".equals(id.getScheme()) && id.getRawAuthority() != null && id.getRawUserInfo() == null
                        && id.getPort() < 0 && id.getRawFragment() == null && id.getRawQuery() == null
                        && ("/" + key).equals(id.getRawPath())) {
                    return;
                }
            } catch (IllegalArgumentException invalid) {
                // 按票据绑定的路径识别上传对象。
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提交当前上传凭证对应的图片");
    }

    private void deleteStaging(String key) {
        try {
            cloud.deleteObject(bucket, key);
        } catch (RuntimeException failure) {
            LOGGER.warn("暂存图片交由存储生命周期清理，原因类型：{}", failure.getClass().getSimpleName());
        }
    }

    public byte[] read(String fileId) {
        requireExists(fileId);
        try {
            if (cloud == null) {
                return Files.readAllBytes(folder.resolve(objectName(fileId)));
            }
            try (COSObject object = cloud.getObject(bucket, finalKey(fileId))) {
                return object.getObjectContent().readAllBytes();
            }
        } catch (IOException | RuntimeException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "图片读取暂时受限，请稍后重试");
        }
    }

    private void write(String fileId, byte[] data) {
        try {
            if (cloud == null) {
                Files.write(folder.resolve(objectName(fileId)), data);
                return;
            }
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentLength(data.length);
            metadata.setContentType("image/jpeg");
            cloud.putObject(bucket, finalKey(fileId), new ByteArrayInputStream(data), metadata);
        } catch (IOException | RuntimeException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "图片保存暂时受限，请稍后重试");
        }
    }

    private static String objectName(String fileId) {
        return fileId + ".jpg";
    }

    private static String finalKey(String fileId) {
        return "chuangquan/" + objectName(fileId);
    }

    private static ResponseStatusException storageUnavailable() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "图片云存储暂缓响应，请稍后重试");
    }

    private static void validateId(String fileId) {
        try {
            if (fileId != null && fileId.equals(UUID.fromString(fileId).toString())) {
                return;
            }
        } catch (IllegalArgumentException ignored) {
            // 图片标识统一使用标准 UUID。
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择已上传的图片");
    }
}
