package com.apiproject.repositories.admin;

import com.apiproject.entities.admin.McpApiKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Buscamos las claves MCP activas del admin y registramos cuándo se usaron. */
public interface McpApiKeyRepository extends JpaRepository<McpApiKey, Long> {

    /** Lo que usa el filtro en cada peticion a /mcp: la key por su hash, solo si no esta revocada. */
    Optional<McpApiKey> findByKeyHashAndRevokedAtIsNull(String keyHash);

    List<McpApiKey> findByUserIdAndRevokedAtIsNullOrderByIdDesc(Long userId);

    long countByUserIdAndRevokedAtIsNull(Long userId);

    Optional<McpApiKey> findByIdAndUserId(Long id, Long userId);

    /**
     * Marca el ultimo uso, pero como mucho una vez cada pocos minutos (umbral = now - N): asi una
     * sesion de la IA con muchas llamadas no escribe en la BD en cada una.
     */
    @Modifying
    @Query("UPDATE McpApiKey k SET k.lastUsedAt = :now WHERE k.id = :id AND (k.lastUsedAt IS NULL OR k.lastUsedAt < :threshold)")
    int touchLastUsed(@Param("id") Long id, @Param("now") LocalDateTime now, @Param("threshold") LocalDateTime threshold);
}
