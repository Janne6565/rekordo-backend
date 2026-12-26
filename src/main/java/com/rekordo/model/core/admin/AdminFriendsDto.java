package com.rekordo.model.core.admin;

import java.time.Instant;
import java.util.List;

/** Friends, and the requests nobody has answered yet, seen from one account. */
public record AdminFriendsDto(List<Entry> friends, List<Entry> incoming, List<Entry> outgoing) {

    /** @param since when they became friends, or when an open request was sent */
    public record Entry(AdminPersonDto person, Instant since) {}
}
