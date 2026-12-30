package com.stormroyale;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class MatchVoting {
    enum Poll { SHIELDS, SHIELD_STUN }

    record Totals(int yes, int no) {}

    record Result(boolean shieldsEnabled, boolean shieldStunEnabled) {
        static Result defaults() { return new Result(false, true); }
        boolean suppressShieldStun() { return shieldsEnabled && !shieldStunEnabled; }
    }

    private final Map<UUID, Boolean> shieldVotes = new HashMap<>();
    private final Map<UUID, Boolean> shieldStunVotes = new HashMap<>();
    private boolean locked;
    private Result lockedResult;

    boolean vote(UUID playerId, Poll poll, boolean yes) {
        if (locked) return false;
        votes(poll).put(playerId, yes);
        return true;
    }

    Boolean voteOf(UUID playerId, Poll poll) {
        return votes(poll).get(playerId);
    }

    Totals totals(Poll poll, Collection<UUID> eligiblePlayers) {
        Set<UUID> eligible = new HashSet<>(eligiblePlayers);
        int yes = 0;
        int no = 0;
        for (Map.Entry<UUID, Boolean> vote : votes(poll).entrySet()) {
            if (!eligible.contains(vote.getKey())) continue;
            if (vote.getValue()) yes++;
            else no++;
        }
        return new Totals(yes, no);
    }

    boolean allVoted(Collection<UUID> eligiblePlayers) {
        if (eligiblePlayers.isEmpty()) return false;
        for (UUID playerId : eligiblePlayers) {
            if (!shieldVotes.containsKey(playerId) || !shieldStunVotes.containsKey(playerId)) return false;
        }
        return true;
    }

    Result lock(Collection<UUID> eligiblePlayers) {
        if (locked) return lockedResult;
        Totals shields = totals(Poll.SHIELDS, eligiblePlayers);
        Totals shieldStun = totals(Poll.SHIELD_STUN, eligiblePlayers);
        lockedResult = new Result(majority(shields, false), majority(shieldStun, true));
        locked = true;
        return lockedResult;
    }

    void remove(UUID playerId) {
        if (locked) return;
        shieldVotes.remove(playerId);
        shieldStunVotes.remove(playerId);
    }

    void retainQueued(Collection<UUID> queuedPlayers) {
        if (locked) return;
        Set<UUID> queued = new HashSet<>(queuedPlayers);
        shieldVotes.keySet().retainAll(queued);
        shieldStunVotes.keySet().retainAll(queued);
    }

    boolean isLocked() { return locked; }

    void reset() {
        shieldVotes.clear();
        shieldStunVotes.clear();
        locked = false;
        lockedResult = null;
    }

    private Map<UUID, Boolean> votes(Poll poll) {
        return poll == Poll.SHIELDS ? shieldVotes : shieldStunVotes;
    }

    private boolean majority(Totals totals, boolean tieDefault) {
        if (totals.yes() > totals.no()) return true;
        if (totals.no() > totals.yes()) return false;
        return tieDefault;
    }
}
