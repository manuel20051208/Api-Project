package com.apiproject.repositories.admin;


import com.apiproject.entities.client.UserClient;
import com.apiproject.repositories.projection.ClientSummaryProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

// quitamos el extends de JPA para aligerar la api y no cargar metodos del ORM (save(), delete() e.t.c...)
public interface ClientsSummaryViewRepository
        extends Repository<UserClient, Long> {

    // Leemos la vista para reutilizar el resumen de ventas sin reconstruirlo aquí.
    @Query(value = "SELECT * FROM clients_summary WHERE user_id = :userId",
            countQuery = "SELECT count(*) FROM clients_summary WHERE user_id = :userId",
            nativeQuery = true)
    Page<ClientSummaryProjection> findAllByAdmin(
            @Param("userId") Long userId,
            Pageable pageable
    );

    // Traemos solo los registros de este admin para no mezclar datos de otras tiendas.
    @Query(value = "SELECT * FROM clients_summary WHERE user_id = :userId AND full_name ILIKE :clientName",
            countQuery = "SELECT count(*) FROM clients_summary WHERE user_id = :userId AND full_name ILIKE :clientName",
            nativeQuery = true)
    Page<ClientSummaryProjection> findByAdminAndName(
            @Param("userId") Long userId,
            @Param("clientName") String clientName,
            Pageable pageable
    );

    // Traemos solo los registros de este admin para no mezclar datos de otras tiendas.
    @Query(value = "SELECT * FROM clients_summary WHERE user_id = :userId AND email ILIKE :clientEmail",
            countQuery = "SELECT count(*) FROM clients_summary WHERE user_id = :userId AND email ILIKE :clientEmail",
            nativeQuery = true)
    Page<ClientSummaryProjection> findByAdminAndEmail(
            @Param("userId") Long userId,
            @Param("clientEmail") String clientEmail,
            Pageable pageable
    );
}
