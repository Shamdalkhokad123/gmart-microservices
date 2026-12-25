package com.gmart.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Makes an uploaded JPG or PNG smaller to download: at most {@link #MAX_SIDE} pixels on its longest
 * side, saved as JPG, or as PNG when parts of it are see-through.
 *
 * <p>The upload is returned unchanged when it cannot be read, when shrinking would not save much, and
 * for WebP (already compact, and Java cannot read it) and GIF (may be animated).
 */
final class ImageShrinker {

    /** Sharp on a high-density screen at the size of the product page photo. */
    static final int MAX_SIDE = 1200;

    private static final float JPEG_QUALITY = 0.82f;
    /** Larger pictures are left alone: unpacking them could use up the server's memory. */
    private static final long MAX_PIXELS = 52_000_000;
    /** Above this, pixels are skipped while reading to keep memory use low. Fits a 12 MP phone photo. */
    private static final long MAX_PIXELS_IN_MEMORY = 13_000_000;

    private static final Logger log = LoggerFactory.getLogger(ImageShrinker.class);

    private ImageShrinker() {}

    record Result(byte[] bytes, String ext) {}

    /** One at a time: an unpacked photo takes far more memory than the uploaded file. */
    static synchronized Result shrink(byte[] original, String ext) {
        Result unchanged = new Result(original, ext);
        if (!ext.equals("jpg") && !ext.equals("png")) {
            return unchanged;
        }
        try {
            BufferedImage source = read(original, ext);
            if (source == null) {
                return unchanged;
            }
            boolean seeThrough = isSeeThrough(source);
            BufferedImage scaled = scale(source, seeThrough);
            if (ext.equals("jpg")) {
                scaled = turnUpright(scaled, exifOrientation(original));
            }
            Result smaller = seeThrough
                    ? new Result(writePng(scaled), "png")
                    : new Result(writeJpeg(scaled), "jpg");
            // Saving again costs a little quality, so it has to be worth it
            return smaller.bytes().length < original.length * 0.9 ? smaller : unchanged;
        } catch (IOException | RuntimeException e) {
            log.warn("Could not shrink an uploaded {} image, keeping it as it is: {}", ext, e.toString());
            return unchanged;
        }
    }

    private static BufferedImage read(byte[] bytes, String ext) throws IOException {
        ImageReader reader = ImageIO.getImageReadersByFormatName(ext).next();
        try (var in = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(in, true, true);
            long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
            if (pixels > MAX_PIXELS) {
                return null;
            }
            int step = 1;
            while (pixels / ((long) step * step) > MAX_PIXELS_IN_MEMORY) {
                step++;
            }
            ImageReadParam param = reader.getDefaultReadParam();
            param.setSourceSubsampling(step, step, 0, 0);
            return reader.read(0, param);
        } finally {
            reader.dispose();
        }
    }

    /** Many PNGs can hold transparency but don't use it, so look at the pixels. */
    private static boolean isSeeThrough(BufferedImage image) {
        if (!image.getColorModel().hasAlpha()) {
            return false;
        }
        int[] row = new int[image.getWidth()];
        for (int y = 0; y < image.getHeight(); y++) {
            image.getRGB(0, y, row.length, 1, row, 0, row.length);
            for (int argb : row) {
                if ((argb >>> 24) < 250) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Halves the picture until it is close to the final size, which keeps fine detail smooth. */
    private static BufferedImage scale(BufferedImage source, boolean seeThrough) {
        int type = seeThrough ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        double ratio = Math.min(1.0, (double) MAX_SIDE / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * ratio));
        int height = Math.max(1, (int) Math.round(source.getHeight() * ratio));

        BufferedImage current = source;
        do {
            int w = Math.max(width, (current.getWidth() + 1) / 2);
            int h = Math.max(height, (current.getHeight() + 1) / 2);
            BufferedImage next = new BufferedImage(w, h, type);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(current, 0, 0, w, h, null);
            g.dispose();
            current = next;
        } while (current.getWidth() != width || current.getHeight() != height);
        return current;
    }

    /**
     * Phones save photos sideways with a note saying how to turn them. That note is lost when the
     * photo is saved again, so the turn is applied to the picture itself.
     */
    private static BufferedImage turnUpright(BufferedImage image, int orientation) {
        int w = image.getWidth();
        int h = image.getHeight();
        AffineTransform turn = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> null;
        };
        if (turn == null) {
            return image;
        }
        boolean sideways = orientation >= 5;
        BufferedImage turned = new BufferedImage(sideways ? h : w, sideways ? w : h, image.getType());
        Graphics2D g = turned.createGraphics();
        g.drawImage(image, turn, null);
        g.dispose();
        return turned;
    }

    /** The EXIF orientation (1-8) of a JPG, or 1 (upright) when it has none. */
    static int exifOrientation(byte[] jpg) {
        int pos = 2;
        while (pos + 4 <= jpg.length && (jpg[pos] & 0xFF) == 0xFF) {
            int marker = jpg[pos + 1] & 0xFF;
            if (marker == 0xFF) { // padding
                pos++;
                continue;
            }
            if (marker == 0xDA || marker == 0xD9) { // the picture itself starts, or the file ends
                return 1;
            }
            int length = number(jpg, pos + 2, 2, false);
            int tiff = pos + 10; // after marker, length and "Exif\0\0"
            if (marker == 0xE1 && length >= 16 && tiff + 8 <= jpg.length
                    && jpg[pos + 4] == 'E' && jpg[pos + 5] == 'x' && jpg[pos + 6] == 'i' && jpg[pos + 7] == 'f') {
                return orientationIn(jpg, tiff, Math.min(jpg.length, pos + 2 + length));
            }
            pos += 2 + length;
        }
        return 1;
    }

    private static int orientationIn(byte[] b, int tiff, int end) {
        boolean little = b[tiff] == 'I';
        long directory = tiff + (number(b, tiff + 4, 4, little) & 0xFFFFFFFFL);
        if (directory + 2 > end) {
            return 1;
        }
        int entries = number(b, (int) directory, 2, little);
        for (int i = 0; i < entries; i++) {
            long entry = directory + 2 + i * 12L;
            if (entry + 12 > end) {
                return 1;
            }
            if (number(b, (int) entry, 2, little) == 0x0112) {
                int value = number(b, (int) entry + 8, 2, little);
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }

    private static int number(byte[] b, int pos, int size, boolean little) {
        int value = 0;
        for (int i = 0; i < size; i++) {
            value = value << 8 | b[little ? pos + size - 1 - i : pos + i] & 0xFF;
        }
        return value;
    }

    private static byte[] writePng(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
            ImageIO.write(image, "png", stream);
        }
        return out.toByteArray();
    }

    private static byte[] writeJpeg(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        try (ImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
