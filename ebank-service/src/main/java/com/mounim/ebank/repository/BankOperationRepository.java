package com.mounim.ebank.repository;
import com.mounim.ebank.entity.BankOperation;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BankOperationRepository extends JpaRepository<BankOperation, Long> {
    Page<BankOperation> findByBankAccountIdOrderByOperationDateDescIdDesc(String id, Pageable pageable);
    void deleteByBankAccountId(String id);
}
