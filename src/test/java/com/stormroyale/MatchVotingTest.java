package com.stormroyale;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MatchVotingTest {
    @Test
    void resolvesIndependentPollsByMajorityAmongEligiblePlayers() {
        MatchVoting voting = new MatchVoting();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        UUID noLongerQueued = UUID.randomUUID();

        voting.vote(first, MatchVoting.Poll.SHIELDS, true);
        voting.vote(second, MatchVoting.Poll.SHIELDS, true);
        voting.vote(third, MatchVoting.Poll.SHIELDS, false);
        voting.vote(noLongerQueued, MatchVoting.Poll.SHIELDS, false);
        voting.vote(first, MatchVoting.Poll.SHIELD_STUN, false);
        voting.vote(second, MatchVoting.Poll.SHIELD_STUN, true);
        voting.vote(third, MatchVoting.Poll.SHIELD_STUN, false);

        MatchVoting.Result result = voting.lock(List.of(first, second, third));

        assertTrue(result.shieldsEnabled());
        assertFalse(result.shieldStunEnabled());
        assertTrue(result.suppressShieldStun());
        assertEquals(new MatchVoting.Totals(2, 1),
                voting.totals(MatchVoting.Poll.SHIELDS, List.of(first, second, third)));
    }

    @Test
    void usesNoShieldsAndVanillaStunForTiesAndMissingVotes() {
        MatchVoting voting = new MatchVoting();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        voting.vote(first, MatchVoting.Poll.SHIELDS, true);
        voting.vote(second, MatchVoting.Poll.SHIELDS, false);
        voting.vote(first, MatchVoting.Poll.SHIELD_STUN, false);
        voting.vote(second, MatchVoting.Poll.SHIELD_STUN, true);

        MatchVoting.Result tied = voting.lock(List.of(first, second));
        assertFalse(tied.shieldsEnabled());
        assertTrue(tied.shieldStunEnabled());
        assertFalse(tied.suppressShieldStun());

        voting.reset();
        MatchVoting.Result noVotes = voting.lock(List.of(first, second));
        assertEquals(MatchVoting.Result.defaults(), noVotes);
    }

    @Test
    void votesCanChangeAndDisconnectedPlayersStopCounting() {
        MatchVoting voting = new MatchVoting();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        voting.vote(first, MatchVoting.Poll.SHIELDS, true);
        voting.vote(first, MatchVoting.Poll.SHIELDS, false);
        voting.vote(second, MatchVoting.Poll.SHIELDS, true);

        assertEquals(new MatchVoting.Totals(1, 1),
                voting.totals(MatchVoting.Poll.SHIELDS, List.of(first, second)));
        voting.remove(second);
        assertEquals(new MatchVoting.Totals(0, 1),
                voting.totals(MatchVoting.Poll.SHIELDS, List.of(first)));
    }

    @Test
    void earlyCompletionRequiresBothPollsFromEveryCurrentlyQueuedPlayer() {
        MatchVoting voting = new MatchVoting();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        voting.vote(first, MatchVoting.Poll.SHIELDS, true);
        voting.vote(first, MatchVoting.Poll.SHIELD_STUN, false);
        voting.vote(second, MatchVoting.Poll.SHIELDS, false);

        assertFalse(voting.allVoted(List.of(first, second)));
        assertFalse(voting.allVoted(List.of()));

        voting.vote(second, MatchVoting.Poll.SHIELD_STUN, true);
        assertTrue(voting.allVoted(List.of(first, second)));

        voting.retainQueued(List.of(first));
        assertTrue(voting.allVoted(List.of(first)));
    }

    @Test
    void lockRejectsFurtherChangesAndResetStartsANewRound() {
        MatchVoting voting = new MatchVoting();
        UUID player = UUID.randomUUID();
        voting.vote(player, MatchVoting.Poll.SHIELDS, true);
        MatchVoting.Result resolved = voting.lock(List.of(player));

        assertFalse(voting.vote(player, MatchVoting.Poll.SHIELDS, false));
        assertEquals(resolved, voting.lock(List.of()));

        voting.reset();
        assertFalse(voting.isLocked());
        assertNull(voting.voteOf(player, MatchVoting.Poll.SHIELDS));
        assertTrue(voting.vote(player, MatchVoting.Poll.SHIELDS, false));
    }
}
