package com.mounim.ebank.repository;
import com.mounim.ebank.entity.BankOperation;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BankOperationRepository extends JpaRepository<BankOperation, Long> {
    java.util.Optional<BankOperation> findByRequestKey(String key);
    Page<BankOperation> findByBankAccountIdOrderByOperationDateDescIdDesc(String id, Pageable pageable);
    @org.springframework.data.jpa.repository.Query("""
            select o from BankOperation o join fetch o.bankAccount
            where o.bankAccount.customerId = :customerId and o.operationDate >= :start
            order by o.operationDate, o.id
            """)
    java.util.List<BankOperation> findSince(@org.springframework.data.repository.query.Param("customerId") Long customerId,
                                            @org.springframework.data.repository.query.Param("start") java.time.Instant start);
    void deleteByBankAccountId(String id);
}
