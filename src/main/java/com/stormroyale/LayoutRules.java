package com.stormroyale;

final class LayoutRules {
    private LayoutRules() {}

    static boolean isValid(int[] slots, int expectedItems) {
        if (slots == null || expectedItems < 1 || slots.length != expectedItems || expectedItems > 36) return false;
        boolean[] used = new boolean[36];
        for (int slot : slots) {
            if (slot < 0 || slot >= used.length || used[slot]) return false;
            used[slot] = true;
        }
        return true;
    }
}
