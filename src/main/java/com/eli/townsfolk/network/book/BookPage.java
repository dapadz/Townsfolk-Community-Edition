package com.eli.townsfolk.network.book;

import java.util.UUID;

/** Tab IDs are the logical IDs of the ledger, independent of button order. */
public record BookPage(int tab, UUID person, long building, boolean paths) {
    public static final UUID NONE = new UUID(0, 0);
    public static final BookPage OVERVIEW = new BookPage(0, NONE, 0, false);

    /** Reserved for locally generated reports and explicit edits. Never accepted from the wire. */
    public static final BookPage ALL = new BookPage(-1, NONE, 0, true);

    public BookPage {
        if (tab != 1 && tab != 2) person = NONE;
        if (tab != 3) building = 0;
        if (person.equals(NONE) && tab != -1) paths = false;
    }

    public boolean valid() {
        return tab >= 0 && tab <= 10;
    }

    public boolean overview() {
        return tab < 1;
    }

    public boolean map() {
        return tab <= 3 || tab == 10;
    }

    public boolean hiring() {
        return overview() || tab == 3 || tab == 8;
    }

    public boolean stocks() {
        return tab == -1 || tab == 4 || tab == 10;
    }

    public boolean accounts() {
        return tab == -1 || tab == 5;
    }

    public boolean dates() {
        return overview() || tab == 6 || tab == 7;
    }

    public boolean cases() {
        return map() || tab == 9;
    }

    public boolean policies() {
        return tab == -1 || tab == 9 || tab == 10;
    }

    public boolean buildings() {
        return map() || dates() || tab == 4 || tab == 8;
    }

    public boolean people() {
        return map() || dates() || tab == 5 || tab == 8;
    }

    public boolean buildingDetails(long id) {
        return tab == -1 || tab == 3 && building == id;
    }

    public boolean profile(UUID id) {
        return tab == -1 || tab == 2 && person.equals(id);
    }

    public boolean route(UUID id) {
        return tab == -1 || paths && person.equals(id);
    }
}
