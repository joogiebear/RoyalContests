package com.mystipixel.royalcontests.storage;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RewardCommandsTest {

    @Test
    void missingRootsNamesEachUnknownCommandOnce() {
        List<String> commands = List.of("eco give %player% gold_medal 1", "/eco give %player% ticket 3",
                "ecoitems give %player% medal 1", "  ", "Broadcast %player% won");
        assertEquals(List.of("eco"),
                RewardService.missingRoots(commands, Set.of("ecoitems", "broadcast")::contains));
    }

    @Test
    void aRewardOfOnlyMessagesNeverCountsAsNothingGiven() {
        assertFalse(new RewardService.Outcome(0, 0, 0, List.of("hi")).nothingGiven());
        assertFalse(new RewardService.Outcome(3, 2, 2, List.of()).nothingGiven());
        assertTrue(new RewardService.Outcome(2, 2, 2, List.of()).nothingGiven());
    }

    @Test
    void aCommandThatThrewMayHaveGivenSomethingSoTheClaimStays() {
        assertFalse(new RewardService.Outcome(2, 2, 1, List.of()).nothingGiven());
    }
}
