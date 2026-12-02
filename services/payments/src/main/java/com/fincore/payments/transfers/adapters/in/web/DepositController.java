package com.fincore.payments.transfers.adapters.in.web;

import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.shared.web.StrictStringDeserializer;
import com.fincore.payments.transfers.application.TransferExecutionTxService.ExecutionOutcome;
import com.fincore.payments.transfers.application.TransferPostingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.annotation.JsonDeserialize;

@RestController
@RequestMapping("/v1/deposits")
@Tag(name = "Deposits", description = "Admin simulated account funding from TREASURY")
@SecurityRequirement(name = "bearer-jwt")
public class DepositController {

  private final TransferPostingService postingService;

  public DepositController(TransferPostingService postingService) {
    this.postingService = postingService;
  }

  @PostMapping
  @PreAuthorize("hasRole('ADMIN')")
  @Operation(summary = "Credit a customer account from TREASURY (requires Idempotency-Key)")
  public ResponseEntity<String> createDeposit(
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
      @Valid @RequestBody CreateDepositRequest request,
      Authentication authentication) {
    CallerPrincipal caller = CallerPrincipal.from(authentication);
    ExecutionOutcome outcome =
        postingService.createDeposit(
            caller,
            idempotencyKey,
            request.destinationAccountNumber(),
            request.amount(),
            request.currency(),
            request.reference());

    ResponseEntity.BodyBuilder builder =
        ResponseEntity.status(outcome.status()).contentType(MediaType.APPLICATION_JSON);
    if (outcome.replayed()) {
      builder.header("Idempotency-Replayed", "true");
    }
    return builder.body(outcome.bodyJson());
  }

  public record CreateDepositRequest(
      @NotBlank @Pattern(regexp = "^FC\\d{10}$") String destinationAccountNumber,
      @NotBlank @JsonDeserialize(using = StrictStringDeserializer.class) String amount,
      @NotBlank String currency,
      @Size(max = 140) String reference) {}
}
