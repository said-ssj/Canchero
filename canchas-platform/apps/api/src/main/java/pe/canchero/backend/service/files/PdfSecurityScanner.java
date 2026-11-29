package pe.canchero.backend.service.files;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Inspector estricto de PDF con Apache PDFBox 3.
 * Rechaza PDFs encriptados, corruptos, con JavaScript embebido, acciones activas, XFA o archivos adjuntos.
 */
@Component
public class PdfSecurityScanner {

    private static final int MAX_PAGES = 200;
    private static final int MAX_COS_NODES = 100_000;

    private static final Set<String> DANGEROUS_ACTION_KEYS =
            Set.of(
                    "JavaScript",
                    "JS",
                    "OpenAction",
                    "AA",
                    "Launch",
                    "RichMedia",
                    "GoToR",
                    "ImportData",
                    "SubmitForm",
                    "XFA",
                    "Sound",
                    "Movie");

    private static final Set<String> ATTACHMENT_KEYS =
            Set.of("EmbeddedFiles", "EmbeddedFile", "Filespec", "EF");

    public void inspect(byte[] pdfBytes) {
        if (pdfBytes == null || pdfBytes.length < 8) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST, "CORRUPT_PDF", "El archivo PDF está vacío o dañado");
        }

        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            if (document.isEncrypted()) {
                throw new FileRejectionException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "ENCRYPTED_PDF",
                        "No se permiten PDF protegidos o cifrados que impiden la inspección de seguridad");
            }
            if (document.getNumberOfPages() < 1 || document.getNumberOfPages() > MAX_PAGES) {
                throw new FileRejectionException(
                        HttpStatus.BAD_REQUEST,
                        "PDF_PAGE_LIMIT_EXCEEDED",
                        "El PDF debe tener entre 1 y " + MAX_PAGES + " páginas");
            }

            var catalog = document.getDocumentCatalog();
            if (catalog.getOpenAction() != null) {
                throw activeContent("El PDF contiene acciones automáticas (/OpenAction) no permitidas");
            }

            PDDocumentNameDictionary names = catalog.getNames();
            if (names != null) {
                if (names.getJavaScript() != null) {
                    throw activeContent("El PDF contiene JavaScript embebido no permitido");
                }
                if (names.getEmbeddedFiles() != null) {
                    throw embeddedFiles("El PDF contiene archivos adjuntos incrustados no permitidos");
                }
            }

            for (PDPage page : document.getPages()) {
                COSDictionary pageAa = page.getCOSObject().getCOSDictionary(COSName.AA);
                if (pageAa != null && pageAa.size() > 0) {
                    throw activeContent("El PDF contiene acciones por página (/AA) no permitidas");
                }
                for (PDAnnotation annotation : page.getAnnotations()) {
                    String subtype = annotation.getSubtype();
                    if ("FileAttachment".equalsIgnoreCase(subtype)) {
                        throw embeddedFiles("El PDF contiene anotaciones de archivo adjunto");
                    }
                    if ("RichMedia".equalsIgnoreCase(subtype) || "Screen".equalsIgnoreCase(subtype)) {
                        throw activeContent("El PDF contiene medios activos no permitidos");
                    }
                }
            }

            Set<COSBase> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            int[] visitedCount = new int[] {0};
            scanCosTree(catalog.getCOSObject(), visited, visitedCount);
            for (COSObjectKey key : document.getDocument().getXrefTable().keySet()) {
                COSObject indirect = document.getDocument().getObjectFromPool(key);
                if (indirect != null) {
                    scanCosTree(indirect.getObject(), visited, visitedCount);
                }
            }
        } catch (FileRejectionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST,
                    "CORRUPT_PDF",
                    "No se pudo validar la estructura segura del PDF");
        }
    }

    private static void scanCosTree(COSBase node, Set<COSBase> visited, int[] visitedCount) {
        if (node == null || !visited.add(node)) {
            return;
        }
        if (++visitedCount[0] > MAX_COS_NODES) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST,
                    "PDF_COMPLEXITY_EXCEEDED",
                    "El PDF supera la complejidad estructural permitida");
        }

        if (node instanceof COSObject indirect) {
            scanCosTree(indirect.getObject(), visited, visitedCount);
            return;
        }

        if (node instanceof COSDictionary dict) {
            for (var entry : dict.entrySet()) {
                String key = entry.getKey() == null ? "" : entry.getKey().getName();
                if (DANGEROUS_ACTION_KEYS.contains(key)) {
                    throw activeContent("El PDF contiene scripting o acciones activas (/" + key + ")");
                }
                if (ATTACHMENT_KEYS.contains(key)) {
                    throw embeddedFiles("El PDF contiene archivos adjuntos incrustados (/" + key + ")");
                }
                COSBase value = entry.getValue();
                if ("S".equals(key) && value instanceof COSName sName) {
                    String actionType = sName.getName();
                    if (DANGEROUS_ACTION_KEYS.contains(actionType)
                            || "EmbeddedFile".equals(actionType)
                            || "Filespec".equals(actionType)) {
                        throw activeContent("El PDF contiene contenido activo o adjunto (/" + actionType + ")");
                    }
                }
                if ("Type".equals(key) && value instanceof COSName typeName) {
                    String t = typeName.getName();
                    if ("Filespec".equals(t) || "EmbeddedFile".equals(t)) {
                        throw embeddedFiles("El PDF contiene un archivo adjunto incrustado");
                    }
                }
                if ("Subtype".equals(key) && value instanceof COSName subName) {
                    String st = subName.getName();
                    if ("FileAttachment".equals(st) || "RichMedia".equals(st) || "Screen".equals(st)) {
                        throw activeContent("El PDF contiene un elemento multimedia o adjunto bloqueado");
                    }
                }
                scanCosTree(value, visited, visitedCount);
            }
            return;
        }

        if (node instanceof COSArray arr) {
            for (COSBase item : arr) {
                scanCosTree(item, visited, visitedCount);
            }
        } else if (node instanceof COSStream stream) {
            for (var entry : stream.entrySet()) {
                String key = entry.getKey() == null ? "" : entry.getKey().getName();
                if (DANGEROUS_ACTION_KEYS.contains(key) || ATTACHMENT_KEYS.contains(key)) {
                    throw activeContent("El PDF contiene objetos activos o adjuntos no permitidos");
                }
                scanCosTree(entry.getValue(), visited, visitedCount);
            }
        }
    }

    private static FileRejectionException activeContent(String message) {
        return new FileRejectionException(HttpStatus.UNPROCESSABLE_ENTITY, "PDF_ACTIVE_CONTENT", message);
    }

    private static FileRejectionException embeddedFiles(String message) {
        return new FileRejectionException(HttpStatus.UNPROCESSABLE_ENTITY, "PDF_EMBEDDED_FILES", message);
    }
}
