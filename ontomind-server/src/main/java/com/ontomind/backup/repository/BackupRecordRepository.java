package com.ontomind.backup.repository;

import com.ontomind.backup.model.BackupRecord;
import com.ontomind.backup.model.BackupRecord.BackupStatus;
import com.ontomind.backup.model.BackupRecord.BackupType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface BackupRecordRepository extends JpaRepository<BackupRecord, String> {

    Page<BackupRecord> findByOrderByStartTimeDesc(Pageable pageable);

    Page<BackupRecord> findByTypeOrderByStartTimeDesc(BackupType type, Pageable pageable);

    Page<BackupRecord> findByStatusOrderByStartTimeDesc(BackupStatus status, Pageable pageable);

    List<BackupRecord> findByStatusAndStartTimeBefore(BackupStatus status, LocalDateTime time);

    @Query("SELECT b FROM BackupRecord b WHERE b.startTime >= :start AND b.startTime <= :end ORDER BY b.startTime DESC")
    List<BackupRecord> findByStartTimeBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("SELECT SUM(b.fileSize) FROM BackupRecord b WHERE b.status = 'SUCCESS'")
    Long getTotalBackupSize();

    long countByStatus(BackupStatus status);
}