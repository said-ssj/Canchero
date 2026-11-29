package pe.canchero.backend.service.files;

import pe.canchero.backend.service.files.FileDomainModels.AntivirusResult;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Cliente nativo de ClamAV clamd sobre TCP usando el protocolo INSTREAM (sin dependencias externas).
 */
public class ClamAvAntivirusScanner implements AntivirusScanner {

    private static final int STREAM_CHUNK_SIZE = 8192;

    private final String host;
    private final int port;
    private final int timeoutMs;

    public ClamAvAntivirusScanner(String host, int port, int timeoutMs) {
        this.host = host;
        this.port = port;
        this.timeoutMs = Math.max(1000, timeoutMs);
    }

    @Override
    public String engineName() {
        return "clamav";
    }

    @Override
    public AntivirusResult scan(byte[] content) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            socket.setSoTimeout(timeoutMs);

            OutputStream out = socket.getOutputStream();
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));

            int offset = 0;
            byte[] lenPrefix = new byte[4];
            while (offset < content.length) {
                int len = Math.min(STREAM_CHUNK_SIZE, content.length - offset);
                ByteBuffer.wrap(lenPrefix).putInt(len);
                out.write(lenPrefix);
                out.write(content, offset, len);
                offset += len;
            }
            out.write(new byte[] {0, 0, 0, 0});
            out.flush();

            String response = readResponse(socket.getInputStream());
            if ("stream: OK".equals(response)) {
                return new AntivirusResult(true, "limpio", engineName(), null);
            }
            if (response.startsWith("stream: ") && response.endsWith(" FOUND")) {
                String signature = response.substring("stream: ".length(), response.length() - " FOUND".length()).trim();
                return new AntivirusResult(false, "infectado", engineName(), signature);
            }
            return new AntivirusResult(false, "error", engineName(), "RESPUESTA_CLAMAV_INVALIDA");
        } catch (Exception ex) {
            return new AntivirusResult(false, "error", engineName(), ex.getClass().getSimpleName());
        }
    }

    private static String readResponse(InputStream in) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
        int b;
        while ((b = in.read()) != -1) {
            if (b == 0 || baos.size() >= 1024) {
                break;
            }
            baos.write(b);
        }
        return baos.toString(StandardCharsets.UTF_8).trim();
    }
}
