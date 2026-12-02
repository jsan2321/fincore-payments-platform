package com.fincore.payments.transfers.adapters.in.web.dto;

import com.fincore.payments.shared.web.StrictStringDeserializer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public record CreateTransferRequest(
    @NotNull UUID sourceAccountId,
    @NotBlank @Pattern(regexp = "^FC\\d{10}$") String destinationAccountNumber,
    @NotBlank @JsonDeserialize(using = StrictStringDeserializer.class) String amount,
    @NotBlank String currency,
    @Size(max = 140) String reference) {}
