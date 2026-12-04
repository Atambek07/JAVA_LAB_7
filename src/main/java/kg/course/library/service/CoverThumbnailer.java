package kg.course.library.service;

import kg.course.library.config.BackgroundConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * ЛР 7, задание 6: уменьшенная копия обложки шириной 200 px.
 * <p>
 * Отдельный бин, а не метод {@link CoverService}: {@code @Async} работает через прокси,
 * и вызов метода изнутри того же класса выполнился бы синхронно.
 * Ошибки только пишутся в журнал — исходный файл уже сохранён и не затрагивается.
 * </p>
 */
@Component
public class CoverThumbnailer {

    private static final Logger log = LoggerFactory.getLogger(CoverThumbnailer.class);
    public static final int WIDTH = 200;

    /**
     * Читает {@code source}, масштабирует до ширины 200 px с сохранением пропорций и пишет в {@code target}
     * через временный файл (GET никогда не увидит недописанную миниатюру).
     *
     * @param format формат ImageIO: {@code png} или {@code jpg}
     */
    @Async(BackgroundConfig.COVER_EXECUTOR)
    public void createSmall(Path source, Path target, String format) {
        Path temp = null;
        try {
            BufferedImage original = ImageIO.read(source.toFile());
            if (original == null) {
                throw new IOException("ImageIO не распознал изображение");
            }
            int height = Math.max(1, Math.round(original.getHeight() * (float) WIDTH / original.getWidth()));
            // у JPEG нет прозрачности: ARGB в JPEG ImageIO не запишет
            int imageType = "png".equals(format) ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
            BufferedImage small = new BufferedImage(WIDTH, height, imageType);
            Graphics2D g = small.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(original, 0, 0, WIDTH, height, null);
            } finally {
                g.dispose();
            }
            temp = Files.createTempFile(target.getParent(), "small-", ".tmp");
            if (!ImageIO.write(small, format, temp.toFile())) {
                throw new IOException("Нет кодировщика ImageIO для формата " + format);
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            log.info("Миниатюра обложки готова: {} ({}x{})", target.getFileName(), WIDTH, height);
        } catch (IOException | RuntimeException e) {
            log.warn("Не удалось сделать миниатюру {}: {}", source.getFileName(), e.toString());
            deleteQuietly(temp);
        }
    }

    private static void deleteQuietly(Path temp) {
        if (temp == null) {
            return;
        }
        try {
            Files.deleteIfExists(temp);
        } catch (IOException e) {
            log.warn("Не удалось удалить временный файл {}: {}", temp, e.toString());
        }
    }
}
