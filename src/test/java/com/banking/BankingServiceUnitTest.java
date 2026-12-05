package com.banking;

import com.banking.dto.TransactionRequest;
import com.banking.dto.TransactionResult;
import com.banking.enums.TransactionStatus;
import com.banking.enums.TransactionType;
import com.banking.exception.DuplicateTransactionException;
import com.banking.exception.InvalidTransactionException;
import com.banking.service.AuditService;
import com.banking.service.BankingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("BankingService — Mockito Unit Tests")
class BankingServiceUnitTest {

    //@Mock private DataSource dataSource;
    @Mock private JdbcTemplate jdbcTemplate;
    @Mock private AuditService auditService;
    @Mock private TransactionTemplate transactionTemplate;

    @InjectMocks private BankingService bankingService;

    @Test
    @DisplayName("Blank transactionId fails validation without touching DB and records failure")
    void blankTransactionId_recordsFailureWithoutDbCall() {
        TransactionRequest request = new TransactionRequest(
                "  ", TransactionType.DEPOSIT, null, "ACC-001", new BigDecimal("100.00"), "TEST");

        assertThatThrownBy(() -> bankingService.processTransaction(request))
                .isInstanceOf(InvalidTransactionException.class);

        verifyNoInteractions(transactionTemplate, jdbcTemplate);
        verify(auditService).recordFailure(eq(request), any(InvalidTransactionException.class), anyLong());
    }

    @Test
    @DisplayName("Non-positive amount fails validation without touching DB and records failure")
    void nonPositiveAmount_recordsFailureWithoutDbCall() {
        TransactionRequest request = new TransactionRequest(
                "TX-NEG-1", TransactionType.WITHDRAWAL, "ACC-001", null, BigDecimal.ZERO, "TEST");

        assertThatThrownBy(() -> bankingService.processTransaction(request))
                .isInstanceOf(InvalidTransactionException.class);

        verifyNoInteractions(transactionTemplate, jdbcTemplate);
        verify(auditService).recordFailure(eq(request), any(InvalidTransactionException.class), anyLong());
    }

    @Test
    @DisplayName("Missing destination on DEPOSIT fails validation without touching DB")
    void depositWithoutDestination_recordsFailureWithoutDbCall() {
        TransactionRequest request = new TransactionRequest(
                "TX-DEP-1", TransactionType.DEPOSIT, null, " ", new BigDecimal("500.00"), "TEST");

        assertThatThrownBy(() -> bankingService.processTransaction(request))
                .isInstanceOf(InvalidTransactionException.class);

        verifyNoInteractions(transactionTemplate, jdbcTemplate);
        verify(auditService).recordFailure(eq(request), any(InvalidTransactionException.class), anyLong());
    }

    @Test
    @DisplayName("DuplicateKeyException from TransactionTemplate maps to DuplicateTransactionException and records failure")
    void duplicateKeyException_mapsToDuplicateTransactionException() {
        TransactionRequest request = new TransactionRequest(
                "TX-DUP-1", TransactionType.DEPOSIT, null, "ACC-001", new BigDecimal("250.00"), "TEST");

        when(transactionTemplate.execute(any()))
                .thenThrow(new DuplicateKeyException("bank_transaction_pkey"));

        assertThatThrownBy(() -> bankingService.processTransaction(request))
                .isInstanceOf(DuplicateTransactionException.class)
                .hasMessageContaining("TX-DUP-1");

        verify(auditService).recordFailure(eq(request), any(DuplicateTransactionException.class), anyLong());
    }

    @Test
    @DisplayName("Successful TransactionTemplate execution returns SUCCESS result without recording failure")
    @SuppressWarnings("unchecked")
    void successfulExecution_returnsSuccessResult() {
        TransactionRequest request = new TransactionRequest(
                "TX-OK-1", TransactionType.DEPOSIT, null, "ACC-001", new BigDecimal("250.00"), "TEST");
        TransactionResult expected = new TransactionResult(
                "TX-OK-1", TransactionStatus.SUCCESS, "Transaction processed", 1L);

        when(transactionTemplate.execute(any(TransactionCallback.class))).thenReturn(expected);

        TransactionResult actual = bankingService.processTransaction(request);

        assertThat(actual).isEqualTo(expected);
        verifyNoInteractions(auditService);
    }
}
