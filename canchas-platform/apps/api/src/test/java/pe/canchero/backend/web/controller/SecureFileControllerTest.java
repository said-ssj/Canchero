package pe.canchero.backend.web.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pe.canchero.backend.config.ApiAuthorizationInterceptor;
import pe.canchero.backend.service.AuthService;
import pe.canchero.backend.service.AuthTokenService;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;
import pe.canchero.backend.service.files.FileDomainModels.QuotaDto;
import pe.canchero.backend.service.files.FileDomainModels.ServedFileContent;
import pe.canchero.backend.service.files.FileUploadProperties;
import pe.canchero.backend.service.files.SecureFileService;
import pe.canchero.backend.web.dto.AuthUserDto;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pe.canchero.backend.it.PostgresTestSupport.PLAYER_1;
import static pe.canchero.backend.it.PostgresTestSupport.PLAYER_1_ID;

class SecureFileControllerTest {

    @Test
    void enforcesAuthenticationAdminAuditRoleAndSecurityHeaders() throws Exception {
        var sessions = new AuthTokenService("unit-test-only-secret-for-files");
        var accounts = mock(AuthService.class);
        var files = mock(SecureFileService.class);
        var props = FileUploadProperties.defaultsForTests();

        UUID adminId = UUID.fromString("99999999-9999-9999-9999-999999999999");
        var superAdmin = new AuthUserDto(adminId.toString(), "Admin", "admin@canchero.pe", "999999999", "superadmin");
        when(accounts.currentUser(PLAYER_1_ID)).thenReturn(Optional.of(PLAYER_1));
        when(accounts.currentUser(adminId)).thenReturn(Optional.of(superAdmin));
        when(files.getQuota(PLAYER_1)).thenReturn(new QuotaDto(0, 100_000_000L, 100_000_000L, 5_242_880L, 10_485_760L));

        MockMvc mvc =
                MockMvcBuilders.standaloneSetup(new SecureFileController(files, props))
                        .addInterceptors(new ApiAuthorizationInterceptor(sessions, accounts))
                        .build();

        // 1. Sin token en /api/files/quota -> 401
        mvc.perform(get("/api/files/quota")).andExpect(status().isUnauthorized());

        // 2. Jugador autenticado consulta su cuota -> 200
        mvc.perform(get("/api/files/quota").header("Authorization", "Bearer " + sessions.issue(PLAYER_1_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxImageBytes").value(5_242_880));

        // 3. Jugador común intentando leer rechazos administrativos -> 403
        UUID fileId = UUID.randomUUID();
        when(files.listRejectedAttempts(PLAYER_1))
                .thenThrow(new FileRejectionException(HttpStatus.FORBIDDEN, "ADMIN_ONLY", "Solo administradores"));
        mvc.perform(get("/api/files/admin/rejected-attempts")
                        .header("Authorization", "Bearer " + sessions.issue(PLAYER_1_ID)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_ONLY"));

        // 4. Superadmin sí puede consultar auditoría
        when(files.listAuditLogs(superAdmin, fileId)).thenReturn(List.of());
        mvc.perform(get("/api/files/admin/audit/" + fileId)
                        .header("Authorization", "Bearer " + sessions.issue(adminId)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        // 5. Descarga con URL firmada devuelve cabeceras restrictivas obligatorias
        byte[] imgBytes = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9};
        when(files.serveSignedContent(
                        eq(fileId), eq(PLAYER_1_ID), anyLong(), eq("inline"), isNull(), isNull(), eq("valid-sig"), anyString(), any()))
                .thenReturn(new ServedFileContent(imgBytes, "image/jpeg", fileId + ".jpg", "inline", false));

        mvc.perform(get("/api/files/" + fileId + "/content")
                        .param("uid", PLAYER_1_ID.toString())
                        .param("exp", "2000000000")
                        .param("disp", "inline")
                        .param("token", "valid-sig"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + fileId + ".jpg\""))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().contentType("image/jpeg"));

        // 6. Firma inválida o expirada en descarga -> 401
        when(files.serveSignedContent(
                        eq(fileId), eq(PLAYER_1_ID), anyLong(), eq("attachment"), isNull(), isNull(), eq("bad-sig"), anyString(), any()))
                .thenThrow(new FileRejectionException(HttpStatus.UNAUTHORIZED, "SIGNED_URL_INVALID", "Firma inválida"));

        mvc.perform(get("/api/files/" + fileId + "/content")
                        .param("uid", PLAYER_1_ID.toString())
                        .param("exp", "2000000000")
                        .param("disp", "attachment")
                        .param("token", "bad-sig"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SIGNED_URL_INVALID"));
    }
}
