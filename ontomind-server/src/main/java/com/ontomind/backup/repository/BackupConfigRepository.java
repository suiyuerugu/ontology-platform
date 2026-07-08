package com.ontomind.backup.repository;

import com.ontomind.backup.model.BackupConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BackupConfigRepository extends JpaRepository<BackupConfig, String> {
    Optional<BackupConfig> findFirstByOrderByCreatedAtDesc();
}