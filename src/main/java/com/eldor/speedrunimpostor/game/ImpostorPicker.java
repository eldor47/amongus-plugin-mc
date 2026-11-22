package com.eldor.speedrunimpostor.game;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Chooses the impostors, and remembers who has had the role so that it goes round.
 *
 * <p>The pick is still by chance, but a player who has been the impostor more often than the
 * least-picked player in the match is less likely to be picked again: each extra turn multiplies
 * their chance by the "repeat weight". 1 is plain chance, 0 lets nobody have a second turn before
 * everyone has had a first (which players can then work out), and something in between keeps every
 * player possible in every match while evening the turns out.
 *
 * <p>The tally lasts until the server stops or an admin clears it. It has no Bukkit in it, so it
 * can be run on its own.
 */
public final class ImpostorPicker {

    /** One line of the tally. */
    public record Turns(String name, int count) {
    }

    /** Times each player really was the impostor. */
    private final Map<UUID, Integer> turns = new HashMap<>();
    /** Turns a player is treated as having had on top of that, from joining late (see catchUp). */
    private final Map<UUID, Integer> credit = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    /** Who played the last counted match. */
    private final Set<UUID> previous = new HashSet<>();
    private final Random random;
    private int matches;

    public ImpostorPicker() {
        this(new Random());
    }

    public ImpostorPicker(Random random) {
        this.random = random;
    }

    /**
     * Picks the impostors for a match.
     *
     * @param players      everyone in the match, id to name
     * @param forced       players an admin made impostor; they are taken as they are
     * @param wanted       how many impostors the match should have in all
     * @param repeatWeight 0 to 1, see the class description
     * @param count        false for a test match, which then leaves the tally alone
     */
    public List<UUID> choose(Map<UUID, String> players, Collection<UUID> forced, int wanted, double repeatWeight, boolean count) {
        if (count) {
            catchUp(players.keySet());
        }
        List<UUID> chosen = new ArrayList<>(forced);
        List<UUID> pool = new ArrayList<>(players.keySet());
        pool.removeAll(chosen);
        while (chosen.size() < wanted && !pool.isEmpty()) {
            int least = Integer.MAX_VALUE;
            for (UUID id : pool) {
                least = Math.min(least, standing(id));
            }
            double[] weights = new double[pool.size()];
            double total = 0;
            for (int i = 0; i < weights.length; i++) {
                // The least-picked always weigh 1, so there is always somebody to pick.
                weights[i] = Math.pow(repeatWeight, standing(pool.get(i)) - least);
                total += weights[i];
            }
            double roll = random.nextDouble() * total;
            int index = 0;
            while (index < weights.length - 1 && roll >= weights[index]) {
                roll -= weights[index];
                index++;
            }
            // A roll that lands on a player with no weight at all moves on to one who has some.
            while (weights[index] <= 0) {
                index = (index + 1) % weights.length;
            }
            chosen.add(pool.remove(index));
        }
        if (count) {
            for (UUID id : chosen) {
                turns.merge(id, 1, Integer::sum);
            }
            names.putAll(players);
            previous.clear();
            previous.addAll(players.keySet());
            matches++;
        }
        return chosen;
    }

    /**
     * A player who is new, or who sat the last match out, starts level with the least-picked of the
     * players who did play it. Otherwise somebody joining a group that has played for hours would
     * be the obvious next impostor.
     */
    private void catchUp(Set<UUID> players) {
        int level = Integer.MAX_VALUE;
        for (UUID id : players) {
            if (previous.contains(id)) {
                level = Math.min(level, standing(id));
            }
        }
        if (level == Integer.MAX_VALUE) {
            // Nobody here played the last match: go by whoever has played at all.
            for (UUID id : players) {
                if (names.containsKey(id)) {
                    level = Math.min(level, standing(id));
                }
            }
        }
        if (level == Integer.MAX_VALUE) {
            return;
        }
        for (UUID id : players) {
            int behind = level - standing(id);
            if (!previous.contains(id) && behind > 0) {
                credit.merge(id, behind, Integer::sum);
            }
        }
    }

    /** What a player's chance goes by: their real turns plus any credit. */
    private int standing(UUID id) {
        return turns.getOrDefault(id, 0) + credit.getOrDefault(id, 0);
    }

    /** How many matches have been counted. */
    public int matches() {
        return matches;
    }

    /** Turns as impostor for everyone who has played a counted match, most turns first. */
    public List<Turns> tally() {
        List<Turns> out = new ArrayList<>();
        names.forEach((id, name) -> out.add(new Turns(name, turns.getOrDefault(id, 0))));
        out.sort(Comparator.comparingInt(Turns::count).reversed().thenComparing(Turns::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /** Forgets everything, so everyone is equally likely again. */
    public void reset() {
        turns.clear();
        credit.clear();
        names.clear();
        previous.clear();
        matches = 0;
    }
}
