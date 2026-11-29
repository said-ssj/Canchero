package pe.canchero.backend.service.files;

import com.drew.imaging.ImageMetadataReader;
import com.drew.lang.GeoLocation;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import pe.canchero.backend.service.files.FileDomainModels.AllowedFileType;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;
import pe.canchero.backend.service.files.FileDomainModels.GpsMetadata;
import pe.canchero.backend.service.files.FileDomainModels.SanitizedImage;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.Date;
import java.util.Iterator;

/**
 * Decodifica imágenes JPG, PNG y WebP, extrae GPS únicamente antes de limpiar cuando corresponde
 * (verificación de dueños), valida dimensiones anti decompression-bomb y re-codifica píxeles puros
 * para eliminar metadatos EXIF/GPS, comentarios y cualquier payload oculto al final del archivo.
 */
@Component
public class ImageSanitizer {

    private static final int MAX_INPUT_DIMENSION = 12_000;
    private static final long MAX_INPUT_PIXELS = 25_000_000L;
    private static final int MAX_OUTPUT_DIMENSION = 2_048;

    static {
        ImageIO.scanForPlugins();
    }

    public SanitizedImage sanitize(
            byte[] rawBytes, AllowedFileType expectedType, boolean extractGpsBeforeStrip) {
        if (expectedType == null || !expectedType.isImage()) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST, "INVALID_IMAGE_TYPE", "El archivo no es una imagen permitida");
        }

        GpsMetadata gps = extractGpsBeforeStrip ? extractGpsSafely(rawBytes) : null;

        BufferedImage decoded = decodeSafely(rawBytes, expectedType);
        BufferedImage scaled = scaleDownIfNeeded(decoded);
        boolean preserveAlpha = expectedType != AllowedFileType.JPEG && scaled.getColorModel().hasAlpha();

        // Copiamos únicamente píxeles hacia un lienzo limpio nuevo; así nunca sobrevive ningún chunk EXIF/XMP/IPTC/ICC ni cola polyglot.
        AllowedFileType outputType =
                expectedType == AllowedFileType.JPEG
                        ? AllowedFileType.JPEG
                        : (expectedType == AllowedFileType.WEBP && !preserveAlpha
                                ? AllowedFileType.JPEG
                                : AllowedFileType.PNG);

        BufferedImage cleanCanvas = copyCleanPixels(scaled, outputType == AllowedFileType.JPEG);
        byte[] cleanBytes = encodeClean(cleanCanvas, outputType);

        return new SanitizedImage(
                cleanBytes, outputType, cleanCanvas.getWidth(), cleanCanvas.getHeight(), gps);
    }

    public boolean supportsWebpEncoding() {
        return ImageIO.getImageWritersByMIMEType("image/webp").hasNext();
    }

    public byte[] resizeCleanImage(byte[] cleanBytes, String mimeType, int targetWidth) {
        if (targetWidth < 64 || targetWidth > MAX_OUTPUT_DIMENSION) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST, "INVALID_IMAGE_WIDTH", "Ancho de imagen no permitido");
        }
        if (cleanBytes == null || cleanBytes.length == 0) {
            throw corruptImage();
        }
        try {
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(cleanBytes));
            if (decoded == null || decoded.getWidth() < 1 || decoded.getHeight() < 1) {
                throw corruptImage();
            }
            if (decoded.getWidth() <= targetWidth) {
                return cleanBytes;
            }
            int targetHeight =
                    Math.max(1, (int) Math.round((double) decoded.getHeight() * targetWidth / decoded.getWidth()));
            boolean isPng = mimeType != null && mimeType.toLowerCase().contains("png");
            AllowedFileType outputType = isPng ? AllowedFileType.PNG : AllowedFileType.JPEG;
            int imageType =
                    outputType == AllowedFileType.PNG && decoded.getColorModel().hasAlpha()
                            ? BufferedImage.TYPE_INT_ARGB
                            : BufferedImage.TYPE_INT_RGB;
            BufferedImage resized = new BufferedImage(targetWidth, targetHeight, imageType);
            Graphics2D g = resized.createGraphics();
            try {
                g.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                if (imageType == BufferedImage.TYPE_INT_RGB) {
                    g.setColor(Color.WHITE);
                    g.fillRect(0, 0, targetWidth, targetHeight);
                }
                g.drawImage(decoded, 0, 0, targetWidth, targetHeight, null);
            } finally {
                g.dispose();
            }
            return encodeClean(resized, outputType);
        } catch (FileRejectionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw corruptImage();
        }
    }

    private static GpsMetadata extractGpsSafely(byte[] rawBytes) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(rawBytes));
            GpsDirectory gpsDir = metadata.getFirstDirectoryOfType(GpsDirectory.class);
            if (gpsDir == null) {
                return null;
            }
            GeoLocation geo = gpsDir.getGeoLocation();
            if (geo == null || geo.isZero()) {
                return null;
            }
            double lat = geo.getLatitude();
            double lon = geo.getLongitude();
            if (!Double.isFinite(lat)
                    || !Double.isFinite(lon)
                    || lat < -90.0
                    || lat > 90.0
                    || lon < -180.0
                    || lon > 180.0) {
                return null;
            }
            Date gpsDate = gpsDir.getGpsDate();
            if (gpsDate == null) {
                ExifSubIFDDirectory exifDir = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
                if (exifDir != null) {
                    gpsDate = exifDir.getDateOriginal();
                }
            }
            Instant capturedAt = gpsDate != null ? gpsDate.toInstant() : null;
            return new GpsMetadata(lat, lon, capturedAt);
        } catch (Exception ignored) {
            // Si la foto no trae EXIF/GPS o está malformado en metadata, seguimos limpiando la imagen sin fallar.
            return null;
        }
    }

    private static BufferedImage decodeSafely(byte[] rawBytes, AllowedFileType expectedType) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(rawBytes))) {
            if (iis == null) {
                throw corruptImage();
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw corruptImage();
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                String format = reader.getFormatName() == null ? "" : reader.getFormatName().toLowerCase();
                if (!matchesExpectedFormat(format, expectedType)) {
                    throw new FileRejectionException(
                            HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                            "IMAGE_FORMAT_MISMATCH",
                            "El contenido interno de la imagen no coincide con el formato declarado");
                }
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1
                        || height < 1
                        || width > MAX_INPUT_DIMENSION
                        || height > MAX_INPUT_DIMENSION
                        || (long) width * height > MAX_INPUT_PIXELS) {
                    throw new FileRejectionException(
                            HttpStatus.BAD_REQUEST,
                            "IMAGE_DIMENSIONS_EXCEEDED",
                            "La imagen supera el máximo permitido de resolución (25 MP / 12000 px)");
                }
                BufferedImage img = reader.read(0);
                if (img == null || img.getWidth() < 1 || img.getHeight() < 1) {
                    throw corruptImage();
                }
                return img;
            } finally {
                reader.dispose();
            }
        } catch (FileRejectionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw corruptImage();
        }
    }

    private static boolean matchesExpectedFormat(String readerFormat, AllowedFileType expectedType) {
        return switch (expectedType) {
            case JPEG -> readerFormat.contains("jpeg") || readerFormat.contains("jpg");
            case PNG -> readerFormat.contains("png");
            case WEBP -> readerFormat.contains("webp");
            default -> false;
        };
    }

    private static BufferedImage scaleDownIfNeeded(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int maxSide = Math.max(w, h);
        if (maxSide <= MAX_OUTPUT_DIMENSION) {
            return src;
        }
        double scale = (double) MAX_OUTPUT_DIMENSION / maxSide;
        int targetW = Math.max(1, (int) Math.round(w * scale));
        int targetH = Math.max(1, (int) Math.round(h * scale));
        int type = src.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage resized = new BufferedImage(targetW, targetH, type);
        Graphics2D g = resized.createGraphics();
        try {
            g.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, targetW, targetH, null);
        } finally {
            g.dispose();
        }
        return resized;
    }

    private static BufferedImage copyCleanPixels(BufferedImage src, boolean opaqueRgb) {
        int type = opaqueRgb ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB;
        BufferedImage clean = new BufferedImage(src.getWidth(), src.getHeight(), type);
        Graphics2D g = clean.createGraphics();
        try {
            if (opaqueRgb) {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, src.getWidth(), src.getHeight());
            }
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }
        return clean;
    }

    private static byte[] encodeClean(BufferedImage clean, AllowedFileType outputType) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(4096, clean.getWidth() * 64));
        if (outputType == AllowedFileType.PNG) {
            try {
                if (!ImageIO.write(clean, "png", baos)) {
                    throw corruptImage();
                }
                return baos.toByteArray();
            } catch (IOException ex) {
                throw corruptImage();
            }
        }

        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IllegalStateException("No hay codificador JPEG disponible en la JVM");
        }
        ImageWriter writer = writers.next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(0.86f);
            }
            writer.write(null, new IIOImage(clean, null, null), param);
            ios.flush();
            return baos.toByteArray();
        } catch (IOException ex) {
            throw corruptImage();
        } finally {
            writer.dispose();
        }
    }

    private static FileRejectionException corruptImage() {
        return new FileRejectionException(
                HttpStatus.BAD_REQUEST,
                "CORRUPT_IMAGE",
                "La imagen está dañada o no se pudo decodificar de forma segura");
    }
}
