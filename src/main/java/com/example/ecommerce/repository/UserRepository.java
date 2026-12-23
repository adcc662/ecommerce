package com.example.ecommerce.repository;

import com.example.ecommerce.models.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);

    /**
     * Locks the user's row until the transaction ends, so one customer's checkouts and cart changes run one at a time
     * and the unpaid-order cap cannot be bypassed with parallel requests.
     * NO KEY UPDATE still serialises them but, unlike FOR UPDATE, does not block inserts that
     * reference the user (addresses, orders) or other sessions' foreign-key checks.
     */
    @Query(value = "SELECT 1 FROM users WHERE id = :id FOR NO KEY UPDATE", nativeQuery = true)
    Integer lockById(@Param("id") Long id);
    boolean existsByEmail(String email);

    /** Atomic increment, so concurrent "log out everywhere" calls never lose an update. */
    @Modifying
    @Query("UPDATE User u SET u.tokenVersion = u.tokenVersion + 1 WHERE u.email = :email")
    int incrementTokenVersion(@Param("email") String email);

    /**
     * Sets the password and revokes every issued token in one atomic statement, so a concurrent
     * "log out everywhere" can never lose its increment. Returns 0 when the user is gone or inactive.
     */
    @Modifying
    @Query("UPDATE User u SET u.passwordHash = :passwordHash, u.tokenVersion = u.tokenVersion + 1 "
            + "WHERE u.id = :id AND u.isActive = true")
    int updatePasswordAndRevokeTokens(@Param("id") Long id, @Param("passwordHash") String passwordHash);

    /** Records the first proof of ownership; later proofs and inactive accounts change nothing. */
    @Modifying
    @Query("UPDATE User u SET u.emailVerifiedAt = :verifiedAt "
            + "WHERE u.id = :id AND u.emailVerifiedAt IS NULL AND u.isActive = true")
    int markEmailVerified(@Param("id") Long id, @Param("verifiedAt") Instant verifiedAt);

    /** Changes only the profile columns. Returns 0 when the user is gone. */
    @Modifying
    @Query("UPDATE User u SET u.firstName = :firstName, u.lastName = :lastName, u.phone = :phone "
            + "WHERE u.email = :email")
    int updateProfile(@Param("email") String email, @Param("firstName") String firstName,
                      @Param("lastName") String lastName, @Param("phone") String phone);
}
