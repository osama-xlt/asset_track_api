package com.ninedots.asset_track_api.repository;

import com.ninedots.asset_track_api.model.Audit;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface AuditRepository extends JpaRepository<Audit, UUID>, JpaSpecificationExecutor<Audit> {

    @EntityGraph(attributePaths = {"asset", "inspector"})
    Optional<Audit> findWithDetailsByAuditId(UUID auditId);

    @Override
    @NullMarked
    @EntityGraph(attributePaths = {"asset", "inspector"})
    Page<Audit> findAll(@Nullable Specification<Audit> spec, Pageable pageable);
}
