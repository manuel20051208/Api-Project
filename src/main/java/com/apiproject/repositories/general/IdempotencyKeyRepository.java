package com.apiproject.repositories.general;

import com.apiproject.entities.general.IdempotencyKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, Long> {

    // Reclama la llave. Si otra compra con la misma llave sigue en curso, Postgres espera a que
    // termine (respetando lock_timeout): si hizo commit devuelve 0 (ya existe), si fallo inserta esta.
    @Modifying
    @Query(value = "INSERT INTO idempotency_keys (client_id, scope, idem_key, request_hash, created_at) " +
            "VALUES (:clientId, :scope, :key, :requestHash, :createdAt) " +
            "ON CONFLICT (client_id, scope, idem_key) DO NOTHING", nativeQuery = true)
    int tryClaim(@Param("clientId") Long clientId,
                 @Param("scope") String scope,
                 @Param("key") String key,
                 @Param("requestHash") String requestHash,
                 @Param("createdAt") LocalDateTime createdAt);

    Optional<IdempotencyKey> findByClientIdAndScopeAndIdemKey(Long clientId, String scope, String idemKey);

    @Modifying
    @Query(value = "UPDATE idempotency_keys SET response_body = :body " +
            "WHERE client_id = :clientId AND scope = :scope AND idem_key = :key", nativeQuery = true)
    int saveResponse(@Param("clientId") Long clientId,
                     @Param("scope") String scope,
                     @Param("key") String key,
                     @Param("body") String body);

    @Modifying
    @Query(value = "DELETE FROM idempotency_keys WHERE created_at < :before", nativeQuery = true)
    int deleteOlderThan(@Param("before") LocalDateTime before);
}
