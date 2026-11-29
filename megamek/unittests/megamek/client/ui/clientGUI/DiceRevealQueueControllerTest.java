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
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    @Test
    void preservesClusterDamageOrderAndUsesReportedArmorRemaining() {
        Entity target = mock(Entity.class);
        when(target.getId()).thenReturn(2);
        when(target.locations()).thenReturn(2);
        when(target.getLocationName(0)).thenReturn("Center Torso");
        when(target.getLocationName(1)).thenReturn("Right Arm");
        when(target.getLocationAbbr(0)).thenReturn("CT");
        when(target.getLocationAbbr(1)).thenReturn("RA");
        when(target.hasRearArmor(0)).thenReturn(false);
        when(target.hasRearArmor(1)).thenReturn(false);
        when(target.getArmor(0)).thenReturn(13);
        when(target.getArmor(1)).thenReturn(5);
        when(target.getInternal(0)).thenReturn(10);
        when(target.getInternal(1)).thenReturn(10);
        when(target.getOArmor(0)).thenReturn(18);
        when(target.getOArmor(1)).thenReturn(12);
        when(target.getOInternal(0)).thenReturn(10);
        when(target.getOInternal(1)).thenReturn(10);

        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "LRM 20", 2);

        reports.add(damageReport(6065, 5, "RA"));
        reports.add(armorRemainingReport(7));
        reports.add(damageReport(6065, 5, "CT"));
        reports.add(armorRemainingReport(13));
        reports.add(new Report(6180));
        reports.add(damageReport(6065, 2, "RA"));
        reports.add(armorRemainingReport(5));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);
        assertEquals(2, steps.size());
        assertEquals(DiceRevealStep.EventType.CRITICAL.label(), steps.getLast().eventLabel());
        List<DiceRevealStep.DamageLocationChange> changes = steps.getFirst().damageChanges();
        assertEquals(3, changes.size());
        assertEquals(List.of("Right Arm", "Center Torso", "Right Arm"),
              changes.stream().map(DiceRevealStep.DamageLocationChange::locationName).toList());

        DiceRevealStep.DamageLocationChange firstCluster = changes.get(0);
        assertEquals(5, firstCluster.armorDamage());
        assertEquals(12, firstCluster.armorBefore());
        assertEquals(7, firstCluster.armorAfter());
        DiceRevealStep.DamageLocationChange secondCluster = changes.get(1);
        assertEquals(5, secondCluster.armorDamage());
        assertEquals(18, secondCluster.armorBefore());
        assertEquals(13, secondCluster.armorAfter());
        assertTrue(secondCluster.critical());
        DiceRevealStep.DamageLocationChange thirdCluster = changes.get(2);
        assertEquals(2, thirdCluster.armorDamage());
        assertEquals(7, thirdCluster.armorBefore());
        assertEquals(5, thirdCluster.armorAfter());
    }

    @Test
    void includesCombatHeadlineClusterResultAndSequentialDamageSnapshots() {
        Entity attacker = mock(Entity.class);
        when(attacker.getId()).thenReturn(1);
        when(attacker.getDisplayName()).thenReturn("Archer ARC-2W");
        Entity target = mock(Entity.class);
        when(target.getId()).thenReturn(2);
        when(target.getDisplayName()).thenReturn("Centurion CN9-K #2");
        when(target.getShortName()).thenReturn("Centurion CN9-K #2");
        when(target.locations()).thenReturn(1);
        when(target.getLocationName(0)).thenReturn("Right Arm");
        when(target.getLocationAbbr(0)).thenReturn("RA");
        when(target.hasRearArmor(0)).thenReturn(false);
        when(target.getArmor(0)).thenReturn(5);
        when(target.getArmor(0, true)).thenReturn(0);
        when(target.getInternal(0)).thenReturn(10);
        when(target.getOArmor(0)).thenReturn(12);
        when(target.getOArmor(0, true)).thenReturn(0);
        when(target.getOInternal(0)).thenReturn(10);

        Game game = mock(Game.class);
        when(game.getEntity(1)).thenReturn(attacker);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        reports.add(reportWithText(3100, "<a href='#entity:1'>Archer</a>"));

        addWeaponAttack(reports, "LRM 20", 2);
        reports.add(reportWithText(3325, ": 12 missile(s) hit. Cluster roll (2d6): 8"));
        reports.add(damageReport(6065, 5, "RA"));
        reports.add(armorRemainingReport(7));

        addWeaponAttack(reports, "PPC", 2);
        reports.add(damageReport(6065, 2, "RA"));
        reports.add(armorRemainingReport(5));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);
        assertEquals(2, steps.size());
        assertEquals("Archer ARC-2W hits Centurion CN9-K #2 with a LRM 20",
              steps.getFirst().combatHeadline());
        assertEquals("Cluster result: 12 missile(s) hit (roll 8)", steps.getFirst().clusterResultLine());
        assertEquals("", steps.getLast().clusterResultLine());

        assertEquals(12, steps.getFirst().beforeAttack().getFirst().armor());
        assertEquals(7, steps.getFirst().afterAttack().getFirst().armor());
        assertEquals(7, steps.getLast().beforeAttack().getFirst().armor());
        assertEquals(5, steps.getLast().afterAttack().getFirst().armor());
    }

    @Test
    void doesNotMarkNonFatalHitDestroyedFromLaterSectionDestroyedReport() {
        Entity target = mock(Entity.class);
        when(target.getId()).thenReturn(2);
        when(target.getDisplayName()).thenReturn("Centurion");
        when(target.locations()).thenReturn(1);
        when(target.getLocationName(0)).thenReturn("Center Torso");
        when(target.getLocationAbbr(0)).thenReturn("CT");
        when(target.hasRearArmor(0)).thenReturn(false);
        when(target.getArmor(0)).thenReturn(20);
        when(target.getInternal(0)).thenReturn(10);
        when(target.getOArmor(0)).thenReturn(30);
        when(target.getOInternal(0)).thenReturn(10);

        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Medium Laser", 2);
        reports.add(damageReport(6065, 2, "CT"));
        reports.add(armorRemainingReport(20));
        reports.add(new Report(6115));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);
        DiceRevealStep.DamageLocationChange change = steps.getFirst().damageChanges().getFirst();

        assertEquals(20, change.armorAfter());
        assertEquals(10, change.internalAfter());
        assertFalse(change.destroyed());
        assertFalse(steps.getFirst().damageSummary().contains("destroyed"));
    }

    @Test
    void revealsPhysicalAttacksAndKeepsFollowingCriticalsAndSelfDamageInOrder() {
        Entity attacker = mock(Entity.class);
        when(attacker.getId()).thenReturn(1);
        when(attacker.getDisplayName()).thenReturn("Brawler");
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 8, 8);
        Game game = mock(Game.class);
        when(game.getEntity(1)).thenReturn(attacker);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();

        reports.add(reportWithText(4005, "Physical attacks for <a href='#entity:1'>Brawler</a>"));
        reports.add(reportWithText(4010, "Punch (right) at <a href='#entity:2'>Target</a>"));
        reports.add(reportWithText(4025, "; needs 5, rolls <span title='rolls: 4, 3'>7</span> :"));
        reports.add(reportWithText(4040, "<span class='success'>hits</span>."));
        reports.add(reportWithText(4095, "Brawler punches itself in the right arm"));
        reports.add(reportWithText(6180, "<span class='warning'>CRITICAL HIT</span>"));
        reports.add(reportWithText(6225, "<span class='warning'>CRITICAL HIT on Engine</span>"));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);

        assertEquals(3, steps.size());
        assertEquals(DiceRevealStep.Kind.ATTACK, steps.get(0).kind());
        assertEquals("Punch (right)", steps.get(0).actionName());
        assertTrue(steps.get(0).hit());
        assertEquals(DiceRevealStep.EventType.PHYSICAL.label(), steps.get(1).eventLabel());
        assertFalse(steps.get(1).hasRoll());
        assertTrue(steps.get(1).eventText().contains("punches itself"));
        assertEquals(DiceRevealStep.EventType.CRITICAL.label(), steps.get(2).eventLabel());
        assertTrue(steps.get(2).eventText().contains("Engine"));
    }

    @Test
    void revealsCriticalHitWithLocationAndSystemAfterWeaponDamage() {
        Entity attacker = mock(Entity.class);
        when(attacker.getId()).thenReturn(1);
        when(attacker.getDisplayName()).thenReturn("Archer");
        Entity target = mockTarget(2, "Centurion", "Center Torso", "CT", 8, 10);
        Game game = mock(Game.class);
        when(game.getEntity(1)).thenReturn(attacker);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();

        addWeaponAttack(reports, "PPC", 2);
        reports.add(reportWithText(6065,
              "Centurion takes 2 damage to Center Torso; a through-armor critical (TAC) is scored."));
        reports.add(reportWithText(6305, "<span class='warning'>Critical hit on Center Torso</span>"));
        reports.add(reportWithText(6225, "<span class='warning'>CRITICAL HIT on Engine</span>"));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);

        assertEquals(2, steps.size());
        assertEquals(DiceRevealStep.Kind.ATTACK, steps.getFirst().kind());
        assertEquals(DiceRevealStep.EventType.CRITICAL.label(), steps.get(1).eventLabel());
        assertTrue(steps.get(1).eventText().contains("TAC"));
        assertTrue(steps.get(1).eventText().contains("Center Torso"));
        assertTrue(steps.get(1).eventText().contains("Engine"));
    }

    @Test
    void groupsPilotingRollAndKnockdownDamageAsFollowingEvents() {
        Entity attacker = mock(Entity.class);
        when(attacker.getId()).thenReturn(1);
        when(attacker.getDisplayName()).thenReturn("Brawler");
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 8, 8);
        Game game = mock(Game.class);
        when(game.getEntity(1)).thenReturn(attacker);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();

        addWeaponAttack(reports, "Hatchet", 2);
        reports.add(reportWithText(2180, "Target must make a piloting skill check (hit by physical attack)."));
        reports.add(reportWithText(2185, "Needs 5 [piloting check], rolls <span title='rolls: 2, 2'>4</span> : falls."));
        reports.add(reportWithText(2310, "Target falls on its side, suffering 8 damage."));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);

        assertEquals(3, steps.size());
        assertEquals(DiceRevealStep.Kind.ATTACK, steps.getFirst().kind());
        assertEquals(DiceRevealStep.EventType.PSR.label(), steps.get(1).eventLabel());
        assertTrue(steps.get(1).hasRoll());
        assertEquals(2, steps.get(1).die1());
        assertEquals(2, steps.get(1).die2());
        assertTrue(steps.get(1).eventText().contains("falls"));
        assertEquals(DiceRevealStep.EventType.FALL.label(), steps.get(2).eventLabel());
        assertTrue(steps.get(2).eventText().contains("suffering 8 damage"));
    }

    @Test
    void revealsHeatShutdownAndAmmoChecksWithRolls() {
        Game game = mock(Game.class);
        Entity entity = mock(Entity.class);
        when(entity.getId()).thenReturn(3);
        when(entity.getDisplayName()).thenReturn("Warhammer");
        when(game.getEntity(3)).thenReturn(entity);
        Report shutdownCheck = reportWithText(5060,
              "Warhammer needs a 4+ to avoid shutdown, rolls <span title='rolls: 3, 2'>5</span>: shuts down.");
        shutdownCheck.subject = 3;

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(List.of(
              reportWithText(5000, "Heat Phase"), shutdownCheck,
              reportWithText(5065, "Warhammer needs a 4+ to avoid ammo explosion, rolls <span title='rolls: 5, 6'>11</span>: avoids.")),
              game);

        assertEquals(2, steps.size());
        assertEquals(DiceRevealStep.EventType.HEAT.label(), steps.getFirst().eventLabel());
        assertTrue(steps.getFirst().hasRoll());
        assertEquals(DiceRevealStep.EventType.HEAT.label(), steps.getLast().eventLabel());
        assertTrue(steps.getLast().eventText().contains("ammo explosion"));
    }

    private static Entity mockTarget(int id,
                                     String displayName,
                                     String locationName,
                                     String locationAbbr,
                                     int armor,
                                     int originalArmor) {
        Entity target = mock(Entity.class);
        when(target.getId()).thenReturn(id);
        when(target.getDisplayName()).thenReturn(displayName);
        when(target.getShortName()).thenReturn(displayName);
        when(target.locations()).thenReturn(1);
        when(target.getLocationName(0)).thenReturn(locationName);
        when(target.getLocationAbbr(0)).thenReturn(locationAbbr);
        when(target.hasRearArmor(0)).thenReturn(false);
        when(target.getArmor(0)).thenReturn(armor);
        when(target.getArmor(0, true)).thenReturn(0);
        when(target.getInternal(0)).thenReturn(10);
        when(target.getOArmor(0)).thenReturn(originalArmor);
        when(target.getOArmor(0, true)).thenReturn(0);
        when(target.getOInternal(0)).thenReturn(10);
        return target;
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

    private static Report armorRemainingReport(int remaining) {
        return new Report(6085).add(remaining);
    }

    private static Report reportWithText(int messageId, String text) {
        Report report = mock(Report.class);
        report.messageId = messageId;
        when(report.text()).thenReturn(text);
        return report;
    }
}
