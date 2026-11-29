package pe.canchero.backend.service.files;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.GpsDirectory;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
import org.junit.jupiter.api.Test;
import pe.canchero.backend.service.files.FileDomainModels.AllowedFileType;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class FileSecurityInspectorsTest {

    private final MagicBytesDetector magicDetector = new MagicBytesDetector();
    private final ImageSanitizer imageSanitizer = new ImageSanitizer();
    private final PdfSecurityScanner pdfScanner = new PdfSecurityScanner();
    private final DocxSecurityScanner docxScanner = new DocxSecurityScanner();

    @Test
    void magicBytesAcceptsAllowedAndBlocksExecutablesSvgHtmlArchives() throws Exception {
        assertEquals(AllowedFileType.JPEG, magicDetector.detectStrict(createPngOrJpeg("jpg", 20, 20)));
        assertEquals(AllowedFileType.PNG, magicDetector.detectStrict(createPngOrJpeg("png", 20, 20)));
        assertEquals(AllowedFileType.PDF, magicDetector.detectStrict(createMinimalPdf(false, false)));
        assertEquals(AllowedFileType.DOCX, magicDetector.detectStrict(createMinimalDocx(null)));

        byte[] fakeWebpHeader =
                new byte[] {'R', 'I', 'F', 'F', 20, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
        assertEquals(AllowedFileType.WEBP, magicDetector.detectStrict(fakeWebpHeader));

        assertRejectedCode("BLOCKED_EXECUTABLE_OR_SCRIPT", "MZ\u0090\u0000disguised".getBytes(StandardCharsets.ISO_8859_1));
        assertRejectedCode("BLOCKED_EXECUTABLE_OR_SCRIPT", new byte[] {0x7F, 'E', 'L', 'F', 2, 1, 1, 0});
        assertRejectedCode("BLOCKED_EXECUTABLE_OR_SCRIPT", "#!/bin/sh\nrm -rf /\n".getBytes(StandardCharsets.UTF_8));
        assertRejectedCode("BLOCKED_SVG_OR_HTML", "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8));
        assertRejectedCode("BLOCKED_SVG_OR_HTML", "<!DOCTYPE html><html><script>x()</script></html>".getBytes(StandardCharsets.UTF_8));
        assertRejectedCode("BLOCKED_ARCHIVE", "Rar!\u001a\u0007\u0000payload".getBytes(StandardCharsets.ISO_8859_1));
        assertRejectedCode("BLOCKED_LEGACY_OFFICE_OR_MSI", new byte[] {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1});
    }

    @Test
    void imageSanitizerExtractsGpsForOwnerVerificationAndStripsExifAndPolyglotPayload() throws Exception {
        byte[] baseJpg = createPngOrJpeg("jpg", 120, 80);
        byte[] jpgWithGpsAndTrailing = appendExifGpsAndTrailing(baseJpg, -12.0464, -77.0428, "CANCHERO_HIDDEN_SCRIPT_PAYLOAD");

        // Verificamos que la entrada SÍ trae GPS antes de limpiar
        var beforeMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpgWithGpsAndTrailing));
        assertNotNull(beforeMeta.getFirstDirectoryOfType(GpsDirectory.class));

        // 1) Con extractGpsBeforeStrip = true (verificación de dueños): extrae GPS y limpia el binario
        var ownerResult = imageSanitizer.sanitize(jpgWithGpsAndTrailing, AllowedFileType.JPEG, true);
        assertNotNull(ownerResult.gpsMetadata());
        assertEquals(-12.0464, ownerResult.gpsMetadata().latitude(), 0.001);
        assertEquals(-77.0428, ownerResult.gpsMetadata().longitude(), 0.001);

        // El binario resultante ya no tiene EXIF/GPS ni payload final
        var afterMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(ownerResult.bytes()));
        assertNull(afterMeta.getFirstDirectoryOfType(GpsDirectory.class));
        assertFalse(new String(ownerResult.bytes(), StandardCharsets.ISO_8859_1).contains("CANCHERO_HIDDEN_SCRIPT_PAYLOAD"));

        // 2) Con extractGpsBeforeStrip = false (chats / publicaciones): nunca conserva GPS
        var chatResult = imageSanitizer.sanitize(jpgWithGpsAndTrailing, AllowedFileType.JPEG, false);
        assertNull(chatResult.gpsMetadata());
        var afterChatMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(chatResult.bytes()));
        assertNull(afterChatMeta.getFirstDirectoryOfType(GpsDirectory.class));

        // 3) Reescalado automático cuando supera 2048px
        byte[] hugePng = createPngOrJpeg("png", 2600, 1300);
        var resized = imageSanitizer.sanitize(hugePng, AllowedFileType.PNG, false);
        assertEquals(2048, resized.width());
        assertEquals(1024, resized.height());
    }

    @Test
    void pdfScannerAcceptsCleanAndRejectsJavascriptAndEmbeddedFiles() throws Exception {
        assertDoesNotThrow(() -> pdfScanner.inspect(createMinimalPdf(false, false)));

        byte[] pdfWithJs = createMinimalPdf(true, false);
        FileRejectionException jsEx = assertThrows(FileRejectionException.class, () -> pdfScanner.inspect(pdfWithJs));
        assertEquals("PDF_ACTIVE_CONTENT", jsEx.rejectionCode());

        byte[] pdfWithAttachment = createMinimalPdf(false, true);
        FileRejectionException attEx = assertThrows(FileRejectionException.class, () -> pdfScanner.inspect(pdfWithAttachment));
        assertEquals("PDF_EMBEDDED_FILES", attEx.rejectionCode());

        FileRejectionException corruptEx =
                assertThrows(FileRejectionException.class, () -> pdfScanner.inspect("%PDF-1.7\ncorrupt-body".getBytes(StandardCharsets.UTF_8)));
        assertEquals("CORRUPT_PDF", corruptEx.rejectionCode());
    }

    @Test
    void docxScannerAcceptsCleanDocxAndRejectsMacrosXxeZipSlipAndGenericZip() throws Exception {
        assertDoesNotThrow(() -> docxScanner.inspect(createMinimalDocx(null)));

        // Macro VBA incrustada (.docm disfrazado de .docx)
        byte[] withMacro = createMinimalDocx(Map.of("word/vbaProject.bin", "VBA".getBytes(StandardCharsets.UTF_8)));
        var macroEx = assertThrows(FileRejectionException.class, () -> docxScanner.inspect(withMacro));
        assertEquals("DOCX_MACRO_OR_EMBEDDED", macroEx.rejectionCode());

        // XXE en XML
        byte[] withXxe = createMinimalDocx(Map.of("word/custom.xml", "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><r/>".getBytes(StandardCharsets.UTF_8)));
        var xxeEx = assertThrows(FileRejectionException.class, () -> docxScanner.inspect(withXxe));
        assertEquals("DOCX_XXE_BLOCKED", xxeEx.rejectionCode());

        // Zip-slip path traversal
        byte[] withZipSlip = createZipWithRawEntry("../evil.txt", "x".getBytes(StandardCharsets.UTF_8));
        var slipEx = assertThrows(FileRejectionException.class, () -> docxScanner.inspect(withZipSlip));
        assertEquals("PATH_TRAVERSAL_ATTEMPT", slipEx.rejectionCode());

        // ZIP genérico (no es DOCX válido)
        byte[] plainZip = createZipWithRawEntry("hola.txt", "hola mundo".getBytes(StandardCharsets.UTF_8));
        var zipEx = assertThrows(FileRejectionException.class, () -> docxScanner.inspect(plainZip));
        assertEquals("BLOCKED_ARCHIVE", zipEx.rejectionCode());
    }

    @Test
    void clamAvScannerHandlesOkInfectedAndFailClosed() throws Exception {
        // Servidor mock local protocolo INSTREAM de clamd
        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            Thread responder = new Thread(() -> {
                try {
                    for (int i = 0; i < 2; i++) {
                        try (Socket client = server.accept()) {
                            byte[] received = readInstreamPayload(client.getInputStream());
                            OutputStream out = client.getOutputStream();
                            String text = new String(received, StandardCharsets.US_ASCII);
                            String reply = text.contains("EICAR")
                                    ? "stream: Win.Test.EICAR_HDB-1 FOUND\0"
                                    : "stream: OK\0";
                            out.write(reply.getBytes(StandardCharsets.UTF_8));
                            out.flush();
                        }
                    }
                } catch (Exception ignored) {}
            });
            responder.setDaemon(true);
            responder.start();

            var clam = new ClamAvAntivirusScanner("127.0.0.1", port, 3000);
            var clean = clam.scan("safe-content".getBytes(StandardCharsets.UTF_8));
            assertTrue(clean.clean());
            assertEquals("limpio", clean.status());

            var infected = clam.scan("EICAR-payload".getBytes(StandardCharsets.UTF_8));
            assertFalse(infected.clean());
            assertEquals("infectado", infected.status());
            assertEquals("Win.Test.EICAR_HDB-1", infected.signature());
        }

        // Puerto cerrado -> fail-closed
        var router = new AntivirusRouter(new ClamAvAntivirusScanner("127.0.0.1", 1, 1000));
        var unavailableEx = assertThrows(FileRejectionException.class, () -> router.scanOrThrow(new byte[] {1, 2, 3}));
        assertEquals("ANTIVIRUS_UNAVAILABLE", unavailableEx.rejectionCode());
    }

    @Test
    void sensitiveCryptoAndRateLimiterEnforceIntegrityAndLimits() {
        var props = FileUploadProperties.defaultsForTests();
        var crypto = new SensitiveEnvelopeCrypto(props);
        UUID fileId = UUID.randomUUID();
        byte[] plain = "DNI-44556677".getBytes(StandardCharsets.UTF_8);
        byte[] encrypted = crypto.encrypt(plain, fileId, "canchero-kyc-sensitive", "clean/a.jpg");
        assertArrayEquals(plain, crypto.decrypt(encrypted, fileId, "canchero-kyc-sensitive", "clean/a.jpg"));
        encrypted[encrypted.length - 1] ^= 0x55;
        assertThrows(IllegalStateException.class, () -> crypto.decrypt(encrypted, fileId, "canchero-kyc-sensitive", "clean/a.jpg"));

        Clock fixed = Clock.fixed(Instant.parse("2026-11-25T15:00:00Z"), ZoneOffset.UTC);
        var limiter = new FileRateLimiter(2, 3, fixed);
        UUID u1 = UUID.randomUUID();
        UUID u2 = UUID.randomUUID();
        UUID u3 = UUID.randomUUID();
        assertTrue(limiter.tryConsume(u1, "1.2.3.4"));
        assertTrue(limiter.tryConsume(u1, "1.2.3.4"));
        assertTrue(limiter.tryConsume(u2, "1.2.3.4"));  // 3ra petición en esa IP aún pasa
        assertFalse(limiter.tryConsume(u3, "1.2.3.4")); // 4ta petición supera límite por IP (3)
        assertFalse(limiter.tryConsume(u1, "5.6.7.8")); // u1 ya superó su límite por usuario (2)
        assertTrue(limiter.tryConsume(u2, "5.6.7.8"));  // u2 en otra IP aún tiene cupo (1 de 2)
    }

    private void assertRejectedCode(String expectedCode, byte[] data) {
        FileRejectionException ex = assertThrows(FileRejectionException.class, () -> magicDetector.detectStrict(data));
        assertEquals(expectedCode, ex.rejectionCode());
    }

    private static byte[] createPngOrJpeg(String format, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(22, 163, 74));
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, format, baos);
        return baos.toByteArray();
    }

    private static byte[] createMinimalPdf(boolean withJs, boolean withEmbeddedFile) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            if (withJs) {
                doc.getDocumentCatalog().setOpenAction(new PDActionJavaScript("app.alert('xss')"));
            }
            if (withEmbeddedFile) {
                PDComplexFileSpecification fs = new PDComplexFileSpecification();
                fs.setFile("secret.txt");
                PDEmbeddedFile ef = new PDEmbeddedFile(doc, new ByteArrayInputStream("hi".getBytes(StandardCharsets.UTF_8)));
                fs.setEmbeddedFile(ef);
                PDEmbeddedFilesNameTreeNode tree = new PDEmbeddedFilesNameTreeNode();
                tree.setNames(Map.of("secret.txt", fs));
                PDDocumentNameDictionary names = new PDDocumentNameDictionary(doc.getDocumentCatalog());
                names.setEmbeddedFiles(tree);
                doc.getDocumentCatalog().setNames(names);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] createMinimalDocx(Map<String, byte[]> extraEntries) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write(
                    """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                      <Override PartName="/word/document.xml"
                        ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                    </Types>
                    """.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body/></w:document>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            if (extraEntries != null) {
                for (var entry : extraEntries.entrySet()) {
                    zos.putNextEntry(new ZipEntry(entry.getKey()));
                    zos.write(entry.getValue());
                    zos.closeEntry();
                }
            }
        }
        return baos.toByteArray();
    }

    private static byte[] createZipWithRawEntry(String entryName, byte[] content) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry(entryName));
            zos.write(content);
            zos.closeEntry();
        }
        return baos.toByteArray();
    }

    private static byte[] readInstreamPayload(InputStream in) throws Exception {
        // Leer "zINSTREAM\0"
        byte[] header = in.readNBytes(10);
        assertEquals("zINSTREAM\0", new String(header, StandardCharsets.US_ASCII));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            byte[] lenBytes = in.readNBytes(4);
            int len = ByteBuffer.wrap(lenBytes).getInt();
            if (len == 0) {
                break;
            }
            out.writeBytes(in.readNBytes(len));
        }
        return out.toByteArray();
    }

    /**
     * Inserta un segmento APP1 EXIF/TIFF válido con GPS IFD (Lima: -12.0464, -77.0428) justo después del SOI FF D8
     * y añade una cola arbitraria al final del JPEG para verificar que ambos se manejan/eliminan correctamente.
     */
    private static byte[] appendExifGpsAndTrailing(byte[] jpg, double lat, double lon, String trailing) throws Exception {
        // Construimos TIFF big-endian mínimo:
        // Header (8): MM 00 2A 00 00 00 00 08
        // IFD0 at offset 8 (2 bytes count=1 + 12 bytes GPS_IFD_Pointer tag 0x8825 + 4 bytes next=0) => ends at 26
        // GPS IFD at offset 26: 4 entries (LatRef, Lat, LonRef, Lon) => 2 + 4*12 + 4 = 54 => ends at 80
        // Values at offset 80: Lat (24 bytes rationals), Lon (24 bytes rationals) => total TIFF = 128 bytes
        ByteBuffer tiff = ByteBuffer.allocate(128).order(ByteOrder.BIG_ENDIAN);
        tiff.put((byte) 'M').put((byte) 'M').putShort((short) 0x002A).putInt(8);
        // IFD0
        tiff.putShort((short) 1);
        tiff.putShort((short) 0x8825).putShort((short) 4).putInt(1).putInt(26); // GPSInfoIFDPointer
        tiff.putInt(0);
        // GPS IFD @ 26
        tiff.putShort((short) 4);
        // 1: GPSLatitudeRef (ASCII count=2 -> 'S'\0 in value slot)
        tiff.putShort((short) 0x0001).putShort((short) 2).putInt(2).put((byte) (lat < 0 ? 'S' : 'N')).put((byte) 0).putShort((short) 0);
        // 2: GPSLatitude (RATIONAL count=3 -> offset 80)
        tiff.putShort((short) 0x0002).putShort((short) 5).putInt(3).putInt(80);
        // 3: GPSLongitudeRef (ASCII count=2 -> 'W'\0)
        tiff.putShort((short) 0x0003).putShort((short) 2).putInt(2).put((byte) (lon < 0 ? 'W' : 'E')).put((byte) 0).putShort((short) 0);
        // 4: GPSLongitude (RATIONAL count=3 -> offset 104)
        tiff.putShort((short) 0x0004).putShort((short) 5).putInt(3).putInt(104);
        tiff.putInt(0);
        // Rationals @ 80 and @ 104
        writeDmsRationals(tiff, 80, Math.abs(lat));
        writeDmsRationals(tiff, 104, Math.abs(lon));

        byte[] tiffBytes = tiff.array();
        int app1Len = 2 + 6 + tiffBytes.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF);
        out.write(0xD8);
        out.write(0xFF);
        out.write(0xE1);
        out.write((app1Len >> 8) & 0xFF);
        out.write(app1Len & 0xFF);
        out.write("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        out.write(tiffBytes);
        out.write(jpg, 2, jpg.length - 2);
        out.write(trailing.getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    private static void writeDmsRationals(ByteBuffer buf, int offset, double absDeg) {
        int deg = (int) absDeg;
        double minFull = (absDeg - deg) * 60.0;
        int min = (int) minFull;
        long secScaled = Math.round((minFull - min) * 60.0 * 1000.0);
        buf.position(offset);
        buf.putInt(deg).putInt(1);
        buf.putInt(min).putInt(1);
        buf.putInt((int) secScaled).putInt(1000);
    }
}
