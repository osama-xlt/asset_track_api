package com.ninedots.asset_track_api;

import com.jayway.jsonpath.JsonPath;
import com.ninedots.asset_track_api.model.Asset;
import com.ninedots.asset_track_api.model.AssetStatus;
import com.ninedots.asset_track_api.repository.AssetRepository;
import com.ninedots.asset_track_api.repository.AuditRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AssetTrackApiIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private AuditRepository auditRepository;

    @Autowired
    private AssetRepository assetRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private String loginAndGetAccessToken(String usernameOrEmail, String password) throws Exception {
        String payload = """
                {"username":"%s","password":"%s"}
                """.formatted(usernameOrEmail, password);

        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").isNumber())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn();

        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    @Test
    @Order(1)
    void authLoginRefreshAndTokenProtectionWorkCorrectly() throws Exception {
        // Invalid password returns 401
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"inspector1","password":"wrong-password"}
                                """))
                .andExpect(status().isUnauthorized());

        // Unauthenticated GET /assets returns 401
        mockMvc.perform(get("/assets"))
                .andExpect(status().isUnauthorized());

        // Login with email also works and returns refresh token
        MvcResult loginRes = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"inspector@assettrack.com","password":"password123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("inspector1"))
                .andReturn();

        String refreshToken = JsonPath.read(loginRes.getResponse().getContentAsString(), "$.refreshToken");

        // Refresh token cannot be used directly as an API access token
        mockMvc.perform(get("/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + refreshToken))
                .andExpect(status().isUnauthorized());

        // Refresh endpoint exchanges refreshToken for a valid new accessToken
        MvcResult refreshRes = mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(refreshToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        String refreshedAccessToken = JsonPath.read(refreshRes.getResponse().getContentAsString(), "$.accessToken");
        mockMvc.perform(get("/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + refreshedAccessToken))
                .andExpect(status().isOk());
    }

    @Test
    @Order(2)
    void getAssetsSupportsPaginationAndUpdatedSinceDeltaSync() throws Exception {
        String tokenInspector1 = loginAndGetAccessToken("inspector1", "password123");
        String tokenInspector2 = loginAndGetAccessToken("inspector2", "password123");

        // inspector1 sees only their 5 assigned assets (AST-1001..AST-1005)
        mockMvc.perform(get("/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenInspector1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.content", hasSize(5)))
                .andExpect(jsonPath("$.content[0].id").value("AST-1001"))
                .andExpect(jsonPath("$.content[0].serialTag").value("TAG-8841-WH1"))
                .andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.content[0].lastUpdatedAt").value("2026-11-20T08:15:00Z"))
                .andExpect(jsonPath("$.content[0].assignedToUserId").value("11111111-1111-1111-1111-111111111111"));

        // inspector2 sees only their 5 assigned assets (AST-1006..AST-1010)
        mockMvc.perform(get("/assets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenInspector2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.content[*].id", containsInAnyOrder("AST-1006", "AST-1007", "AST-1008", "AST-1009", "AST-1010")));

        // Pagination for inspector1: page=0, size=2 -> 2 items, hasNext=true, totalPages=3
        mockMvc.perform(get("/assets")
                        .param("page", "0")
                        .param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenInspector1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.hasNext").value(true));

        // Delta sync for inspector2: updatedSince=2026-11-26T13:10:00Z -> AST-1009, AST-1010
        mockMvc.perform(get("/assets")
                        .param("updatedSince", "2026-11-26T13:10:00Z")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenInspector2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[*].id", containsInAnyOrder("AST-1009", "AST-1010")));
    }

    @Test
    @Order(3)
    void postAuditsIsIdempotentStoresPhotoAndSupportsFilteredVerification() throws Exception {
        String tokenInspector1 = loginAndGetAccessToken("inspector1", "password123");
        String tokenInspector2 = loginAndGetAccessToken("inspector2", "password123");

        UUID auditId1 = UUID.randomUUID();
        byte[] photoBytes = "fake-jpeg-binary-payload-123".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile photoFile = new MockMultipartFile(
                "photo",
                "compressor_inspection.jpg",
                "image/jpeg",
                photoBytes
        );

        // 1. Initial submission -> 201 Created, idempotentReplay=false, updates AST-1001 status & lastUpdatedAt
        mockMvc.perform(multipart("/audits")
                        .file(photoFile)
                        .param("auditId", auditId1.toString())
                        .param("assetId", "AST-1001")
                        .param("conditionStatus", "MAINTENANCE")
                        .param("notes", "Pressure relief valve needs servicing.")
                        .param("gpsCoords", "37.7749,-122.4194")
                        .param("clientTimestamp", "2026-11-29T10:15:30Z")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenInspector1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.auditId").value(auditId1.toString()))
                .andExpect(jsonPath("$.assetId").value("AST-1001"))
                .andExpect(jsonPath("$.conditionStatus").value("MAINTENANCE"))
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andExpect(jsonPath("$.photoUrl").value("/audits/" + auditId1 + "/photo"));

        Asset updatedAsset1 = assetRepository.findById("AST-1001").orElseThrow();
        assertThat(updatedAsset1.getStatus()).isEqualTo(AssetStatus.MAINTENANCE);
        assertThat(updatedAsset1.getLastUpdatedAt()).isAfter(java.time.Instant.parse("2026-11-28T06:00:00Z"));
        java.time.Instant firstAuditUpdatedAt = updatedAsset1.getLastUpdatedAt();

        // 2. Sequential retry with the exact same auditId -> 200 OK, idempotentReplay=true, no duplicate record or asset re-mutation
        mockMvc.perform(multipart("/audits")
                        .file(photoFile)
                        .param("auditId", auditId1.toString())
                        .param("assetId", "AST-1001")
                        .param("conditionStatus", "RETIRED")
                        .param("notes", "Pressure relief valve needs servicing.")
                        .param("gpsCoords", "37.7749,-122.4194")
                        .param("clientTimestamp", "2026-11-29T10:15:30Z")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenInspector1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.auditId").value(auditId1.toString()))
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        Asset afterRetryAsset1 = assetRepository.findById("AST-1001").orElseThrow();
        assertThat(afterRetryAsset1.getStatus()).isEqualTo(AssetStatus.MAINTENANCE);
        assertThat(afterRetryAsset1.getLastUpdatedAt()).isEqualTo(firstAuditUpdatedAt);

        assertThat(auditRepository.findById(auditId1)).isPresent();

        // 3. Verify uploaded photo can be retrieved
        mockMvc.perform(get("/audits/" + auditId1 + "/photo")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenInspector1))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"))
                .andExpect(content().bytes(photoBytes));

        // 4. Submit a second audit from inspector2 on AST-1003 via concurrent race to verify parallel idempotency
        UUID auditId2 = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            tasks.add(() -> mockMvc.perform(multipart("/audits")
                            .file(new MockMultipartFile("photo", "chiller.png", "image/png", "png-data".getBytes(StandardCharsets.UTF_8)))
                            .param("auditId", auditId2.toString())
                            .param("assetId", "AST-1003")
                            .param("conditionStatus", "NEEDS_REPAIR")
                            .param("notes", "Coolant valve seepage observed.")
                            .param("gpsCoords", "37.7801,-122.4050")
                            .param("clientTimestamp", "2026-11-30T00:37:09.000")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenInspector2))
                    .andReturn()
                    .getResponse()
                    .getStatus());
        }
        List<Future<Integer>> statuses = pool.invokeAll(tasks);
        pool.shutdown();

        for (Future<Integer> futureStatus : statuses) {
            assertThat(futureStatus.get()).isIn(200, 201);
        }

        // 5. Verify GET /audits filtering by assetId and userId
        mockMvc.perform(get("/audits")
                        .param("assetId", "AST-1001")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenInspector1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].auditId").value(auditId1.toString()));

        mockMvc.perform(get("/audits")
                        .param("userId", "22222222-2222-2222-2222-222222222222")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenInspector2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].auditId").value(auditId2.toString()))
                .andExpect(jsonPath("$.content[0].assetId").value("AST-1003"));
    }
}
