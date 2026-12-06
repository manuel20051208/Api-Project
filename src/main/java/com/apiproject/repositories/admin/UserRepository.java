package com.apiproject.repositories.admin;

import com.apiproject.entities.admin.UserAdmin;
import jakarta.transaction.Transactional;
import org.jspecify.annotations.NonNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** Buscamos admins por id o correo y actualizamos sus credenciales al verificar la cuenta. */
@Repository
public interface UserRepository extends JpaRepository<UserAdmin, Long> {
    Optional<UserAdmin> findById(Long id);
    boolean existsByEmail(String email);

    /** true si otro admin (id distinto) ya usa ese email, sin distinguir mayusculas. */
    @Query(value = "SELECT EXISTS (SELECT 1 FROM users WHERE lower(email) = lower(:email) AND id <> :id)", nativeQuery = true)
    boolean existsByEmailAndIdNot(@Param("email") String email, @Param("id") Long id);
    Optional<UserAdmin> findByEmail(String email);
    Optional<UserAdmin> findProfileById(@Param("id") Long id);

    UserAdmin save (@NonNull UserAdmin userAdmin);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("UPDATE UserAdmin u SET u.password = :password WHERE u.id = :id")
    void updatePasswordById(@Param("id") Long id, @Param("password") String password);

    /** Abrio un enlace mandado a su correo (restablecer contrasena): el correo es suyo. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update UserAdmin c set c.emailVerified = true where c.id = :id")
    void markEmailVerified(@Param("id") Long id);
}
