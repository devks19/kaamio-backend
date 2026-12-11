package com.customer.main;

import com.customer.main.features.address.domain.enums.AddressType;
import com.customer.main.features.address.infrastructure.persistence.entity.CustomerAddressEntity;
import com.customer.main.features.address.infrastructure.persistence.repository.JpaCustomerAddressRepository;
import com.customer.main.features.customer.domain.enums.CustomerType;
import com.customer.main.shared.constants.SecurityConstants;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
class CustomerAddressIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JpaCustomerAddressRepository addressRepository;

    @Value("${app.auth.jwt.secret}")
    private String jwtSecret;

    @Value("${app.auth.jwt.issuer}")
    private String jwtIssuer;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void enforcesOwnershipCoordinateValidationDefaultPromotionAndCacheEviction() throws Exception {
        String adminToken = createToken(UUID.randomUUID(), List.of("ROLE_ADMIN"));
        UUID ownerAuthId = UUID.randomUUID();
        String ownerToken = createToken(ownerAuthId, List.of("ROLE_USER"));
        String outsiderToken = createToken(UUID.randomUUID(), List.of("ROLE_USER"));
        String unique = UUID.randomUUID().toString().substring(0, 8);

        UUID customerId = createCustomer(ownerToken, "addr-" + unique + "@kaamio.test", "Arjun Mehta");

        // Initially profileCompleted = false (no active address)
        mockMvc.perform(get("/api/v1/customers/" + customerId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profileCompleted").value(false));

        // Reject incomplete coordinate pair & out-of-range latitude
        mockMvc.perform(post("/api/v1/customers/" + customerId + "/addresses")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"label":"Incomplete","addressType":"HOME","line1":"12 MG Road","city":"Bengaluru","state":"KA","postalCode":"560001","countryCode":"IN","latitude":12.9716}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.metadata.errorCode").value("CUSTOMER_INVALID_COORDINATES"));

        // Add first address via /me/addresses -> auto becomes default and marks profileCompleted=true
        MvcResult firstRes = mockMvc.perform(post("/api/v1/customers/me/addresses")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"label":"Home","addressType":"HOME","line1":"101 Indiranagar","city":"Bengaluru","state":"KA","postalCode":"560038","countryCode":"IN","latitude":12.9784,"longitude":77.6408}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.defaultAddress").value(true))
                .andReturn();
        UUID addr1 = UUID.fromString(objectMapper.readTree(firstRes.getResponse().getContentAsString())
                .at("/data/addressId").asString());

        mockMvc.perform(get("/api/v1/customers/" + customerId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profileCompleted").value(true));

        // Outsider cannot read or modify owner's addresses
        mockMvc.perform(get("/api/v1/customers/" + customerId + "/addresses")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/customers/" + customerId + "/addresses/" + addr1)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isForbidden());

        // Add second WORK address explicitly marked default=true -> replaces addr1 as default
        MvcResult secondRes = mockMvc.perform(post("/api/v1/customers/" + customerId + "/addresses")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"label":"Office","addressType":"WORK","line1":"42 Cyber Hub","city":"Gurugram","state":"HR","postalCode":"122002","countryCode":"IN","latitude":28.4950,"longitude":77.0895,"defaultAddress":true}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.defaultAddress").value(true))
                .andReturn();
        UUID addr2 = UUID.fromString(objectMapper.readTree(secondRes.getResponse().getContentAsString())
                .at("/data/addressId").asString());

        assertThat(addressRepository.findById(addr1).orElseThrow().isDefaultAddress()).isFalse();

        // Populate address list cache then update addr2 -> cache evicted immediately
        mockMvc.perform(get("/api/v1/customers/me/addresses")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(put("/api/v1/customers/" + customerId + "/addresses/" + addr2)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"label":"HQ Office","addressType":"WORK","line1":"42 Cyber Hub","city":"Gurugram","state":"HR","postalCode":"122002","countryCode":"IN","latitude":28.4950,"longitude":77.0895,"defaultAddress":true,"active":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.label").value("HQ Office"));

        mockMvc.perform(get("/api/v1/customers/" + customerId + "/addresses")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                        .param("addressType", "WORK"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].label").value("HQ Office"));

        // Deleting default address (addr2) automatically promotes addr1 back to default!
        mockMvc.perform(delete("/api/v1/customers/" + customerId + "/addresses/" + addr2)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());

        assertThat(addressRepository.findById(addr1).orElseThrow().isDefaultAddress()).isTrue();

        // Geographic nearby search: Indiranagar (12.9784, 77.6408) finds addr1 from Bengaluru MG Road (12.9716, 77.5946 ~5 km)
        mockMvc.perform(get("/api/v1/customers/addresses/nearby")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .param("latitude", "12.9716")
                        .param("longitude", "77.5946")
                        .param("radiusKm", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.addressId=='%s')]".formatted(addr1)).isNotEmpty());

        // Far coordinate (Mumbai 19.0760, 72.8777) within 10km must NOT include Bengaluru addr1
        mockMvc.perform(get("/api/v1/customers/addresses/nearby")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + adminToken)
                        .param("latitude", "19.0760")
                        .param("longitude", "72.8777")
                        .param("radiusKm", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.addressId=='%s')]".formatted(addr1)).isEmpty());

        // Delete final active address -> customer profileCompleted returns to false
        mockMvc.perform(delete("/api/v1/customers/" + customerId + "/addresses/" + addr1)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/customers/" + customerId)
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profileCompleted").value(false));
    }

    @Test
    void preservesSingleDefaultAddressInvariantUnderConcurrentSwitching() throws Exception {
        UUID ownerAuthId = UUID.randomUUID();
        String ownerToken = createToken(ownerAuthId, List.of("ROLE_USER"));
        String unique = UUID.randomUUID().toString().substring(0, 8);
        UUID customerId = createCustomer(ownerToken, "conc-addr-" + unique + "@kaamio.test", "Concurrent Owner");

        List<UUID> addressIds = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            MvcResult res = mockMvc.perform(post("/api/v1/customers/" + customerId + "/addresses")
                            .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"label":"Addr %d","addressType":"%s","line1":"Street %d","city":"Pune","state":"MH","postalCode":"41100%d","countryCode":"IN"}
                                    """.formatted(i, AddressType.SERVICE_SITE, i, i)))
                    .andExpect(status().isCreated())
                    .andReturn();
            addressIds.add(UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString())
                    .at("/data/addressId").asString()));
        }

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch ready = new CountDownLatch(4);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        try {
            for (UUID targetAddr : addressIds) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(patch("/api/v1/customers/" + customerId + "/addresses/" + targetAddr + "/default")
                                    .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + ownerToken))
                            .andReturn().getResponse().getStatus();
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();

            for (Future<Integer> future : futures) {
                assertThat(future.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            }

            List<CustomerAddressEntity> finalAddresses = addressRepository.findFilteredAddresses(
                    customerId, false, false, AddressType.HOME, false, ""
            );
            long defaultCount = finalAddresses.stream().filter(CustomerAddressEntity::isDefaultAddress).count();
            assertThat(defaultCount).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
    }

    private UUID createCustomer(String token, String email, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/customers")
                        .header(SecurityConstants.HEADER_AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerType":"%s","fullName":"%s","email":"%s"}
                                """.formatted(CustomerType.INDIVIDUAL, name, email)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/customerId").asString());
    }

    private String createToken(UUID userId, List<String> roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .issuer(jwtIssuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .claim("iatMs", now.toEpochMilli())
                .claim("email", "owner@kaamio.test")
                .claim("roles", roles)
                .expirationTime(Date.from(now.plusSeconds(600)))
                .build();

        SignedJWT signed = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claimsSet);
        signed.sign(new MACSigner(jwtSecret.getBytes(StandardCharsets.UTF_8)));
        return signed.serialize();
    }
}
