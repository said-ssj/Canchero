package pe.canchero.backend.service.files;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Validador estructural de DOCX (OOXML sin macros):
 * - Protege contra zip-bomb, path traversal (zip-slip) y XXE.
 * - Exige estructura Word OOXML real y rechaza ZIP comunes, APK, JAR, XLSX o archivos con macros (.docm/vbaProject).
 * - Rechaza objetos OLE incrustados, ActiveX y relaciones externas peligrosas.
 */
@Component
public class DocxSecurityScanner {

    private static final int MAX_ENTRIES = 250;
    private static final long MAX_UNCOMPRESSED_BYTES = 30L * 1024L * 1024L;
    private static final long MAX_ENTRY_BYTES = 10L * 1024L * 1024L;
    private static final double MAX_COMPRESSION_RATIO = 50.0;

    private static final String WORD_MAIN_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml";

    private static final Pattern EXTERNAL_REL_PATTERN =
            Pattern.compile("<Relationship\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TARGET_ATTR_PATTERN =
            Pattern.compile("\\bTarget\\s*=\\s*\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern TARGET_MODE_PATTERN =
            Pattern.compile("\\bTargetMode\\s*=\\s*\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern TYPE_ATTR_PATTERN =
            Pattern.compile("\\bType\\s*=\\s*\"([^\"]*)\"", Pattern.CASE_INSENSITIVE);

    private static final Set<String> DANGEROUS_EXTENSIONS =
            Set.of(".bin", ".exe", ".dll", ".js", ".vbs", ".ps1", ".bat", ".sh", ".msi", ".apk", ".jar", ".scr");

    public void inspect(byte[] bytes) {
        if (bytes == null || bytes.length < 22) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST, "CORRUPT_DOCX", "El documento DOCX está dañado o incompleto");
        }

        boolean hasContentTypes = false;
        boolean hasWordDocumentXml = false;
        boolean hasValidWordMainContentType = false;
        Set<String> seenEntries = new HashSet<>();
        long totalUncompressed = 0L;
        int entryCount = 0;

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ENTRIES) {
                    throw new FileRejectionException(
                            HttpStatus.UNPROCESSABLE_ENTITY,
                            "DOCX_ZIP_BOMB",
                            "El documento DOCX supera el límite de partes internas permitido");
                }

                String name = entry.getName();
                validateEntryName(name);
                if (!seenEntries.add(name)) {
                    throw new FileRejectionException(
                            HttpStatus.UNPROCESSABLE_ENTITY,
                            "CORRUPT_DOCX",
                            "El documento DOCX contiene entradas duplicadas sospechosas");
                }

                String lower = name.toLowerCase(Locale.ROOT);
                checkForbiddenEntryPath(lower);

                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }

                byte[] entryBytes = readBoundedEntry(zis, entry);
                totalUncompressed += entryBytes.length;
                if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                    throw new FileRejectionException(
                            HttpStatus.UNPROCESSABLE_ENTITY,
                            "DOCX_ZIP_BOMB",
                            "El tamaño descomprimido del DOCX excede el máximo seguro");
                }

                long compressedSize = entry.getCompressedSize();
                if (compressedSize > 0
                        && entryBytes.length > 64_000
                        && ((double) entryBytes.length / compressedSize) > MAX_COMPRESSION_RATIO) {
                    throw new FileRejectionException(
                            HttpStatus.UNPROCESSABLE_ENTITY,
                            "DOCX_ZIP_BOMB",
                            "El documento DOCX presenta una relación de compresión sospechosa");
                }

                if ("[Content_Types].xml".equals(name)) {
                    hasContentTypes = true;
                    String contentTypesXml = new String(entryBytes, StandardCharsets.UTF_8);
                    inspectXmlForXxe(contentTypesXml);
                    String lowerXml = contentTypesXml.toLowerCase(Locale.ROOT);
                    if (lowerXml.contains("macroenabled") || lowerXml.contains("ms-word.document.macro")) {
                        throw macroRejected("No se permiten documentos Word con macros habilitadas");
                    }
                    if (contentTypesXml.contains(WORD_MAIN_CONTENT_TYPE)) {
                        hasValidWordMainContentType = true;
                    }
                } else if ("word/document.xml".equals(name)) {
                    hasWordDocumentXml = true;
                    inspectXmlForXxe(new String(entryBytes, StandardCharsets.UTF_8));
                } else if (lower.endsWith(".xml") || lower.endsWith(".rels")) {
                    String xmlText = new String(entryBytes, StandardCharsets.UTF_8);
                    inspectXmlForXxe(xmlText);
                    if (lower.endsWith(".rels")) {
                        inspectRelationships(xmlText);
                    }
                }
                zis.closeEntry();
            }
        } catch (FileRejectionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST,
                    "CORRUPT_DOCX",
                    "El archivo no es un documento DOCX válido");
        }

        if (!hasContentTypes || !hasWordDocumentXml || !hasValidWordMainContentType) {
            throw new FileRejectionException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "BLOCKED_ARCHIVE",
                    "Solo se aceptan documentos DOCX válidos sin macros (los ZIP genéricos u otros archivos están bloqueados)");
        }
    }

    private static void validateEntryName(String name) {
        if (name == null
                || name.isBlank()
                || name.indexOf('\0') >= 0
                || name.startsWith("/")
                || name.startsWith("\\")
                || name.contains("..")
                || name.contains("\\")) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST,
                    "PATH_TRAVERSAL_ATTEMPT",
                    "El documento contiene rutas internas inválidas");
        }
    }

    private static void checkForbiddenEntryPath(String lower) {
        if (lower.contains("vbaproject")
                || lower.contains("vbadata")
                || lower.startsWith("word/macros/")
                || lower.contains("/macros/")
                || lower.contains("activex/")
                || lower.contains("embeddings/")
                || lower.startsWith("xl/")
                || lower.startsWith("ppt/")
                || lower.equals("androidmanifest.xml")
                || lower.equals("classes.dex")) {
            throw macroRejected("Se rechazó el documento por contener macros, scripts o archivos incrustados");
        }
        for (String ext : DANGEROUS_EXTENSIONS) {
            if (lower.endsWith(ext)) {
                throw macroRejected("Se rechazó el documento por contener recursos binarios o scripts incrustados");
            }
        }
    }

    private static byte[] readBoundedEntry(ZipInputStream zis, ZipEntry entry) throws Exception {
        long declaredSize = entry.getSize();
        if (declaredSize > MAX_ENTRY_BYTES) {
            throw new FileRejectionException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "DOCX_ZIP_BOMB",
                    "Una parte interna del DOCX excede el tamaño seguro");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        long total = 0;
        while ((read = zis.read(buffer)) != -1) {
            total += read;
            if (total > MAX_ENTRY_BYTES) {
                throw new FileRejectionException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "DOCX_ZIP_BOMB",
                        "Una parte interna del DOCX excede el tamaño seguro");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static void inspectXmlForXxe(String xml) {
        String lower = xml.toLowerCase(Locale.ROOT);
        if (lower.contains("<!doctype") || lower.contains("<!entity")) {
            throw new FileRejectionException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "DOCX_XXE_BLOCKED",
                    "El documento DOCX contiene declaraciones XML externas no permitidas");
        }
    }

    private static void inspectRelationships(String relsXml) {
        Matcher matcher = EXTERNAL_REL_PATTERN.matcher(relsXml);
        while (matcher.find()) {
            String tag = matcher.group();
            String mode = extractAttr(TARGET_MODE_PATTERN, tag);
            if (!"External".equalsIgnoreCase(mode)) {
                continue;
            }
            String relType = extractAttr(TYPE_ATTR_PATTERN, tag).toLowerCase(Locale.ROOT);
            String target = extractAttr(TARGET_ATTR_PATTERN, tag).trim().toLowerCase(Locale.ROOT);
            if (relType.contains("attachedtemplate")
                    || relType.contains("oleobject")
                    || relType.contains("frame")
                    || relType.contains("subdocument")
                    || relType.contains("control")) {
                throw macroRejected("El documento DOCX referencia plantillas u objetos externos bloqueados");
            }
            if (!(target.startsWith("https://") || target.startsWith("mailto:"))) {
                throw macroRejected("El documento DOCX contiene enlaces externos con protocolo no permitido");
            }
        }
    }

    private static String extractAttr(Pattern pattern, String tag) {
        Matcher m = pattern.matcher(tag);
        return m.find() ? m.group(1) : "";
    }

    private static FileRejectionException macroRejected(String message) {
        return new FileRejectionException(
                HttpStatus.UNPROCESSABLE_ENTITY, "DOCX_MACRO_OR_EMBEDDED", message);
    }
}
