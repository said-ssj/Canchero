package pe.canchero.backend.service;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformThemeServiceTest {

    private static PlatformThemeService.Theme theme(String primario, String fuente, String nombre) {
        return new PlatformThemeService.Theme(primario, "#f5821f", fuente, nombre, ".MVP");
    }

    @Test
    void acceptsDefaultThemeAndNormalizes() {
        var t = PlatformThemeService.validate(theme("#27802D", " Outfit ", "  Canchero "));
        assertEquals("#27802d", t.colorPrimario());
        assertEquals("outfit", t.fuente());
        assertEquals("Canchero", t.nombreMarca());
    }

    @Test
    void rejectsLightPrimaryBecauseWhiteButtonTextWouldBeUnreadable() {
        assertTrue(PlatformThemeService.contrastWithWhite("#ffeb3b") < 3.0);
        assertThrows(ResponseStatusException.class, () -> PlatformThemeService.validate(theme("#ffeb3b", "jakarta", "X")));
    }

    @Test
    void rejectsInvalidColorFontAndEmptyName() {
        assertThrows(ResponseStatusException.class, () -> PlatformThemeService.validate(theme("red", "jakarta", "X")));
        assertThrows(ResponseStatusException.class, () -> PlatformThemeService.validate(theme("#27802d", "comic-sans", "X")));
        assertThrows(ResponseStatusException.class, () -> PlatformThemeService.validate(theme("#27802d", "jakarta", "  ")));
    }

    @Test
    void stripsMarkupFromBrandTexts() {
        var t = PlatformThemeService.validate(theme("#27802d", "jakarta", "<script>Canchero</script>"));
        assertEquals("scriptCanchero/script", t.nombreMarca());
    }
}
