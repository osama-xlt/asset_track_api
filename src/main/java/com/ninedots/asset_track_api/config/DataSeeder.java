package com.ninedots.asset_track_api.config;

import com.ninedots.asset_track_api.model.Asset;
import com.ninedots.asset_track_api.model.AssetStatus;
import com.ninedots.asset_track_api.model.User;
import com.ninedots.asset_track_api.repository.AssetRepository;
import com.ninedots.asset_track_api.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class DataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final AssetRepository assetRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(String... args) {
        seedUsers();
        seedAssets();
    }

    private void seedUsers() {
        List<User> seedInspectors = List.of(
                User.builder()
                        .id(UUID.fromString("11111111-1111-1111-1111-111111111111"))
                        .username("inspector1")
                        .email("inspector@assettrack.com")
                        .passwordHash(passwordEncoder.encode("password123"))
                        .fullName("Alex Rivera")
                        .role("INSPECTOR")
                        .createdAt(Instant.parse("2026-11-01T00:00:00Z"))
                        .build(),
                User.builder()
                        .id(UUID.fromString("22222222-2222-2222-2222-222222222222"))
                        .username("inspector2")
                        .email("inspector2@assettrack.com")
                        .passwordHash(passwordEncoder.encode("password123"))
                        .fullName("Priya Nair")
                        .role("INSPECTOR")
                        .createdAt(Instant.parse("2026-11-01T00:00:00Z"))
                        .build()
        );

        int inserted = 0;
        for (User inspector : seedInspectors) {
            if (userRepository.findByUsernameIgnoreCase(inspector.getUsername()).isEmpty()
                    && !userRepository.existsById(inspector.getId())) {
                userRepository.save(inspector);
                inserted++;
            }
        }
        if (inserted > 0) {
            log.info("Seeded {} field inspector account(s)", inserted);
        }
    }

    private void seedAssets() {
        User inspector1 = userRepository.findByUsernameIgnoreCase("inspector1")
                .orElseThrow(() -> new IllegalStateException("Seed user inspector1 not found"));
        User inspector2 = userRepository.findByUsernameIgnoreCase("inspector2")
                .orElseThrow(() -> new IllegalStateException("Seed user inspector2 not found"));

        List<Asset> seedAssets = List.of(
                new Asset("AST-1001", "Industrial Air Compressor A1", "TAG-8841-WH1", AssetStatus.ACTIVE, Instant.parse("2026-11-20T08:15:00Z"), inspector1),
                new Asset("AST-1002", "Backup Diesel Generator 50kVA", "TAG-8842-WH1", AssetStatus.ACTIVE, Instant.parse("2026-11-21T10:30:00Z"), inspector1),
                new Asset("AST-1003", "Cold Storage Chiller Unit #3", "TAG-8843-WH2", AssetStatus.MAINTENANCE, Instant.parse("2026-11-22T14:05:00Z"), inspector1),
                new Asset("AST-1004", "Hydraulic Forklift — Bay 4", "TAG-8844-WH1", AssetStatus.ACTIVE, Instant.parse("2026-11-23T09:45:00Z"), inspector1),
                new Asset("AST-1005", "Main Electrical Switchgear Panel", "TAG-8845-SUB", AssetStatus.ACTIVE, Instant.parse("2026-11-24T11:20:00Z"), inspector1),
                new Asset("AST-1006", "Automated Conveyor Belt Motor B", "TAG-8846-WH2", AssetStatus.RETIRED, Instant.parse("2026-10-15T16:00:00Z"), inspector2),
                new Asset("AST-1007", "Fire Suppression Pump Station", "TAG-8847-SUB", AssetStatus.ACTIVE, Instant.parse("2026-11-25T07:50:00Z"), inspector2),
                new Asset("AST-1008", "Overhead Bridge Crane (5-Ton)", "TAG-8848-WH3", AssetStatus.MAINTENANCE, Instant.parse("2026-11-26T13:10:00Z"), inspector2),
                new Asset("AST-1009", "HVAC Rooftop Air Handler #2", "TAG-8849-RF1", AssetStatus.ACTIVE, Instant.parse("2026-11-27T15:40:00Z"), inspector2),
                new Asset("AST-1010", "Server Room Precision UPS Bank", "TAG-8850-DC1", AssetStatus.ACTIVE, Instant.parse("2026-11-28T06:00:00Z"), inspector2)
        );

        int inserted = 0;
        int assigned = 0;
        for (Asset seed : seedAssets) {
            Optional<Asset> existingOpt = assetRepository.findById(seed.getId());
            if (existingOpt.isEmpty()) {
                assetRepository.save(seed);
                inserted++;
            } else if (existingOpt.get().getAssignedToUser() == null) {
                Asset existing = existingOpt.get();
                existing.setAssignedToUser(seed.getAssignedToUser());
                assetRepository.save(existing);
                assigned++;
            }
        }
        if (inserted > 0 || assigned > 0) {
            log.info("Seeded {} new asset(s) and assigned {} existing unassigned asset(s)", inserted, assigned);
        }
    }
}
