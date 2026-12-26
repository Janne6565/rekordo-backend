package com.rekordo.model.exception;

import org.springframework.http.HttpStatus;

import java.util.UUID;

/** Asked for by the admin panel, usually because the account was deleted in the meantime. */
public class AdminUserNotFoundException extends BaseException {

    public AdminUserNotFoundException(UUID id) {
        super(HttpStatus.NOT_FOUND, "No such account: " + id);
    }
}
