package com.apiproject.services.professional;

import com.apiproject.DTOs.Professional.ProfessionalProfileRequestDTO;
import com.cloudinary.Cloudinary;
import com.cloudinary.Uploader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * PATCH /api/professionals/me/photo (V29): la foto del perfil de servicios es la de la cuenta del admin,
 * asi que se sube con la misma logica de /api/user/upload-profile y no se duplica.
 */
@SpringBootTest
@Transactional
class ProfessionalPhotoTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ProfessionalProfileService profiles;
    @MockitoBean Cloudinary cloudinary;
    Uploader uploader = mock(Uploader.class);
    long professional;

    @BeforeEach
    void seed() {
        when(cloudinary.uploader()).thenReturn(uploader);
        String email = UUID.randomUUID() + "@test.local";
        professional = jdbc.queryForObject("""
                INSERT INTO users (full_name,email,password,email_verified,business_name,latitude,longitude,profile_photo)
                VALUES ('Pro',?,'x',TRUE,'Plomeria Pro',11,-74.8,'perfiles/vieja') RETURNING id
                """, Long.class, email);
    }

    private ProfessionalProfileRequestDTO request() {
        return new ProfessionalProfileRequestDTO(null, "Plomero", null, "hogar", List.of(), null, null, null, null, null, null, null);
    }

    private MockMultipartFile image() {
        return new MockMultipartFile("photo", "yo.jpg", "image/jpeg", new byte[]{1, 2, 3});
    }

    @Test
    void subeLaFotoALaCuentaDelAdmin() throws Exception {
        profiles.upsert(professional, request());
        when(uploader.upload(any(byte[].class), anyMap()))
                .thenReturn(Map.of("secure_url", "https://res.cloudinary.com/demo/image/upload/v456/perfiles/nueva.jpg",
                        "public_id", "perfiles/nueva"));

        String photo = profiles.uploadPhoto(professional, image()).photo();

        assertEquals("https://res.cloudinary.com/demo/image/upload/v456/perfiles/nueva.jpg", photo);
        assertEquals(photo, jdbc.queryForObject("SELECT profile_photo_url FROM users WHERE id=?", String.class, professional));
        verify(uploader).destroy(eq("perfiles/vieja"), anyMap());
    }

    @Test
    void rechazaArchivoVacioNoImagenOSinPerfil() {
        assertStatus(404, () -> profiles.uploadPhoto(professional, image()));
        profiles.upsert(professional, request());
        assertStatus(400, () -> profiles.uploadPhoto(professional, new MockMultipartFile("photo", "a.jpg", "image/jpeg", new byte[0])));
        assertStatus(400, () -> profiles.uploadPhoto(professional, new MockMultipartFile("photo", "a.pdf", "application/pdf", new byte[]{1})));
        verifyNoInteractions(uploader);
    }

    private void assertStatus(int status, Executable action) {
        assertEquals(status, assertThrows(ResponseStatusException.class, action).getStatusCode().value());
    }
}
