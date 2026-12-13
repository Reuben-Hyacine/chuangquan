package cn.chuangquan.media;

import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;

final class ImageSanitizer {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final long MAX_PIXELS = 20_000_000;
    private static final int OUTPUT_EDGE = 1600;

    private ImageSanitizer() { }

    static byte[] jpeg(MultipartFile file) {
        checkSize(file.getSize());
        try (InputStream stream = file.getInputStream()) {
            return jpeg(stream);
        } catch (IOException invalid) {
            throw invalidFormat();
        }
    }

    static void checkSize(long bytes) {
        if (bytes < 1 || bytes > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择 2 MB 以内的图片");
        }
    }

    static byte[] jpeg(InputStream stream) {
        try (MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(stream)) {
            Iterator<ImageReader> formats = ImageIO.getImageReaders(input);
            if (!formats.hasNext()) {
                throw invalidFormat();
            }
            ImageReader reader = formats.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName();
                if (!"JPEG".equalsIgnoreCase(format) && !"PNG".equalsIgnoreCase(format)) {
                    throw invalidFormat();
                }
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请缩小图片尺寸后重试");
                }
                return encode(reader.read(0), width, height);
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException invalid) {
            throw invalidFormat();
        }
    }

    private static byte[] encode(BufferedImage source, int width, int height) throws IOException {
        double scale = Math.min(1.0, (double) OUTPUT_EDGE / Math.max(width, height));
        BufferedImage clean = new BufferedImage(Math.max(1, (int) Math.round(width * scale)),
                Math.max(1, (int) Math.round(height * scale)), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = clean.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, clean.getWidth(), clean.getHeight());
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, clean.getWidth(), clean.getHeight(), null);
        } finally {
            graphics.dispose();
            source.flush();
        }
        try (ByteArrayOutputStream image = new ByteArrayOutputStream()) {
            ImageIO.write(clean, "jpg", image);
            return image.toByteArray();
        } finally {
            clean.flush();
        }
    }

    private static ResponseStatusException invalidFormat() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择有效的 JPEG 或 PNG 图片");
    }
}
