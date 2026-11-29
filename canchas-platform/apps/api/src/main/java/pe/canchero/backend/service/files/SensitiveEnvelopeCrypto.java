package pe.canchero.backend.service.files;

import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

/**
 * Cifrado adicional AES-256-GCM en capa de aplicación para documentos sensibles
 * (DNI, selfie, contratos, licencias) almacenados en el bucket privado separado.
 */
@Component
public class SensitiveEnvelopeCrypto {

    private static final byte[] MAGIC = new byte[] {'C', 'N', 'K', '1'};
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    public SensitiveEnvelopeCrypto(FileUploadProperties properties) {
        String encoded = properties.sensitiveEncryptionKeyBase64();
        if (encoded == null || encoded.isBlank()) {
            if (properties.isProduction()) {
                throw new IllegalStateException(
                        "FILES_SENSITIVE_ENCRYPTION_KEY (Base64 de 32 bytes) es obligatoria en producción");
            }
            this.key = null;
            return;
        }
        byte[] raw = Base64.getDecoder().decode(encoded);
        if (raw.length != 32) {
            throw new IllegalArgumentException(
                    "FILES_SENSITIVE_ENCRYPTION_KEY debe decodificar exactamente a 32 bytes (AES-256)");
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    public boolean isEnabled() {
        return key != null;
    }

    public byte[] encrypt(byte[] plaintext, UUID fileId, String bucket, String objectKey) {
        if (key == null) {
            throw new IllegalStateException("El cifrado de documentos sensibles no está configurado");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(fileId, bucket, objectKey));
            byte[] ciphertext = cipher.doFinal(plaintext);
            byte[] out = new byte[MAGIC.length + IV_BYTES + ciphertext.length];
            System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
            System.arraycopy(iv, 0, out, MAGIC.length, IV_BYTES);
            System.arraycopy(ciphertext, 0, out, MAGIC.length + IV_BYTES, ciphertext.length);
            return out;
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo cifrar el documento sensible", ex);
        }
    }

    public byte[] decrypt(byte[] envelope, UUID fileId, String bucket, String objectKey) {
        if (key == null) {
            throw new IllegalStateException("Falta FILES_SENSITIVE_ENCRYPTION_KEY para descifrar el documento");
        }
        if (envelope == null || envelope.length <= MAGIC.length + IV_BYTES + 16) {
            throw new IllegalStateException("Sobre cifrado inválido o truncado");
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (envelope[i] != MAGIC[i]) {
                throw new IllegalStateException("Cabecera de cifrado incompatible");
            }
        }
        try {
            byte[] iv = Arrays.copyOfRange(envelope, MAGIC.length, MAGIC.length + IV_BYTES);
            byte[] ciphertext = Arrays.copyOfRange(envelope, MAGIC.length + IV_BYTES, envelope.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(fileId, bucket, objectKey));
            return cipher.doFinal(ciphertext);
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo descifrar ni autenticar el documento sensible", ex);
        }
    }

    private static byte[] aad(UUID fileId, String bucket, String objectKey) {
        return (fileId + ":" + bucket + ":" + objectKey).getBytes(StandardCharsets.UTF_8);
    }
}
