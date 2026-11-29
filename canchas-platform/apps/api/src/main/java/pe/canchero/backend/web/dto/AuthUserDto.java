package pe.canchero.backend.web.dto;

public record AuthUserDto(
        String id,
        String nombre,
        String email,
        String telefono,
        String rol,
        boolean verificacionDuenoRequerida,
        boolean localOwnerPreview) {
    public AuthUserDto(String id, String nombre, String email, String telefono, String rol) {
        this(id, nombre, email, telefono, rol, false, false);
    }
    public AuthUserDto(String id, String nombre, String email, String telefono, String rol, boolean verificacionDuenoRequerida) {
        this(id, nombre, email, telefono, rol, verificacionDuenoRequerida, false);
    }
}
