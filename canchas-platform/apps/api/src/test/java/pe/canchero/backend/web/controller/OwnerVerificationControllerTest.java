package pe.canchero.backend.web.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.config.ApiAuthorizationInterceptor;
import pe.canchero.backend.service.AuthService;
import pe.canchero.backend.service.AuthTokenService;
import pe.canchero.backend.service.verification.OwnerVerificationService;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pe.canchero.backend.it.PostgresTestSupport.PLAYER_1;
import static pe.canchero.backend.it.PostgresTestSupport.PLAYER_1_ID;

class OwnerVerificationControllerTest {

    @Test
    void enforcesAuthAndSuperadminOnlyAdminQueue() throws Exception {
        var sessions = new AuthTokenService("unit-test-secret-owner-verification");
        var accounts = mock(AuthService.class);
        var service = mock(OwnerVerificationService.class);

        UUID adminId = UUID.fromString("99999999-9999-9999-9999-999999999999");
        var superAdmin = new AuthUserDto(adminId.toString(), "Admin", "admin@canchero.pe", "999999999", "superadmin");
        when(accounts.currentUser(PLAYER_1_ID)).thenReturn(Optional.of(PLAYER_1));
        when(accounts.currentUser(adminId)).thenReturn(Optional.of(superAdmin));

        when(service.listAdminQueue(PLAYER_1, "ALL"))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo superadmin"));
        when(service.listAdminQueue(superAdmin, "ALL")).thenReturn(List.of());

        MockMvc mvc =
                MockMvcBuilders.standaloneSetup(new OwnerVerificationController(service))
                        .addInterceptors(new ApiAuthorizationInterceptor(sessions, accounts))
                        .build();

        mvc.perform(get("/api/owner-verification/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/owner-verification/admin/queue")
                        .header("Authorization", "Bearer " + sessions.issue(PLAYER_1_ID)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/owner-verification/admin/queue")
                        .header("Authorization", "Bearer " + sessions.issue(adminId)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }
}
