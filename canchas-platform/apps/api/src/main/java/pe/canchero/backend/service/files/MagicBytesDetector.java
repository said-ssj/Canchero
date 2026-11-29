package pe.canchero.backend.service.files;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import pe.canchero.backend.service.files.FileDomainModels.AllowedFileType;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Detección obligatoria de tipo real mediante magic bytes (nunca confía en extensión ni Content-Type).
 * Bloquea explícitamente ejecutables, scripts, SVG, HTML, archivos comprimidos y formatos legacy OLE2.
 */
@Component
public class MagicBytesDetector {

    private static final int HEADER_INSPECT_LEN = 512;

    public AllowedFileType detectStrict(byte[] bytes) {
        if (bytes == null || bytes.length < 4) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST,
                    "EMPTY_OR_CORRUPT_FILE",
                    "El archivo está vacío o incompleto");
        }

        rejectExplicitlyBlocked(bytes);

        if (isJpeg(bytes)) {
            return AllowedFileType.JPEG;
        }
        if (isPng(bytes)) {
            return AllowedFileType.PNG;
        }
        if (isWebp(bytes)) {
            return AllowedFileType.WEBP;
        }
        if (isPdf(bytes)) {
            return AllowedFileType.PDF;
        }
        if (isZipContainer(bytes)) {
            // Se valida estrictamente luego en DocxSecurityScanner; cualquier ZIP genérico, APK o macro se rechaza allí.
            return AllowedFileType.DOCX;
        }

        throw new FileRejectionException(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "UNSUPPORTED_MAGIC_BYTES",
                "Formato no permitido. Solo se aceptan JPG, PNG, WebP, PDF y DOCX válidos");
    }

    private static void rejectExplicitlyBlocked(byte[] b) {
        // PE/MZ (.exe, .dll, .msi stub), ELF (Linux bin), Mach-O (macOS bin), Shebang scripts (#!), Java class
        if ((b[0] == 'M' && b[1] == 'Z')
                || (b.length >= 4 && b[0] == 0x7F && b[1] == 'E' && b[2] == 'L' && b[3] == 'F')
                || isMachO(b)
                || (b[0] == '#' && b[1] == '!')
                || (b.length >= 4
                        && (b[0] & 0xFF) == 0xCA
                        && (b[1] & 0xFF) == 0xFE
                        && (b[2] & 0xFF) == 0xBA
                        && (b[3] & 0xFF) == 0xBE)) {
            throw new FileRejectionException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "BLOCKED_EXECUTABLE_OR_SCRIPT",
                    "Se bloqueó un archivo ejecutable o script por seguridad");
        }

        // OLE2 Compound Document (.msi, .doc, .xls, .ppt con posible macro)
        if (b.length >= 8
                && (b[0] & 0xFF) == 0xD0
                && (b[1] & 0xFF) == 0xCF
                && (b[2] & 0xFF) == 0x11
                && (b[3] & 0xFF) == 0xE0
                && (b[4] & 0xFF) == 0xA1
                && (b[5] & 0xFF) == 0xB1
                && (b[6] & 0xFF) == 0x1A
                && (b[7] & 0xFF) == 0xE1) {
            throw new FileRejectionException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "BLOCKED_LEGACY_OFFICE_OR_MSI",
                    "Los formatos binarios de Office o instaladores MSI no están permitidos");
        }

        // RAR, 7z, GZIP, BZIP2, XZ, TAR
        if ((b.length >= 4 && b[0] == 'R' && b[1] == 'a' && b[2] == 'r' && b[3] == '!')
                || (b.length >= 6
                        && (b[0] & 0xFF) == 0x37
                        && (b[1] & 0xFF) == 0x7A
                        && (b[2] & 0xFF) == 0xBC
                        && (b[3] & 0xFF) == 0xAF
                        && (b[4] & 0xFF) == 0x27
                        && (b[5] & 0xFF) == 0x1C)
                || (b[0] == 0x1F && (b[1] & 0xFF) == 0x8B)
                || (b[0] == 'B' && b[1] == 'Z' && b[2] == 'h')
                || (b.length >= 6
                        && (b[0] & 0xFF) == 0xFD
                        && b[1] == '7'
                        && b[2] == 'z'
                        && b[3] == 'X'
                        && b[4] == 'Z'
                        && b[5] == 0x00)) {
            throw new FileRejectionException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "BLOCKED_ARCHIVE",
                    "Los archivos comprimidos (.zip, .rar, .7z, .gz) están bloqueados");
        }

        // SVG, HTML o scripts en texto plano
        String head = new String(
                        b,
                        0,
                        Math.min(b.length, HEADER_INSPECT_LEN),
                        StandardCharsets.UTF_8)
                .replace("\uFEFF", "")
                .trim()
                .toLowerCase(Locale.ROOT);
        if (head.startsWith("<svg")
                || head.contains("<svg")
                || head.startsWith("<!doctype html")
                || head.startsWith("<html")
                || head.contains("<script")
                || head.startsWith("<?xml")) {
            throw new FileRejectionException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "BLOCKED_SVG_OR_HTML",
                    "Los archivos SVG, HTML o XML activos están bloqueados por seguridad");
        }
    }

    private static boolean isMachO(byte[] b) {
        if (b.length < 4) return false;
        int b0 = b[0] & 0xFF;
        int b1 = b[1] & 0xFF;
        int b2 = b[2] & 0xFF;
        int b3 = b[3] & 0xFF;
        return (b0 == 0xFE && b1 == 0xED && b2 == 0xFA && (b3 == 0xCE || b3 == 0xCF))
                || ((b0 == 0xCE || b0 == 0xCF) && b1 == 0xFA && b2 == 0xED && b3 == 0xFE);
    }

    private static boolean isJpeg(byte[] b) {
        return b.length >= 4 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
    }

    private static boolean isPng(byte[] b) {
        return b.length >= 8
                && (b[0] & 0xFF) == 0x89
                && b[1] == 'P'
                && b[2] == 'N'
                && b[3] == 'G'
                && (b[4] & 0xFF) == 0x0D
                && (b[5] & 0xFF) == 0x0A
                && (b[6] & 0xFF) == 0x1A
                && (b[7] & 0xFF) == 0x0A;
    }

    private static boolean isWebp(byte[] b) {
        if (b.length < 16) return false;
        return b[0] == 'R'
                && b[1] == 'I'
                && b[2] == 'F'
                && b[3] == 'F'
                && b[8] == 'W'
                && b[9] == 'E'
                && b[10] == 'B'
                && b[11] == 'P'
                && b[12] == 'V'
                && b[13] == 'P'
                && b[14] == '8'
                && (b[15] == ' ' || b[15] == 'L' || b[15] == 'X');
    }

    private static boolean isPdf(byte[] b) {
        return b.length >= 8 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-';
    }

    private static boolean isZipContainer(byte[] b) {
        return b.length >= 4 && b[0] == 'P' && b[1] == 'K' && b[2] == 0x03 && b[3] == 0x04;
    }
}
