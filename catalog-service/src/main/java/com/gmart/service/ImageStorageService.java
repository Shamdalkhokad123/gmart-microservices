package com.gmart.service;

import com.gmart.web.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Stores and serves uploaded product images on disk with strict content validation
 * (magic-byte sniffing, size limit, random UUID filenames, and path-traversal guards).
 */
@Service
public class ImageStorageService {

    public static final long MAX_BYTES = 5L * 1024 * 1024; // 5 MB

    private static final Pattern SAFE_FILENAME = Pattern.compile("^[a-f0-9-]{36}\\.(jpg|png|webp|gif)$");

    private static final Map<String, MediaType> MEDIA_TYPES = Map.of(
            "jpg", MediaType.IMAGE_JPEG,
            "png", MediaType.IMAGE_PNG,
            "webp", MediaType.parseMediaType("image/webp"),
            "gif", MediaType.IMAGE_GIF
    );

    private final Path productImagesDir;

    public ImageStorageService(@Value("${gmart.uploads.dir:uploads}") String uploadsDir) {
        this.productImagesDir = Path.of(uploadsDir, "products").toAbsolutePath().normalize();
    }

    public StoredImage saveProductImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("Please choose an image file");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BusinessException("Image is too large (max 5 MB)", 413);
        }

        byte[] header = new byte[12];
        int read;
        try (InputStream in = file.getInputStream()) {
            read = in.readNBytes(header, 0, header.length);
        } catch (IOException e) {
            throw new BusinessException("Could not read the uploaded image");
        }

        String ext = detectExtension(header, read);
        if (ext == null) {
            throw new BusinessException("Only JPG, PNG, WebP, or GIF images are supported");
        }

        String filename = UUID.randomUUID() + "." + ext;
        Path target = resolveSafe(filename);
        try {
            Files.createDirectories(productImagesDir);
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new BusinessException("Could not save the uploaded image", 500);
        }

        return new StoredImage(filename, "/api/products/images/" + filename);
    }

    public LoadedImage loadProductImage(String filename) {
        if (filename == null || !SAFE_FILENAME.matcher(filename).matches()) {
            throw new BusinessException("Image not found", 404);
        }
        Path path = resolveSafe(filename);
        if (!Files.isRegularFile(path)) {
            throw new BusinessException("Image not found", 404);
        }
        String ext = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        MediaType mediaType = MEDIA_TYPES.getOrDefault(ext, MediaType.APPLICATION_OCTET_STREAM);
        try {
            return new LoadedImage(Files.readAllBytes(path), mediaType);
        } catch (IOException e) {
            throw new BusinessException("Could not read image", 500);
        }
    }

    private Path resolveSafe(String filename) {
        Path resolved = productImagesDir.resolve(filename).normalize();
        if (!resolved.startsWith(productImagesDir)) {
            throw new BusinessException("Invalid image path", 400);
        }
        return resolved;
    }

    /** Sniffs the actual image format from file magic bytes (never trusts client headers or extensions). */
    static String detectExtension(byte[] header, int len) {
        // JPEG: FF D8 FF
        if (len >= 3
                && (header[0] & 0xFF) == 0xFF
                && (header[1] & 0xFF) == 0xD8
                && (header[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (len >= 8
                && (header[0] & 0xFF) == 0x89
                && header[1] == 'P' && header[2] == 'N' && header[3] == 'G'
                && header[4] == 0x0D && header[5] == 0x0A && header[6] == 0x1A && header[7] == 0x0A) {
            return "png";
        }
        // GIF: GIF87a or GIF89a
        if (len >= 6
                && header[0] == 'G' && header[1] == 'I' && header[2] == 'F'
                && header[3] == '8' && (header[4] == '7' || header[4] == '9') && header[5] == 'a') {
            return "gif";
        }
        // WebP: RIFF....WEBP
        if (len >= 12
                && header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P') {
            return "webp";
        }
        return null;
    }

    public record StoredImage(String filename, String url) {}
    public record LoadedImage(byte[] bytes, MediaType mediaType) {}
}
