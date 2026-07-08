package com.ontomind.backup.repository;

import com.ontomind.backup.model.RestoreRecord;
import com.ontomind.backup.model.RestoreRecord.RestoreStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface RestoreRecordRepository extends JpaRepository<RestoreRecord, String> {

    Page<RestoreRecord> findByOrderByStartTimeDesc(Pageable pageable);

    Page<RestoreRecord> findBySourceOrderByStartTimeDesc(RestoreRecord.RestoreSource source, Pageable pageable);

    Page<RestoreRecord> findByStatusOrderByStartTimeDesc(RestoreStatus status, Pageable pageable);

    List<RestoreRecord> findByStatusAndStartTimeBefore(RestoreStatus status, LocalDateTime time);

    @Query("SELECT r FROM RestoreRecord r WHERE r.startTime >= :start AND r.startTime <= :end ORDER BY r.startTime DESC")
    List<RestoreRecord> findByStartTimeBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    long countByStatus(RestoreStatus status);
}
