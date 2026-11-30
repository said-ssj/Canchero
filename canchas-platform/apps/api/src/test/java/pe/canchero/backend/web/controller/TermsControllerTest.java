package pe.canchero.backend.web.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pe.canchero.backend.service.TermsService;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.LegalDocumentResponse;
import pe.canchero.backend.web.dto.TermsResponse;
import pe.canchero.backend.web.dto.UpdateLegalDocumentRequest;
import pe.canchero.backend.web.dto.UpdateTermsRequest;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TermsControllerTest {

    private TermsService termsService;
    private MockMvc mockMvc;

    private final UUID superAdminId = UUID.randomUUID();
    private final AuthUserDto superAdmin = new AuthUserDto(superAdminId.toString(), "Super Admin", "super@canchero.pe", "999111222", "superadmin");

    @BeforeEach
    void setUp() {
        termsService = Mockito.mock(TermsService.class);
        TermsController controller = new TermsController(termsService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void getTermsPublic() throws Exception {
        when(termsService.getTerms()).thenReturn(
                new TermsResponse("2026-11-30", "Contenido de prueba", OffsetDateTime.now(ZoneOffset.UTC), "Admin")
        );

        mockMvc.perform(get("/api/terms"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("2026-11-30"))
                .andExpect(jsonPath("$.contenido").value("Contenido de prueba"));
    }

    @Test
    void getPrivacyDocumentPublic() throws Exception {
        when(termsService.getDocument("privacidad")).thenReturn(
                new LegalDocumentResponse("privacidad", "2026-11-30", "Política de privacidad", OffsetDateTime.now(ZoneOffset.UTC), "Admin")
        );

        mockMvc.perform(get("/api/terms/document/privacidad"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("privacidad"))
                .andExpect(jsonPath("$.version").value("2026-11-30"))
                .andExpect(jsonPath("$.contenido").value("Política de privacidad"));
    }

    @Test
    void updatePrivacyDocumentSuccessWithSuperadmin() throws Exception {
        when(termsService.updateDocument(eq("privacidad"), any(UpdateLegalDocumentRequest.class), eq(superAdmin))).thenReturn(
                new LegalDocumentResponse("privacidad", "2026-12-01", "Privacidad actualizada", OffsetDateTime.now(ZoneOffset.UTC), "Super Admin")
        );

        mockMvc.perform(put("/api/terms/document/privacidad")
                        .requestAttr("auth.user", superAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":\"2026-12-01\",\"contenido\":\"Privacidad actualizada\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("privacidad"))
                .andExpect(jsonPath("$.version").value("2026-12-01"))
                .andExpect(jsonPath("$.contenido").value("Privacidad actualizada"));
    }

    @Test
    void updateTermsRequiresAuth() throws Exception {
        mockMvc.perform(put("/api/terms")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":\"2026-12-01\",\"contenido\":\"Nuevo contenido\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void updateTermsSuccessWithSuperadmin() throws Exception {
        when(termsService.updateTerms(any(UpdateTermsRequest.class), eq(superAdmin))).thenReturn(
                new TermsResponse("2026-12-01", "Nuevo contenido", OffsetDateTime.now(ZoneOffset.UTC), "Super Admin")
        );

        mockMvc.perform(put("/api/terms")
                        .requestAttr("auth.user", superAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":\"2026-12-01\",\"contenido\":\"Nuevo contenido\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("2026-12-01"))
                .andExpect(jsonPath("$.contenido").value("Nuevo contenido"));
    }
}
