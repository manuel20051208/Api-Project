package com.apiproject.repositories.admin;

import com.apiproject.entities.admin.ServiceCuponUsedByClients;
import jakarta.transaction.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** Contamos los usos de cupones de servicios por cliente para respetar el límite. */
@Repository
public interface ServiceCuponUsedByClientsRepository extends JpaRepository<ServiceCuponUsedByClients, Long> {

    /** Veces que un cupón de servicio fue usado en compras (todas). */
    @Query(value = "SELECT COUNT(*) FROM services_cupons_used_by_clients WHERE service_cupon_id = :cuponId", nativeQuery = true)
    long countByCuponId(@Param("cuponId") Long cuponId);

    /** Usos activos de un cliente; contar filas evita huecos al devolver contrataciones. */
    @Query(value = """
            SELECT COUNT(*) FROM services_cupons_used_by_clients
            WHERE service_cupon_id = :cuponId AND client_user = :clientId
            """, nativeQuery = true)
    long countByCuponIdAndClientId(@Param("cuponId") Long cuponId, @Param("clientId") Long clientId);

    @Query(value = "SELECT * FROM services_cupons_used_by_clients WHERE service_cupon_id = :cuponId AND hire_id = :hireId", nativeQuery = true)
    Optional<ServiceCuponUsedByClients> findByCuponIdAndHireId(@Param("cuponId") Long cuponId, @Param("hireId") Long hireId);

    /** Contador actual de usos de un cliente con un cupón de servicio de un admin. */
    @Query(value = """
            SELECT COUNT(*)
            FROM services_cupons_used_by_clients u
                     JOIN services_cupon sc ON sc.id = u.service_cupon_id
            WHERE u.service_cupon_id = :cuponId AND u.client_user = :clientId AND sc.user_id = :adminId
            """, nativeQuery = true)
    long usageCountByCuponAndClient(
            @Param("cuponId") Long cuponId,
            @Param("clientId") Long clientId,
            @Param("adminId") Long adminId);

    /** Borra los registros de uso de un cupón de servicio. */
    @Modifying
    @Transactional
    @Query(value = "DELETE FROM services_cupons_used_by_clients WHERE service_cupon_id = :cuponId", nativeQuery = true)
    void deleteByCuponId(@Param("cuponId") Long cuponId);
}
