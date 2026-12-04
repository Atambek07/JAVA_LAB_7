package kg.course.library.service;

import kg.course.library.UnsupportedFileTypeException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ЛР 7, задание 4: тип изображения — только по первым байтам. */
class CoverServiceTest {

    @Test
    void pngSignature_isPng() {
        assertThat(CoverService.detectType(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A}))
                .isEqualTo(CoverService.ImageType.PNG);
    }

    @Test
    void jpegSignature_isJpeg() {
        assertThat(CoverService.detectType(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}))
                .isEqualTo(CoverService.ImageType.JPEG);
    }

    @Test
    void otherContent_isRejected() {
        assertThatThrownBy(() -> CoverService.detectType("GIF89a".getBytes(StandardCharsets.US_ASCII)))
                .isInstanceOf(UnsupportedFileTypeException.class);
        assertThatThrownBy(() -> CoverService.detectType("<?php echo 1; ?>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(UnsupportedFileTypeException.class);
        assertThatThrownBy(() -> CoverService.detectType(new byte[]{(byte) 0x89, 0x50}))   // обрезанная сигнатура
                .isInstanceOf(UnsupportedFileTypeException.class);
        assertThatThrownBy(() -> CoverService.detectType(new byte[0]))
                .isInstanceOf(UnsupportedFileTypeException.class);
    }
}
