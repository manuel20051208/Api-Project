package com.apiproject.repositories.client;

import com.apiproject.entities.client.UserClient;
import com.apiproject.repositories.projection.ClientHistoryProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Buscamos clientes por id o correo y traemos su historial de compras. */
@Repository
public interface ClientRepository extends JpaRepository<UserClient, Long> {
    Optional<UserClient> findById(Long id);
    Optional<UserClient> findByEmail(String email);

    boolean existsByEmail(String email);

    @Query(value = "SELECT * FROM clients WHERE email = :email", nativeQuery = true)
    Optional<UserClient> findLoginByEmail(@Param("email") String email);

    @Query(value = "SELECT * FROM clients WHERE LOWER(full_name) LIKE LOWER(CONCAT('%', :fullName, '%'))", nativeQuery = true)
    List<UserClient> findSummaryByFullNameContainingIgnoreCase(@Param("fullName") String fullName);

    @Query(value = "SELECT * FROM clients WHERE LOWER(email) LIKE LOWER(CONCAT('%', :email, '%'))", nativeQuery = true)
    List<UserClient> findSummaryByEmailContainingIgnoreCase(@Param("email") String email);

    @Query(value = "SELECT * FROM clients WHERE id = :id", nativeQuery = true)
    Optional<UserClient> findSummaryById(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update UserClient c set c.password = :password where c.id = :id")
    void updatePasswordById(@Param("id") Long id, @Param("password") String password);

    /** Abrio un enlace mandado a su correo (restablecer contrasena): el correo es suyo. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update UserClient c set c.emailVerified = true where c.id = :id")
    void markEmailVerified(@Param("id") Long id);

    // Traemos el historial por tramos para no cargar todas las compras de una vez.
    @Query(value = "SELECT * FROM view_of_client_history WHERE client_id = :clientId",nativeQuery = true)
    List<ClientHistoryProjection> showClientBuy(@Param("clientId") Long clientId);

    // Traemos el historial por tramos para no cargar todas las compras de una vez.
    @Query(value = "SELECT * FROM view_of_client_history WHERE client_id = :clientId",
            countQuery = "SELECT count(*) FROM view_of_client_history WHERE client_id = :clientId",
            nativeQuery = true)
    Page<ClientHistoryProjection> showClientBuyPaginated(@Param("clientId") Long clientId, Pageable pageable);

}
