package com.fincore.payments.shared.web;

import java.util.List;

/** Standard cursor-paginated response envelope (06-rest-api.md). */
public record CursorPage<T>(List<T> items, String nextCursor) {}
