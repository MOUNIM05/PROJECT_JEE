package com.mounim.credit.repository;

import com.mounim.credit.entity.CreditRequest;
import com.mounim.credit.enums.CreditStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CreditRequestRepository extends JpaRepository<CreditRequest, Long> {
    Optional<CreditRequest> findByReference(String reference);

    Optional<CreditRequest> findByReferenceAndCustomerId(String reference, Long customerId);

    Optional<CreditRequest> findByRequestKey(String requestKey);

    @Query("""
            select c from CreditRequest c
            where (:status is null or c.status = :status)
              and (:start is null or c.submittedAt >= :start) and (:end is null or c.submittedAt < :end)
            """)
    Page<CreditRequest> search(@Param("status") CreditStatus status, @Param("start") Instant start,
                               @Param("end") Instant end, Pageable page);

    Page<CreditRequest> findAllByCustomerId(Long customerId, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CreditRequest c where c.reference = :reference")
    Optional<CreditRequest> findForDecision(@Param("reference") String reference);

    @Query("""
            select c.status as status, count(c) as total,
                   avg(timestampdiff(nanosecond, c.submittedAt, c.decidedAt)) as averageNanoseconds
            from CreditRequest c
            where (:start is null or c.submittedAt >= :start) and (:end is null or c.submittedAt < :end)
            group by c.status
            """)
    List<StatusMetrics> metrics(@Param("start") Instant start, @Param("end") Instant end);

    interface StatusMetrics {
        CreditStatus getStatus();
        long getTotal();
        Double getAverageNanoseconds();
    }
}
