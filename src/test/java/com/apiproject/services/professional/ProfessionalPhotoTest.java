package com.apiproject.services.professional;

import com.apiproject.DTOs.Professional.ProfessionalProfileRequestDTO;
import com.cloudinary.Cloudinary;
import com.cloudinary.Uploader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Foto del perfil profesional por Cloudinary (PATCH /api/professionals/me/photo). */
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
        professional = jdbc.queryForObject("INSERT INTO clients (full_name,email,username,password,email_verified) VALUES (?,?,?,?,?) RETURNING id",
                Long.class, "Pro", email, email, "x", true);
    }

    private ProfessionalProfileRequestDTO request(String photo) {
        return new ProfessionalProfileRequestDTO("Pro", "Plomero", null, "hogar", List.of(), null, null, photo, null, null,
                new BigDecimal("11"), new BigDecimal("-74.8"), null, null);
    }

    private MockMultipartFile image() {
        return new MockMultipartFile("photo", "yo.jpg", "image/jpeg", new byte[]{1, 2, 3});
    }

    @Test
    void subeLaFotoYBorraLaAnteriorDeCloudinary() throws Exception {
        profiles.upsert(professional, request("https://res.cloudinary.com/demo/image/upload/v123/profesionales/perfiles/vieja.jpg"));
        when(uploader.upload(any(byte[].class), anyMap()))
                .thenReturn(Map.of("secure_url", "https://res.cloudinary.com/demo/image/upload/v456/profesionales/perfiles/nueva.jpg"));

        String photo = profiles.uploadPhoto(professional, image()).photo();

        assertEquals("https://res.cloudinary.com/demo/image/upload/v456/profesionales/perfiles/nueva.jpg", photo);
        verify(uploader).upload(any(byte[].class), argThat(opts -> "profesionales/perfiles".equals(opts.get("folder"))));
        verify(uploader).destroy(eq("profesionales/perfiles/vieja"), anyMap());
    }

    @Test
    void noBorraFotosExternasYElPutSinFotoLaConserva() throws Exception {
        profiles.upsert(professional, request("https://picsum.photos/seed/x/400/400"));
        when(uploader.upload(any(byte[].class), anyMap())).thenReturn(Map.of("secure_url", "https://res.cloudinary.com/demo/image/upload/v1/p.jpg"));

        profiles.uploadPhoto(professional, image());
        verify(uploader, never()).destroy(anyString(), anyMap());

        assertEquals("https://res.cloudinary.com/demo/image/upload/v1/p.jpg", profiles.upsert(professional, request(null)).profile().photo());
        assertNull(profiles.upsert(professional, request("")).profile().photo());
    }

    @Test
    void rechazaArchivoVacioNoImagenOSinPerfil() {
        assertStatus(404, () -> profiles.uploadPhoto(professional, image()));
        profiles.upsert(professional, request(null));
        assertStatus(400, () -> profiles.uploadPhoto(professional, new MockMultipartFile("photo", "a.jpg", "image/jpeg", new byte[0])));
        assertStatus(400, () -> profiles.uploadPhoto(professional, new MockMultipartFile("photo", "a.pdf", "application/pdf", new byte[]{1})));
        verifyNoInteractions(uploader);
    }

    private void assertStatus(int status, org.junit.jupiter.api.function.Executable action) {
        assertEquals(status, assertThrows(ResponseStatusException.class, action).getStatusCode().value());
    }
}
