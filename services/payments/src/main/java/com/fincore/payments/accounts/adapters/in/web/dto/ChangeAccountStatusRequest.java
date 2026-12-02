package com.fincore.payments.accounts.adapters.in.web.dto;

import com.fincore.payments.wallets.domain.AccountStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ChangeAccountStatusRequest(
    @NotNull AccountStatus status,
    @NotBlank @Pattern(regexp = "^[A-Z0-9_]{1,64}$") String reasonCode) {}
