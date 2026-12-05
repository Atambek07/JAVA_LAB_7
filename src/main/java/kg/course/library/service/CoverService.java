package kg.course.library.service;

import kg.course.library.Isbn;
import kg.course.library.LibraryService;
import kg.course.library.UnsupportedFileTypeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

/**
 * ЛР 7, задание 4: обложки книг в каталоге {@code <app.storage.dir>/covers}.
 * <p>
 * Тип изображения определяется только по первым байтам содержимого (PNG — {@code 89 50 4E 47},
 * JPEG — {@code FF D8 FF}); расширение исходного имени и заголовок Content-Type не учитываются.
 * Имя файла на диске — ISBN и расширение, поэтому исходное имя не может увести запись за пределы каталога.
 * </p>
 */
@Service
public class CoverService {

    private static final Logger log = LoggerFactory.getLogger(CoverService.class);

    private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    /** Поддерживаемые форматы: расширение файла и тип содержимого ответа. */
    public enum ImageType {
        PNG("png", MediaType.IMAGE_PNG),
        JPEG("jpg", MediaType.IMAGE_JPEG);

        private final String extension;
        private final MediaType mediaType;

        ImageType(String extension, MediaType mediaType) {
            this.extension = extension;
            this.mediaType = mediaType;
        }

        public String extension() {
            return extension;
        }

        public MediaType mediaType() {
            return mediaType;
        }
    }

    /** Найденный файл обложки и его тип. */
    public record StoredImage(Path path, ImageType type) {
    }

    private final LibraryService library;
    private final CoverThumbnailer thumbnailer;
    private final Path coversDir;

    public CoverService(LibraryService library, CoverThumbnailer thumbnailer,
                        @Value("${app.storage.dir}") Path storageDir) {
        this.library = library;
        this.thumbnailer = thumbnailer;
        this.coversDir = storageDir.toAbsolutePath().normalize().resolve("covers");
    }

    /** Определение типа по сигнатуре; не PNG и не JPEG — 415. */
    public static ImageType detectType(byte[] content) {
        if (startsWith(content, PNG)) {
            return ImageType.PNG;
        }
        if (startsWith(content, JPEG)) {
            return ImageType.JPEG;
        }
        throw new UnsupportedFileTypeException("Допускаются только изображения PNG и JPEG (тип определяется по содержимому файла)");
    }

    /**
     * Сохраняет обложку существующей книги (404, если книги нет); прежняя обложка и её миниатюра удаляются.
     * Миниатюра (задание 6) строится в фоне — метод возвращается, не дожидаясь её.
     */
    public StoredImage save(Isbn isbn, byte[] content) {
        library.getBook(isbn);
        ImageType type = detectType(content);
        try {
            Files.createDirectories(coversDir);
            deleteFiles(isbn);
            Path target = original(isbn, type);
            Files.write(target, content);
            try {
                thumbnailer.createSmall(target, small(isbn, type), type.extension());
            } catch (TaskRejectedException e) {
                // пул миниатюр переполнен: исходный файл уже сохранён, ?size=small отдаст его
                log.warn("Миниатюра {} не поставлена в очередь: {}", isbn.value(), e.getMessage());
            }
            return new StoredImage(target, type);
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось сохранить обложку " + isbn.value(), e);
        }
    }

    /** Исходная обложка книги, если загружена. */
    public Optional<StoredImage> find(Isbn isbn) {
        return Arrays.stream(ImageType.values())
                .map(type -> new StoredImage(original(isbn, type), type))
                .filter(image -> Files.isRegularFile(image.path()))
                .findFirst();
    }

    /**
     * Задание 6: при {@code small} — миниатюра того же формата, что и текущая обложка, если уже готова,
     * иначе исходное изображение.
     * Миниатюра от предыдущей загрузки того же формата видна, пока не готова новая; запоздавшая
     * задача старой загрузки свою миниатюру не записывает (CoverThumbnailer сверяет время изменения исходника).
     */
    public Optional<StoredImage> find(Isbn isbn, boolean small) {
        return find(isbn).map(image -> {
            Path smallPath = small(isbn, image.type());
            return small && Files.isRegularFile(smallPath) ? new StoredImage(smallPath, image.type()) : image;
        });
    }

    /** Удаляет обложку; книги нет — 404, обложки нет — ничего не делает (повторный DELETE тоже 204). */
    public void delete(Isbn isbn) {
        library.getBook(isbn);
        try {
            deleteFiles(isbn);
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось удалить обложку " + isbn.value(), e);
        }
    }

    Path original(Isbn isbn, ImageType type) {
        return coversDir.resolve(isbn.value() + "." + type.extension());
    }

    Path small(Isbn isbn, ImageType type) {
        return coversDir.resolve(isbn.value() + "-small." + type.extension());
    }

    /**
     * Удаляет файлы обложки без проверки книги — для удаления самой книги
     * (иначе книга с тем же ISBN, созданная заново, получила бы старую обложку).
     */
    public void deleteFilesOf(Isbn isbn) {
        try {
            deleteFiles(isbn);
        } catch (IOException e) {
            log.warn("Не удалось удалить файлы обложки {}: {}", isbn.value(), e.toString());
        }
    }

    private void deleteFiles(Isbn isbn) throws IOException {
        for (ImageType type : ImageType.values()) {
            Files.deleteIfExists(original(isbn, type));
            Files.deleteIfExists(small(isbn, type));
        }
    }

    private static boolean startsWith(byte[] content, byte[] signature) {
        return content != null && content.length >= signature.length
                && Arrays.equals(content, 0, signature.length, signature, 0, signature.length);
    }
}
