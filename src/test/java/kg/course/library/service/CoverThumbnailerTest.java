package kg.course.library.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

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
