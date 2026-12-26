package com.rekordo.model.core.admin;

import java.util.List;

/** One page of the user list. {@code total} counts every match, not this page. */
public record AdminUserPageDto(List<AdminUserRowDto> users, long total, int page, int size) {}
