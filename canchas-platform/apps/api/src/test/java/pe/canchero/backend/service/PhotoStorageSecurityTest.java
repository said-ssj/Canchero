package pe.canchero.backend.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.files.SecureFileService;
import pe.canchero.backend.service.files.FileUploadProperties;
import pe.canchero.backend.service.files.FileDomainModels.*;
import pe.canchero.backend.web.controller.PhotoStorageController;
import pe.canchero.backend.web.dto.AuthUserDto;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PhotoStorageSecurityTest {
    @Test void legacyImagesMustCompleteTheSecurePipelineBeforeBecomingPublic() throws Exception {
        var files = mock(SecureFileService.class);
        var properties = mock(FileUploadProperties.class);
        when(properties.chunkSizeBytes()).thenReturn(4);
        var controller = new PhotoStorageController(files, properties);
        var user = new AuthUserDto(UUID.randomUUID().toString(), "Owner", "owner@example.test", "", "dueno");
        var request = new MockHttpServletRequest(); request.setAttribute("auth.user", user);
        UUID id = UUID.randomUUID();
        when(files.initUpload(eq(user), any(), any(), any())).thenReturn(
                new UploadInitResponse(id,"pendiente","CHUNKED_API",null,4,2,5242880,"images"));
        var metadata = mock(FileMetadataDto.class);
        when(metadata.id()).thenReturn(id); when(metadata.estado()).thenReturn("limpio");
        when(metadata.mimeType()).thenReturn("image/png");
        when(files.completeUpload(eq(user),any(),any(),eq(id))).thenReturn(metadata);
        var image = new MockMultipartFile("file", "image.png", "image/png", new byte[8]);
        assertEquals("http://localhost/api/public-images/" + id, controller.uploadImage(image,"uploads",request).getBody().url());
        verify(files).uploadChunk(eq(user),any(),eq(id),eq(0),any());
        verify(files).uploadChunk(eq(user),any(),eq(id),eq(1),any());
        when(metadata.estado()).thenReturn("rechazado");
        assertThrows(ResponseStatusException.class, () -> controller.uploadImage(image,"uploads",request));
    }

    @Test void unauthenticatedAndUnknownFoldersNeverReachStorage() {
        var files = mock(SecureFileService.class);
        var controller = new PhotoStorageController(files,mock(FileUploadProperties.class));
        var request = new MockHttpServletRequest();
        var image = new MockMultipartFile("file","image.png","image/png",new byte[8]);
        assertThrows(ResponseStatusException.class, () -> controller.uploadImage(image,"uploads",request));
        request.setAttribute("auth.user",new AuthUserDto(UUID.randomUUID().toString(),"Owner","owner@example.test","","dueno"));
        assertThrows(ResponseStatusException.class, () -> controller.uploadImage(image,"../private",request));
        verifyNoInteractions(files);
    }
}
