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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import megamek.common.Report;
import megamek.common.game.Game;
import megamek.common.units.Entity;
import org.junit.jupiter.api.Test;

class DiceRevealQueueControllerTest {

    @Test
    void parsesMultipleDamageLocationsAndReconstructsEachAttackBackward() {
        Entity target = mock(Entity.class);
        when(target.getId()).thenReturn(2);
        when(target.locations()).thenReturn(2);
        when(target.getLocationName(0)).thenReturn("Left Torso");
        when(target.getLocationName(1)).thenReturn("Right Arm");
        when(target.getLocationAbbr(0)).thenReturn("LT");
        when(target.getLocationAbbr(1)).thenReturn("RA");
        when(target.hasRearArmor(0)).thenReturn(false);
        when(target.hasRearArmor(1)).thenReturn(false);
        when(target.getArmor(0)).thenReturn(4);
        when(target.getArmor(1)).thenReturn(6);
        when(target.getArmor(0, true)).thenReturn(0);
        when(target.getArmor(1, true)).thenReturn(0);
        when(target.getInternal(0)).thenReturn(7);
        when(target.getInternal(1)).thenReturn(5);
        when(target.getOArmor(0)).thenReturn(10);
        when(target.getOArmor(1)).thenReturn(8);
        when(target.getOArmor(0, true)).thenReturn(0);
        when(target.getOArmor(1, true)).thenReturn(0);
        when(target.getOInternal(0)).thenReturn(10);
        when(target.getOInternal(1)).thenReturn(10);

        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();

        addWeaponAttack(reports, "Medium Laser", 2);
        reports.add(new Report(4135).add("LT", false));
        reports.add(damageReport(6065, 6, "LT"));
        reports.add(new Report(4135).add("RA", false));
        reports.add(damageReport(6065, 2, "RA"));

        addWeaponAttack(reports, "PPC", 2);
        reports.add(new Report(4135).add("LT", false));
        reports.add(damageReport(6070, 3, "LT"));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);

        assertEquals(2, steps.size());
        assertTrue(steps.getFirst().hitLocations().containsAll(List.of("Left Torso", "Right Arm")));
        assertTrue(steps.getFirst().damageSummary().contains("6 armor"));
        assertTrue(steps.getFirst().damageSummary().contains("2 armor"));

        DiceRevealStep.DamageLocationChange firstAttackTorso = steps.getFirst().damageChanges().getFirst();
        assertEquals(10, firstAttackTorso.armorBefore());
        assertEquals(4, firstAttackTorso.armorAfter());
        assertEquals(10, firstAttackTorso.internalBefore());
        assertEquals(10, firstAttackTorso.internalAfter());

        DiceRevealStep.DamageLocationChange secondAttackTorso = steps.getLast().damageChanges().getFirst();
        assertEquals(10, secondAttackTorso.internalBefore());
        assertEquals(7, secondAttackTorso.internalAfter());
    }

    private static void addWeaponAttack(List<Report> reports, String weapon, int targetId) {
        Report attack = new Report(3115);
        attack.add(weapon, false);
        attack.add("<a href='#entity:" + targetId + "'>Target</a>", false);
        attack.add("short range", false);
        reports.add(attack);

        Report targetNumber = new Report(3150);
        targetNumber.add("5", false);
        reports.add(targetNumber);

        Report dice = new Report(3155);
        dice.addDataWithTooltip("7", "rolls: 4, 3");
        reports.add(dice);
    }

    private static Report damageReport(int messageId, int damage, String location) {
        Report report = new Report(messageId);
        report.add("Target", false);
        report.add("Player", false);
        report.add(damage, false);
        report.add(location, false);
        return report;
    }
}
