package com.banking;

import com.banking.entity.Account;
import com.banking.enums.AccountStatus;
import com.banking.repository.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
@DisplayName("RBAC, Auth & REST Controller Integration Tests")
class ControllerIntegrationTest extends BaseIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AccountRepository accountRepository;
    @Autowired private BankTransactionRepository transactionRepository;
    @Autowired private FailedTransactionRepository failedTxnRepository;
    @Autowired private TransactionAuditRepository auditRepository;
    @Autowired private TestDataHelper testDataHelper;

    private Account acc1;

    @BeforeEach
    void setup() {
        auditRepository.deleteAll();
        failedTxnRepository.deleteAll();
        transactionRepository.deleteAll();
        accountRepository.deleteAll();

        acc1 = testDataHelper.createActiveAccount("UI-ACC-001", new BigDecimal("10000.00"));
        testDataHelper.createAccount("UI-ACC-002", new BigDecimal("5000.00"), AccountStatus.INACTIVE);
    }

    private String loginAndGetToken(String username, String password) throws Exception {
        String body = String.format("{\"username\":\"%s\",\"password\":\"%s\"}", username, password);
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode json = objectMapper.readTree(resp);
        return json.get("token").asText();
    }

    @Test
    @DisplayName("Unauthenticated requests to /api/** return 401 and bad login returns 401")
    void unauthenticatedRequests_return401() throws Exception {
        mockMvc.perform(get("/api/accounts"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ADMIN can access dashboard, all accounts, ledger, and process transactions")
    void adminRole_hasFullAccess() throws Exception {
        String adminToken = loginAndGetToken("admin", "admin123");

        mockMvc.perform(get("/api/dashboard/summary")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAccounts").value(2));

        mockMvc.perform(get("/api/accounts")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        String txBody = """
                {
                  "transactionId": "UI-TX-ADMIN-001",
                  "type": "DEPOSIT",
                  "destinationAccountId": "UI-ACC-001",
                  "amount": 1500.00,
                  "channel": "WEB_UI"
                }
                """;

        mockMvc.perform(post("/api/transactions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(txBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        mockMvc.perform(post("/api/transactions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(txBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("DUPLICATE_TRANSACTION"));

        // Admin can access all 5 SQL report endpoints
        mockMvc.perform(get("/api/reports/top-accounts")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].accountId").value("UI-ACC-001"));

        mockMvc.perform(get("/api/reports/failures-by-reason")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].errorCategory").value("DUPLICATE_TRANSACTION"));

        mockMvc.perform(get("/api/reports/daily-by-type")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].transactionType").value("DEPOSIT"));

        mockMvc.perform(get("/api/reports/accounts-above-n?minTransactions=0")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].accountId").value("UI-ACC-001"))
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/reports/customer-history?customerId=" + acc1.getCustomer().getCustomerId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].transactionId").value("UI-TX-ADMIN-001"))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    @DisplayName("CUSTOMER is scoped to own accounts and blocked from admin endpoints (403)")
    void customerRole_isScopedToOwnAccounts() throws Exception {
        String customerToken = loginAndGetToken(
                String.valueOf(acc1.getCustomer().getCustomerId()), "customer123");

        // Blocked from admin dashboard & ledger
        mockMvc.perform(get("/api/dashboard/summary")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/transactions/recent")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/reports/top-accounts")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        // Sees only own account
        mockMvc.perform(get("/api/accounts")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].accountId").value("UI-ACC-001"));

        // Blocked from viewing another customer's account
        mockMvc.perform(get("/api/accounts/UI-ACC-002")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        // Blocked from transacting on another customer's account
        mockMvc.perform(post("/api/transactions")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "transactionId": "UI-TX-CUST-FORBIDDEN",
                                  "type": "WITHDRAWAL",
                                  "sourceAccountId": "UI-ACC-002",
                                  "amount": 100.00,
                                  "channel": "WEB_UI"
                                }
                                """))
                .andExpect(status().isForbidden());

        // Allowed to deposit into own account
        mockMvc.perform(post("/api/transactions")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "transactionId": "UI-TX-CUST-OK",
                                  "type": "DEPOSIT",
                                  "destinationAccountId": "UI-ACC-001",
                                  "amount": 500.00,
                                  "channel": "WEB_UI"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
    }
}
