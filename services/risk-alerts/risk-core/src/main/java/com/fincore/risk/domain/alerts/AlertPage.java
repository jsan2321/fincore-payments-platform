package com.fincore.risk.domain.alerts;

import java.util.List;

/** Cursor-paginated page of alerts. */
public record AlertPage(List<Alert> items, String nextCursor) {

  public AlertPage {
    items = items == null ? List.of() : List.copyOf(items);
  }
}
