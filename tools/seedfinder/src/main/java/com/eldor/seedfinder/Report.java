package com.eldor.seedfinder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.bukkit.Material;

/** Everything learned about one seed. */
final class Report {

    /** A structure near spawn that may hold iron. */
    static final class IronSite {
        final String set;
        final String variant;
        final StructureMath.Spot spot;
        final double distance;
        /** Iron found in the chests, in ninths of an ingot (a nugget is 1, an ingot 9, a block 81). */
        int ninths;
        int golems;
        int chests;
        /** Chests whose contents are not fixed by the seed. */
        int unseeded;
        boolean looted;
        final Map<Material, Integer> extras = new TreeMap<>();

        IronSite(String set, String variant, StructureMath.Spot spot, double distance) {
            this.set = set;
            this.variant = variant;
            this.spot = spot;
            this.distance = distance;
        }

        int iron(boolean countGolems) {
            return ninths / 9 + (countGolems ? golems * 3 : 0);
        }
    }

    record Lava(int x, int y, int z, int blocks, double distance) {
    }

    final long seed;
    int spawnX;
    int spawnY;
    int spawnZ;
    int portalX;
    int portalZ;
    final List<IronSite> iron = new ArrayList<>();
    StructureMath.Spot bastion;
    double bastionDistance;
    StructureMath.Spot fortress;
    double fortressDistance;
    boolean lavaLooked;
    Lava lava;
    StructureMath.Spot ruinedPortal;
    double ruinedPortalDistance;
    /** Why the search gave up on this seed, or null. */
    String rejected;

    Report(long seed) {
        this.seed = seed;
    }

    /** Iron within reach of spawn. */
    int iron(Criteria criteria) {
        int total = 0;
        for (IronSite site : iron) {
            if (site.distance <= criteria.ironMax()) {
                total += site.iron(criteria.countGolems());
            }
        }
        return total;
    }

    /** What keeps this seed from meeting the criteria; empty when it meets them all. */
    List<String> failures(Criteria criteria) {
        List<String> failures = new ArrayList<>();
        if (rejected != null) {
            failures.add(rejected);
            return failures;
        }
        int total = iron(criteria);
        if (total < criteria.minIron()) {
            failures.add("only " + total + " iron from structures within " + (int) criteria.ironMax()
                    + " blocks of spawn (needs " + criteria.minIron() + ")");
        }
        if (bastion == null) {
            failures.add("no bastion with a fortress near it");
        } else {
            if (bastionDistance > criteria.bastionMax()) {
                failures.add("the bastion is " + Math.round(bastionDistance) + " blocks from the portal exit (limit "
                        + (int) criteria.bastionMax() + ")");
            }
            if (fortressDistance > criteria.fortressMax()) {
                failures.add("the fortress is " + Math.round(fortressDistance) + " blocks from the bastion (limit "
                        + (int) criteria.fortressMax() + ")");
            }
        }
        if (criteria.lavaRequired() && lava == null) {
            failures.add("no surface lava pool within " + criteria.lavaRadius() + " blocks of spawn");
        }
        return failures;
    }

    /** Smaller is better: the distances the players have to cover. */
    double sortKey() {
        double nearestIron = iron.isEmpty() ? 1000 : iron.getFirst().distance;
        return nearestIron + bastionDistance + fortressDistance;
    }

    List<String> lines(Criteria criteria) {
        List<String> lines = new ArrayList<>();
        lines.add("seed " + seed);
        lines.add(row("spawn", "x " + spawnX + ", z " + spawnZ));
        if (iron.isEmpty()) {
            lines.add(row("iron", "no structure with iron found near spawn"));
        } else {
            lines.add(row("iron", iron(criteria) + " in total within " + (int) criteria.ironMax() + " blocks of spawn"));
            for (IronSite site : iron) {
                lines.add(row("", describe(site)));
            }
        }
        lines.add(row("nether portal", "one built at spawn comes out near x " + portalX + ", z " + portalZ));
        if (bastion != null) {
            lines.add(row("bastion", at(bastion) + " (" + Math.round(bastionDistance) + " blocks from the portal exit)"));
            lines.add(row("fortress", at(fortress) + " (" + Math.round(fortressDistance) + " blocks from the bastion)"));
        } else {
            lines.add(row("bastion", "none with a fortress near it"));
        }
        if (lava != null) {
            lines.add(row("lava pool", "x " + lava.x() + ", y " + lava.y() + ", z " + lava.z() + " ("
                    + Math.round(lava.distance()) + " blocks from spawn, " + lava.blocks() + " lava blocks)"));
        } else if (lavaLooked) {
            lines.add(row("lava pool", "none on the surface within " + criteria.lavaRadius() + " blocks of spawn"));
        }
        if (ruinedPortal != null) {
            lines.add(row("ruined portal", at(ruinedPortal) + " (" + Math.round(ruinedPortalDistance) + " blocks from spawn)"));
        }
        return lines;
    }

    private static String describe(IronSite site) {
        StringBuilder text = new StringBuilder(site.variant.replace('_', ' '))
                .append(" at ").append(at(site.spot))
                .append(", ").append(Math.round(site.distance)).append(" blocks from spawn");
        if (!site.looted) {
            return text.append(": not looked inside").toString();
        }
        text.append(": ").append(site.ninths / 9).append(" iron in ").append(site.chests)
                .append(site.chests == 1 ? " chest" : " chests");
        if (site.ninths % 9 != 0) {
            text.append(" plus ").append(site.ninths % 9).append(site.ninths % 9 == 1 ? " nugget" : " nuggets");
        }
        if (site.golems > 0) {
            text.append(", ").append(site.golems).append(site.golems == 1 ? " iron golem" : " iron golems");
        }
        if (site.unseeded > 0) {
            text.append(", ").append(site.unseeded).append(" chest(s) with contents that change every time");
        }
        if (!site.extras.isEmpty()) {
            StringBuilder extras = new StringBuilder();
            for (Map.Entry<Material, Integer> extra : site.extras.entrySet()) {
                extras.append(extras.isEmpty() ? "" : ", ");
                if (extra.getValue() > 1) {
                    extras.append(extra.getValue()).append(' ');
                }
                extras.append(extra.getKey().name().toLowerCase(Locale.ROOT).replace('_', ' '));
            }
            text.append("; also ").append(extras);
        }
        return text.toString();
    }

    private static String at(StructureMath.Spot spot) {
        return "x " + spot.blockX() + ", z " + spot.blockZ();
    }

    private static String row(String label, String value) {
        return String.format(Locale.ROOT, "  %-15s%s", label, value);
    }
}
