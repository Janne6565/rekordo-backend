package com.rekordo.model.core.admin;

/** The totals above the user list. Deleted records are not in any of them. */
public record AdminOverviewDto(long users, long copies, long wishes, long photos, long storageBytes) {}
