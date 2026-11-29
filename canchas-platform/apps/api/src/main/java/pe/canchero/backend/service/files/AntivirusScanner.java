package pe.canchero.backend.service.files;

import pe.canchero.backend.service.files.FileDomainModels.AntivirusResult;

/** Contrato de escaneo antivirus previo a marcar un archivo como limpio. */
public interface AntivirusScanner {
    String engineName();
    AntivirusResult scan(byte[] content);
}
