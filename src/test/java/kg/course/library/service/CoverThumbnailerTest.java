package kg.course.library.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ЛР 7, задание 6: масштабирование до 200 px и поведение при испорченном файле (вызов без прокси — синхронно). */
class CoverThumbnailerTest {

    @TempDir
    Path dir;

    private final CoverThumbnailer thumbnailer = new CoverThumbnailer();

    @Test
    void jpeg_scaledTo200pxKeepingProportions() throws Exception {
        Path source = dir.resolve("c.jpg");
        ImageIO.write(new BufferedImage(1000, 500, BufferedImage.TYPE_INT_RGB), "jpg", source.toFile());

        thumbnailer.createSmall(source, dir.resolve("c-small.jpg"), "jpg");

        BufferedImage small = ImageIO.read(dir.resolve("c-small.jpg").toFile());
        assertThat(small.getWidth()).isEqualTo(200);
        assertThat(small.getHeight()).isEqualTo(100);
    }

    @Test
    void png_scaledTo200px() throws Exception {
        Path source = dir.resolve("c.png");
        ImageIO.write(new BufferedImage(100, 300, BufferedImage.TYPE_INT_ARGB), "png", source.toFile());

        thumbnailer.createSmall(source, dir.resolve("c-small.png"), "png");

        BufferedImage small = ImageIO.read(dir.resolve("c-small.png").toFile());
        assertThat(small.getWidth()).isEqualTo(200);
        assertThat(small.getHeight()).isEqualTo(600);
    }

    /**
     * «Бомба распаковки»: заголовок PNG (IHDR) объявляет 20000×20000, хотя файл крошечный.
     * Размер читается до распаковки — изображение не декодируется, миниатюры нет, JVM жива.
     */
    @Test
    void hugeDeclaredDimensions_notDecoded() throws Exception {
        java.nio.ByteBuffer ihdr = java.nio.ByteBuffer.allocate(17)
                .put("IHDR".getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                .putInt(20_000).putInt(20_000).put((byte) 8).put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(ihdr.array());
        java.nio.ByteBuffer png = java.nio.ByteBuffer.allocate(8 + 4 + 17 + 4)
                .put(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A})
                .putInt(13).put(ihdr.array()).putInt((int) crc.getValue());
        Path source = Files.write(dir.resolve("bomb.png"), png.array());

        assertThatThrownBy(() -> CoverThumbnailer.readLimited(source))
                .isInstanceOf(java.io.IOException.class)
                .hasMessageContaining("20000x20000");
        thumbnailer.createSmall(source, dir.resolve("bomb-small.png"), "png");
        assertThat(dir.resolve("bomb-small.png")).doesNotExist();
    }

    @Test
    void brokenImage_loggedOnly_originalUntouched_noLeftovers() throws Exception {
        byte[] broken = {(byte) 0x89, 0x50, 0x4E, 0x47, 1, 2, 3};
        Path source = Files.write(dir.resolve("b.png"), broken);

        thumbnailer.createSmall(source, dir.resolve("b-small.png"), "png");

        assertThat(Files.readAllBytes(source)).isEqualTo(broken);
        try (var files = Files.list(dir)) {
            assertThat(files.map(p -> p.getFileName().toString())).containsExactly("b.png");
        }
    }
}
