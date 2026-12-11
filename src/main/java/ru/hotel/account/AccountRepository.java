package ru.hotel.account;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Поиск учетных записей по email и роли. */
interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByEmailIgnoreCase(String email);

    Optional<Account> findByLoginNameIgnoreCase(String loginName);

    List<Account> findAllByOrderByIdAsc();

    List<Account> findByEnabledTrueAndRole_CodeOrderByFullNameAsc(String code);

    long countByEnabledTrueAndRole_Code(String code);
}
