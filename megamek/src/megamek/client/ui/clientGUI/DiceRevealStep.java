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
 * Client-side presentation data for one revealed attack roll.
 */
public record DiceRevealStep(String attackerName,
                             int attackerUnitId,
                             String actionName,
                             int targetNumber,
                             int die1,
                             int die2,
                             boolean hit,
                             int targetUnitId,
                             List<String> hitLocations,
                             String damageSummary,
                             List<DamageLocationChange> damageChanges) {
    public DiceRevealStep {
        hitLocations = List.copyOf(hitLocations);
        damageChanges = List.copyOf(damageChanges);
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
