package com.gmart.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class ImageShrinkerTest {

    @Test
    void largePngPhotoBecomesASmallJpg() throws Exception {
        byte[] original = encode(photo(1600, 1000, BufferedImage.TYPE_INT_ARGB), "png");

        ImageShrinker.Result result = ImageShrinker.shrink(original, "png");

        assertThat(result.ext()).isEqualTo("jpg");
        assertThat(ImageStorageService.detectExtension(result.bytes(), result.bytes().length)).isEqualTo("jpg");
        assertThat(result.bytes().length).isLessThan(original.length / 4);
        BufferedImage image = decode(result.bytes());
        assertThat(image.getWidth()).isEqualTo(1200);
        assertThat(image.getHeight()).isEqualTo(750);
    }

    @Test
    void seeThroughPictureStaysAPngAndSeeThrough() throws Exception {
        BufferedImage picture = photo(1600, 1600, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 400; y++) {
            for (int x = 0; x < 400; x++) {
                picture.setRGB(x, y, 0);
            }
        }

        ImageShrinker.Result result = ImageShrinker.shrink(encode(picture, "png"), "png");

        assertThat(result.ext()).isEqualTo("png");
        BufferedImage image = decode(result.bytes());
        assertThat(image.getWidth()).isEqualTo(1200);
        assertThat(image.getRGB(50, 50) >>> 24).isZero();
        assertThat(image.getRGB(900, 900) >>> 24).isEqualTo(255);
    }

    /** Each stored picture is one that must look the same once turned: red top-left, blue top-right, green bottom-left. */
    @ParameterizedTest
    @CsvSource({
            "1, red, blue, green, white",
            "2, blue, red, white, green",
            "3, white, green, blue, red",
            "4, green, white, red, blue",
            "5, red, green, blue, white",
            "6, blue, white, red, green",
            "7, white, blue, green, red",
            "8, green, red, white, blue"
    })
    void sidewaysPhonePhotoIsTurnedUpright(int orientation, String topLeft, String topRight,
                                           String bottomLeft, String bottomRight) throws Exception {
        boolean sideways = orientation >= 5;
        int w = sideways ? 2000 : 3000;
        int h = sideways ? 3000 : 2000;
        BufferedImage stored = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = stored.createGraphics();
        String[] colours = {topLeft, topRight, bottomLeft, bottomRight};
        for (int i = 0; i < 4; i++) {
            g.setColor(colour(colours[i]));
            g.fillRect(i % 2 * w / 2, i / 2 * h / 2, w / 2, h / 2);
        }
        g.dispose();
        byte[] jpg = withOrientation(encode(stored, "jpg"), orientation);
        assertThat(ImageShrinker.exifOrientation(jpg)).isEqualTo(orientation);

        ImageShrinker.Result result = ImageShrinker.shrink(jpg, "jpg");

        BufferedImage image = decode(result.bytes());
        assertThat(image.getWidth()).isEqualTo(1200);
        assertThat(image.getHeight()).isEqualTo(800);
        assertLooks(image, 200, 200, Color.RED);
        assertLooks(image, 1000, 200, Color.BLUE);
        assertLooks(image, 200, 600, Color.GREEN);
        assertLooks(image, 1000, 600, Color.WHITE);
        assertThat(ImageShrinker.exifOrientation(result.bytes())).isEqualTo(1);
    }

    @Test
    void greyPhotoKeepsItsBrightness() throws Exception {
        BufferedImage grey = new BufferedImage(2400, 2400, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < 2400; y++) {
            for (int x = 0; x < 2400; x++) {
                grey.getRaster().setSample(x, y, 0, 100);
            }
        }
        BufferedImage image = decode(ImageShrinker.shrink(encode(grey, "jpg"), "jpg").bytes());
        assertThat(image.getWidth()).isEqualTo(1200);
        assertLooks(image, 600, 600, new Color(100, 100, 100));
    }

    @Test
    void fortyEightMegapixelPhotoIsShrunk() throws Exception {
        BufferedImage big = new BufferedImage(8000, 6000, BufferedImage.TYPE_3BYTE_BGR);
        Graphics2D g = big.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, 8000, 6000);
        g.dispose();
        BufferedImage image = decode(ImageShrinker.shrink(encode(big, "jpg"), "jpg").bytes());
        assertThat(image.getWidth()).isEqualTo(1200);
        assertThat(image.getHeight()).isEqualTo(900);
        assertLooks(image, 600, 450, Color.RED);
    }

    @Test
    void anythingItCannotImproveIsKeptAsUploaded() throws Exception {
        byte[] alreadySmall = ImageShrinker.shrink(encode(photo(800, 800, BufferedImage.TYPE_INT_RGB), "png"), "png").bytes();
        assertThat(ImageShrinker.shrink(alreadySmall, "jpg").bytes()).isSameAs(alreadySmall);

        byte[] full = encode(photo(1600, 1000, BufferedImage.TYPE_INT_RGB), "png");
        byte[] cutOff = java.util.Arrays.copyOf(full, 40);
        assertThat(ImageShrinker.shrink(cutOff, "png").bytes()).isSameAs(cutOff);

        byte[] gif = encode(photo(1600, 1000, BufferedImage.TYPE_INT_RGB), "gif");
        assertThat(ImageShrinker.shrink(gif, "gif").bytes()).isSameAs(gif);
        byte[] webp = "RIFF0000WEBP".getBytes();
        assertThat(ImageShrinker.shrink(webp, "webp").bytes()).isSameAs(webp);
    }

    /** A tiny file claiming to be a huge picture must not be unpacked. */
    @Test
    void hugeDimensionsAreNotUnpacked() throws Exception {
        byte[] png = encode(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png");
        byte[] claimed = png.clone();
        java.nio.ByteBuffer.wrap(claimed).putInt(16, 60_000).putInt(20, 60_000);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(claimed, 12, 17);
        java.nio.ByteBuffer.wrap(claimed).putInt(29, (int) crc.getValue());
        assertThat(ImageShrinker.shrink(claimed, "png").bytes()).isSameAs(claimed);
    }

    @Test
    void damagedExifNeverFails() {
        Random random = new Random(1);
        byte[] base = withOrientation(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9}, 6);
        for (int i = 0; i < 50_000; i++) {
            byte[] damaged = java.util.Arrays.copyOf(base, 2 + random.nextInt(base.length - 1));
            for (int j = 0; j < 3; j++) {
                damaged[random.nextInt(damaged.length)] = (byte) random.nextInt(256);
            }
            assertThat(ImageShrinker.exifOrientation(damaged)).isBetween(1, 8);
        }
    }

    private static Color colour(String name) {
        return switch (name) {
            case "red" -> Color.RED;
            case "blue" -> Color.BLUE;
            case "green" -> Color.GREEN;
            default -> Color.WHITE;
        };
    }

    private static void assertLooks(BufferedImage image, int x, int y, Color expected) {
        Color actual = new Color(image.getRGB(x, y));
        assertThat(actual.getRed()).isBetween(expected.getRed() - 6, expected.getRed() + 6);
        assertThat(actual.getGreen()).isBetween(expected.getGreen() - 6, expected.getGreen() + 6);
        assertThat(actual.getBlue()).isBetween(expected.getBlue() - 6, expected.getBlue() + 6);
    }

    /** Smooth colours with slight noise, like a real photo. */
    private static BufferedImage photo(int w, int h, int type) {
        BufferedImage image = new BufferedImage(w, h, type);
        Random random = new Random(7);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int noise = random.nextInt(12);
                image.setRGB(x, y, new Color(x * 200 / w + noise, y * 200 / h + noise, 90 + noise).getRGB());
            }
        }
        return image;
    }

    private static byte[] withOrientation(byte[] jpg, int orientation) {
        byte[] exif = {(byte) 0xFF, (byte) 0xE1, 0, 34, 'E', 'x', 'i', 'f', 0, 0,
                'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1,
                0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0,
                0, 0, 0, 0};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpg, 0, 2);
        out.write(exif, 0, exif.length);
        out.write(jpg, 2, jpg.length - 2);
        return out.toByteArray();
    }

    private static byte[] encode(BufferedImage image, String format) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, out)).isTrue();
        return out.toByteArray();
    }

    private static BufferedImage decode(byte[] bytes) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }
}
