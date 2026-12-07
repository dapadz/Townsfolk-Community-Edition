package com.eli.townsfolk.client.screen.book;

/** Exercise the same selection and scroll state that the live book uses. */
public final class EveningPreview {
    private EveningPreview() {}

    public static void tavern(VillageOverviewScreen screen, boolean settings) {
        screen.selectBuilding(8L);
        screen.residents.reveal = true;
        if (settings) screen.setScroll("bookPlace8", 187);
    }
}
