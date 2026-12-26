package com.rekordo.services.admin;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AdminUserQueryTest {

    @Test
    void searchesForWhatWasTypedAndNotForAWildcard() {
        assertThat(AdminUserQuery.pattern("50%_a\\b")).isEqualTo("%50\\%\\_a\\\\b%");
    }

    @Test
    void readsAHandleWithItsAtSign() {
        assertThat(AdminUserQuery.pattern(" @anna ")).isEqualTo("%anna%");
    }

    @Test
    void treatsBlankAsNoSearch() {
        assertThat(AdminUserQuery.pattern(null)).isEmpty();
        assertThat(AdminUserQuery.pattern("  ")).isEmpty();
    }
}
