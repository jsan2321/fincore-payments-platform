package com.fincore.payments.transfers.adapters.in.web;

import com.fincore.payments.shared.domain.Money;
import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.shared.web.CursorPage;
import com.fincore.payments.shared.web.StrictStringDeserializer;
import com.fincore.payments.transfers.application.QueryTransfersUseCase;
import com.fincore.payments.transfers.application.TransferExecutionTxService.ExecutionOutcome;
import com.fincore.payments.transfers.application.TransferPostingService;
import com.fincore.payments.transfers.domain.Transfer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.annotation.JsonDeserialize;

@RestController
@RequestMapping("/v1/transfers")
@Tag(name = "Transfers", description = "Customer money transfers and audit queries")
@SecurityRequirement(name = "bearer-jwt")
public class TransferController {

  private final TransferPostingService postingService;
  private final QueryTransfersUseCase queryUseCase;

  public TransferController(
      TransferPostingService postingService, QueryTransfersUseCase queryUseCase) {
    this.postingService = postingService;
    this.queryUseCase = queryUseCase;
  }

  @PostMapping
  @PreAuthorize("hasRole('CUSTOMER')")
  @Operation(summary = "Create an atomic PEN transfer (requires Idempotency-Key)")
  public ResponseEntity<String> createTransfer(
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
      @Valid @RequestBody CreateTransferRequest request,
      Authentication authentication) {
    CallerPrincipal caller = CallerPrincipal.from(authentication);
    ExecutionOutcome outcome =
        postingService.createTransfer(
            caller,
            idempotencyKey,
            request.sourceAccountId(),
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

  @GetMapping
  @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
  @Operation(summary = "List transfers with optional account/date filters and cursor pagination")
  public CursorPage<TransferDetailResponse> listTransfers(
      @RequestParam(required = false) UUID accountId,
      @RequestParam(required = false) Instant from,
      @RequestParam(required = false) Instant to,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
      Authentication authentication) {
    CallerPrincipal caller = CallerPrincipal.from(authentication);
    CursorPage<Transfer> page = queryUseCase.list(caller, accountId, from, to, cursor, limit);
    return new CursorPage<>(
        page.items().stream().map(TransferDetailResponse::from).toList(), page.nextCursor());
  }

  @GetMapping("/{id}")
  @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
  @Operation(summary = "Get a transfer by ID")
  public TransferDetailResponse getTransfer(@PathVariable UUID id, Authentication authentication) {
    CallerPrincipal caller = CallerPrincipal.from(authentication);
    return TransferDetailResponse.from(queryUseCase.getById(caller, id));
  }

  public record CreateTransferRequest(
      @NotNull UUID sourceAccountId,
      @NotBlank @Pattern(regexp = "^FC\\d{10}$") String destinationAccountNumber,
      @NotBlank @JsonDeserialize(using = StrictStringDeserializer.class) String amount,
      @NotBlank String currency,
      @Size(max = 140) String reference) {}

  public record TransferDetailResponse(
      UUID transferId,
      String type,
      UUID sourceAccountId,
      UUID destinationAccountId,
      String amount,
      String currency,
      String status,
      String reference,
      String correlationId,
      Instant createdAt) {

    public static TransferDetailResponse from(Transfer t) {
      return new TransferDetailResponse(
          t.id(),
          t.type().name(),
          t.sourceAccountId(),
          t.destinationAccountId(),
          Money.format(t.amount()),
          t.currency().name(),
          t.status().name(),
          t.reference(),
          t.correlationId(),
          t.createdAt());
    }
  }
}
