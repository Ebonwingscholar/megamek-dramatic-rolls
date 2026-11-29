/*
 * Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
 *
 * This file is part of MegaMek.
 *
 * MegaMek is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License (GPL),
 * version 3 or (at your option) any later version.
 *
 * MegaMek is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty
 * of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 *
 * A copy of the GPL should have been included with this project;
 * if not, see <https://www.gnu.org/licenses/>.
 */

package megamek.client.ui.clientGUI;

import java.util.List;

/**
 * Client-side presentation data for one revealed combat event.
 */
public record DiceRevealStep(String attackerName,
                             int attackerUnitId,
                             String actionName,
                             int targetNumber,
                             int die1,
                             int die2,
                             boolean hit,
                             String targetName,
                             String clusterSummary,
                             int targetUnitId,
                             List<String> hitLocations,
                             String damageSummary,
                             List<DamageLocationChange> damageChanges,
                             List<LocationState> beforeAttack,
                             List<LocationState> afterAttack,
                             Kind kind,
                             String eventLabel,
                             String eventText) {
    public DiceRevealStep {
        hitLocations = List.copyOf(hitLocations);
        damageChanges = List.copyOf(damageChanges);
        beforeAttack = List.copyOf(beforeAttack);
        afterAttack = List.copyOf(afterAttack);
        clusterSummary = clusterSummary == null ? "" : clusterSummary;
        kind = kind == null ? Kind.ATTACK : kind;
        eventLabel = eventLabel == null ? "" : eventLabel;
        eventText = eventText == null ? "" : eventText;
    }

    public String combatHeadline() {
        if (kind == Kind.EVENT) {
            return eventText;
        }
        return attackerName + (hit ? " hits " : " misses ") + targetName + " with a " + actionName;
    }

    public String clusterResultLine() {
        return clusterSummary.isBlank() ? "" : "Cluster result: " + clusterSummary;
    }

    public boolean hasRoll() {
        return die1 > 0;
    }

    public boolean hasSecondDie() {
        return die2 > 0;
    }

    public enum Kind {
        ATTACK,
        EVENT
    }

    public enum EventType {
        PHYSICAL("[PHYSICAL]"),
        CRITICAL("[CRIT]"),
        PSR("[PSR]"),
        FALL("[FALL]"),
        PILOT("[PILOT]"),
        HEAT("[HEAT]"),
        DESTROYED("[DESTROYED]");

        private final String label;

        EventType(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record LocationState(int location, int armor, int rearArmor, int internal) {
    }

    public record DamageLocationChange(int location,
                                       String locationName,
                                       boolean rear,
                                       int armorDamage,
                                       int internalDamage,
                                       boolean critical,
                                       boolean destroyed,
                                       int armorBefore,
                                       int armorAfter,
                                       int internalBefore,
                                       int internalAfter) {
    }
}
