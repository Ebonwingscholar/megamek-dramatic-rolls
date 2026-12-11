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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Vector;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import megamek.client.ui.Messages;
import megamek.client.ui.widget.mapset.AeroMapSet;
import megamek.client.ui.widget.mapset.DisplayMapSet;
import megamek.client.ui.widget.mapset.MekMapSet;
import megamek.client.ui.widget.mapset.ProtoMekMapSet;
import megamek.client.ui.widget.mapset.QuadMapSet;
import megamek.client.ui.widget.mapset.TankMapSet;
import megamek.client.ui.widget.mapset.TripodMekMapSet;
import megamek.client.ui.widget.mapset.VTOLMapSet;
import megamek.common.Report;
import megamek.common.battleArmor.BattleArmor;
import megamek.common.game.Game;
import megamek.common.options.GameOptions;
import megamek.common.units.Entity;
import megamek.common.units.Mek;
import megamek.common.units.ProtoMek;
import megamek.common.units.QuadMek;
import megamek.common.units.Tank;
import megamek.common.units.VTOL;
import org.junit.jupiter.api.Test;

class DiceRevealQueueControllerTest {

    @Test
    void aggregatesDamageCalloutsByLocationAndLayer() {
        List<DiceRevealStep.DamageLocationChange> changes = List.of(
              new DiceRevealStep.DamageLocationChange(1, "CT", false, 5, 0, false, false, 10, 5, 10, 10),
              new DiceRevealStep.DamageLocationChange(1, "CT", false, 2, 1, true, false, 5, 3, 10, 9),
              new DiceRevealStep.DamageLocationChange(1, "CT", true, 4, 0, false, false, 8, 4, 10, 10));
        var result = DiceRevealDialog.aggregateBadgeDamage(changes);
        assertEquals(new DiceRevealDialog.BadgeDamage(7, true),
              result.get(new DiceRevealDialog.BadgeLocation(1, false, false)));
        assertEquals(new DiceRevealDialog.BadgeDamage(1, true),
              result.get(new DiceRevealDialog.BadgeLocation(1, false, true)));
        assertEquals(new DiceRevealDialog.BadgeDamage(4, false),
              result.get(new DiceRevealDialog.BadgeLocation(1, true, false)));
        assertEquals("-7", DiceRevealDialog.badgeLabel(new DiceRevealDialog.BadgeDamage(7, true)));
    }

    @Test
    void positionsPillsOnLabelsAndAboveValuesWithoutShrinking() {
        Rectangle value = new Rectangle(25, 30, 12, 12);
        Rectangle above = DiceRevealDialog.placeBadge(new Point(39, 29), 30, 18, value);
        assertEquals(30, above.width);
        assertEquals(39, above.x + above.width / 2);
        assertTrue(above.y + above.height + 2 <= value.y);
        Rectangle overlapping = DiceRevealDialog.placeBadge(new Point(22, 43), 26, 18, value);
        assertEquals(22, overlapping.x + overlapping.width / 2);
        assertTrue(overlapping.y + overlapping.height + 2 <= value.y);
        assertEquals(new Rectangle(26, 11, 26, 18),
              DiceRevealDialog.placeBadge(new Point(39, 20), 26, 18, null));
    }

    @Test
    void boundsDialogSizeToAvailableArea() {
        assertEquals(new Dimension(1180, 610),
              DiceRevealDialog.boundedSize(new Dimension(1180, 610), new Dimension(1440, 900)));
        assertEquals(new Dimension(720, 450),
              DiceRevealDialog.boundedSize(new Dimension(1180, 610), new Dimension(720, 450)));
        assertEquals(new Dimension(720, 450),
              DiceRevealDialog.boundedSize(new Dimension(960, 540), new Dimension(720, 450)));
    }

    @Test
    void restoresManuallyResizedDialog() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Dice Reveal dialog needs a display");
        SwingUtilities.invokeAndWait(() -> {
            ClientGUI clientGUI = mock(ClientGUI.class);
            Game game = mock(Game.class);
            when(game.getOptions()).thenReturn(mock(GameOptions.class));
            DiceRevealDialog first = new DiceRevealDialog(clientGUI, game, () -> { }, () -> { });
            Dimension limit = new Dimension((int) (first.getGraphicsConfiguration().getBounds().width * 0.9),
                  (int) (first.getGraphicsConfiguration().getBounds().height * 0.9));
            assertEquals(DiceRevealDialog.boundedSize(new Dimension(1180, 610), limit), first.getSize());
            first.setSize(new Dimension(limit.width + 10, Math.min(560, limit.height)));
            Dimension resized = first.getSize();
            first.dispose();
            DiceRevealDialog reopened = new DiceRevealDialog(clientGUI, game, () -> { }, () -> { }, resized);
            try {
                assertEquals(resized, reopened.getSize());
                assertEquals(DiceRevealDialog.boundedSize(new Dimension(960, 540), limit), reopened.getMinimumSize());
            } finally {
                reopened.dispose();
            }
        });
    }

    @Test
    void labelAnchorsFollowDiagramTranslationsAndAvoidArmorValues() {
        JPanel component = new JPanel() {
            @Override
            public Image createImage(int width, int height) {
                return new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            }
        };
        for (DisplayMapSet map : List.of(new MekMapSet(component, null), new QuadMapSet(component, null),
              new TripodMekMapSet(component, null))) {
            Point front = map.getLocationLabelAnchor(Mek.LOC_CENTER_TORSO, false, false);
            Point rear = map.getLocationLabelAnchor(Mek.LOC_CENTER_TORSO, true, false);
            Point internal = map.getLocationLabelAnchor(Mek.LOC_CENTER_TORSO, false, true);
            assertNotNull(front);
            assertNotNull(rear);
            assertNotNull(internal);
            assertNotEquals(front, map.getArmorValueAnchor(Mek.LOC_CENTER_TORSO, false));
            assertNotEquals(front, rear);
            assertNotEquals(front, internal);
            assertNotNull(map.getLocationValueBounds(Mek.LOC_LEFT_TORSO, false, false));
            assertNotNull(map.getLocationValueBounds(Mek.LOC_LEFT_TORSO, false, true));
            map.getContentGroup().translate(17, 23);
            assertEquals(new Point(front.x + 17, front.y + 23),
                  map.getLocationLabelAnchor(Mek.LOC_CENTER_TORSO, false, false));
        }
        DisplayMapSet tank = new TankMapSet(component, null);
        assertNotEquals(tank.getLocationLabelAnchor(Tank.LOC_FRONT, false, false),
              tank.getArmorValueAnchor(Tank.LOC_FRONT, false));
        assertNotEquals(tank.getLocationLabelAnchor(Tank.LOC_FRONT, false, false),
              tank.getLocationLabelAnchor(Tank.LOC_FRONT, false, true));
        DisplayMapSet vtol = new VTOLMapSet(component, null);
        assertNotNull(vtol.getLocationLabelAnchor(VTOL.LOC_ROTOR, false, false));
        assertNotNull(vtol.getLocationLabelAnchor(VTOL.LOC_ROTOR, false, true));
        DisplayMapSet aero = new AeroMapSet(component, null);
        assertNotEquals(aero.getLocationLabelAnchor(0, false, false), aero.getArmorValueAnchor(0, false));
        DisplayMapSet proto = new ProtoMekMapSet(component, null);
        assertNotEquals(proto.getLocationLabelAnchor(ProtoMek.LOC_HEAD, false, false),
              proto.getArmorValueAnchor(ProtoMek.LOC_HEAD, false));
    }

    @Test
    void advancesSubstepsInPlaceAndAppendsOnlyLandedResults() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Dice Reveal dialog needs a display");
        SwingUtilities.invokeAndWait(() -> {
            ClientGUI clientGUI = mock(ClientGUI.class);
            Game game = mock(Game.class);
            when(game.getOptions()).thenReturn(mock(GameOptions.class));
            int[] advances = { 0 };
            DiceRevealDialog dialog = new DiceRevealDialog(clientGUI, game, () -> advances[0]++, () -> { });
            try {
                DiceRevealStep attack = new DiceRevealStep("Attacker", 1, "Laser", 5, 4, 3, true,
                      "Target", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                      DiceRevealStep.Kind.ATTACK, "", "");
                DiceRevealStep text = new DiceRevealStep("Target", 2, "[CRIT]", 0, 0, 0, false,
                      "Target", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                      DiceRevealStep.Kind.EVENT, "[CRIT]", "Critical hit");
                DiceRevealStep moreText = new DiceRevealStep("Target", 2, "[CRIT]", 0, 0, 0, false,
                      "Target", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                      DiceRevealStep.Kind.EVENT, "[CRIT]", "Weapon damaged");
                DiceRevealStep roll = new DiceRevealStep("Target", 2, "[PSR]", 5, 2, 2, false,
                      "Target", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                      DiceRevealStep.Kind.EVENT, "[PSR]", "Piloting check failed");
                dialog.showCard(List.of(attack, text, moreText, roll), 1, 1);
                JButton next = findComponent(dialog, JButton.class, Messages.getString("DiceRevealDialog.nextButton"));
                JTextArea details = findComponent(dialog, JTextArea.class, null);
                JLabel targetNumber = findLabel(dialog, "Target number: 5");
                assertNotNull(targetNumber);
                assertEquals(java.awt.BorderLayout.SOUTH,
                      ((java.awt.BorderLayout) targetNumber.getParent().getLayout()).getConstraints(targetNumber));
                DiceRevealDialog.DieView die = findComponent(dialog, DiceRevealDialog.DieView.class, null);
                assertNull(die.outcome());
                next.doClick();
                assertEquals(Boolean.TRUE, die.outcome());
                assertFalse(hasLabel(dialog, "Attacker hits Target with Laser"));
                assertEquals("Critical hit\nWeapon damaged", details.getText());
                next.doClick();
                assertEquals("Critical hit\nWeapon damaged", details.getText());
                assertNull(die.outcome());
                next.doClick();
                assertEquals(Boolean.FALSE, die.outcome());
                assertEquals("Critical hit\nWeapon damaged\nPiloting check failed", details.getText());
                assertEquals(0, advances[0]);
                next.doClick();
                assertEquals(1, advances[0]);
                dialog.showCard(List.of(text, moreText, roll), 1, 1);
                assertFalse(findLabel(dialog, "[CRIT]").isOpaque());
                assertEquals("Critical hit\nWeapon damaged", details.getText());
                assertEquals(1, advances[0]);
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void weaponDiceRemainLockedDuringRolledDamageAndCriticalDetails() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Dice Reveal dialog needs a display");
        SwingUtilities.invokeAndWait(() -> {
            ClientGUI clientGUI = mock(ClientGUI.class);
            Game game = mock(Game.class);
            when(game.getOptions()).thenReturn(mock(GameOptions.class));
            DiceRevealDialog dialog = new DiceRevealDialog(clientGUI, game, () -> { }, () -> { });
            try {
                for (boolean hit : List.of(true, false)) {
                    DiceRevealStep attack = new DiceRevealStep("Attacker", 1, "LRM", 8, 4, 3, hit,
                          "Target", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                          DiceRevealStep.Kind.ATTACK, "", "");
                    DiceRevealStep cluster = new DiceRevealStep("Target", 2, "[PHYSICAL]", 7, 6, 6, false,
                          "Target", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                          DiceRevealStep.Kind.EVENT, "[PHYSICAL]", "Cluster roll 12");
                    DiceRevealStep crit = new DiceRevealStep("Target", 2, "[CRIT]", 0, 1, 1, false,
                          "Target", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                          DiceRevealStep.Kind.EVENT, "[CRIT]", "Critical roll 2");
                    dialog.showCard(List.of(attack, cluster, crit), 1, 1);
                    JButton next = findComponent(dialog, JButton.class, Messages.getString("DiceRevealDialog.nextButton"));
                    DiceRevealDialog.DieView die = findComponent(dialog, DiceRevealDialog.DieView.class, null);
                    next.doClick();
                    assertEquals(4, die.face());
                    assertEquals(hit, die.outcome());
                    assertFalse(hasLabel(dialog, "[PHYSICAL]"));
                    String details = findComponent(dialog, JTextArea.class, null).getText();
                    assertTrue(details.contains("Cluster roll 12"));
                    assertTrue(details.contains("Critical roll 2"));
                }
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void secondaryRollWithoutTargetDoesNotShowAttackTarget() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Dice Reveal dialog needs a display");
        SwingUtilities.invokeAndWait(() -> {
            ClientGUI clientGUI = mock(ClientGUI.class);
            Game game = mock(Game.class);
            when(game.getOptions()).thenReturn(mock(GameOptions.class));
            DiceRevealDialog dialog = new DiceRevealDialog(clientGUI, game, () -> { }, () -> { });
            try {
                DiceRevealStep attack = new DiceRevealStep("Attacker", 1, "Laser", 5, 4, 3, true,
                      "Target", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                      DiceRevealStep.Kind.ATTACK, "", "");
                DiceRevealStep roll = new DiceRevealStep("Target", 2, "[PSR]", 0, 2, 2, false,
                      "Target", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                      DiceRevealStep.Kind.EVENT, "[PSR]", "Piloting roll");
                dialog.showCard(List.of(attack, roll), 1, 1);
                JButton next = findComponent(dialog, JButton.class, Messages.getString("DiceRevealDialog.nextButton"));
                next.doClick();
                next.doClick();
                assertTrue(hasLabel(dialog, "[PSR]"));
                assertFalse(hasLabel(dialog, Messages.getString("DiceRevealDialog.targetNumber", 5)));
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void ignoresOnlySearchlightDestructionRollDuringAttack() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 5, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Laser", 2);
        reports.add(damageReport(6065, 5, "CT"));
        reports.add(reportWithText(6072, "Needs 7+ to destroy Searchlight, rolls <span title='rolls: 4, 4'>8</span>"));
        reports.add(reportWithText(6071, "Searchlight destroyed!"));
        reports.add(armorRemainingReport(5));
        reports.add(reportWithText(6305, "Critical hit on CT"));
        reports.add(reportWithText(6390, "*** Ammo EXPLODES! ***"));
        reports.add(reportWithText(6025, "Pilot hit"));
        reports.add(reportWithText(6072, "Needs 7+ to destroy Other equipment, rolls <span title='rolls: 2, 3'>5</span>"));
        List<DiceRevealStep> card = DiceRevealQueueController.extractCards(reports, game, java.util.Map.of()).getFirst();
        assertTrue(card.stream().noneMatch(step -> step.eventText().contains("destroy Searchlight")));
        assertTrue(card.stream().anyMatch(step -> step.eventText().contains("Searchlight destroyed")));
        assertTrue(card.stream().anyMatch(step -> step.damageChanges().stream().anyMatch(change -> change.armorDamage() == 5)));
        assertTrue(card.stream().anyMatch(step -> step.damageChanges().stream()
              .anyMatch(change -> change.armorAfter() == 5 && !change.destroyed())));
        assertTrue(card.stream().anyMatch(step -> step.eventText().contains("Critical hit")));
        assertTrue(card.stream().anyMatch(step -> step.eventText().contains("EXPLODES")));
        assertTrue(card.stream().anyMatch(step -> step.eventText().contains("Pilot hit")));
        assertTrue(card.stream().anyMatch(step -> step.eventText().contains("Other equipment") && step.hasRoll()));
    }

    @Test
    void negativeAndZeroTargetsKeepCriticalAndExplosionInAttackCard() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 5, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        for (String number : List.of("-1", "0", "+1")) {
            List<Report> reports = new ArrayList<>();
            addWeaponAttack(reports, "Laser", 2);
            reports.set(1, reportWithText(3150, "needs " + number + ", modifiers -4"));
            reports.add(reportWithText(6305, "Critical hit on CT."));
            reports.add(reportWithText(6310, "Roll is 12;"));
            reports.add(reportWithText(6390, "*** Ammo EXPLODES! 10 DAMAGE! ***"));
            addWeaponAttack(reports, "Next Laser", 2);
            List<List<DiceRevealStep>> cards = DiceRevealQueueController.extractCards(reports, game, java.util.Map.of());
            assertEquals(2, cards.size());
            assertEquals(Integer.parseInt(number), cards.getFirst().getFirst().targetNumber());
            assertTrue(cards.getFirst().getFirst().hit());
            assertTrue(cards.getFirst().stream().anyMatch(step -> step.eventText().contains("Critical hit")));
            assertTrue(cards.getFirst().stream().anyMatch(step -> step.eventText().contains("Roll is 12")));
            assertTrue(cards.getFirst().stream().anyMatch(step -> step.eventText().contains("EXPLODES")));
            assertEquals("Next Laser", cards.getLast().getFirst().actionName());
        }
    }

    @Test
    void updatesCheckCardForEachRoll() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Dice Reveal dialog needs a display");
        SwingUtilities.invokeAndWait(() -> {
            ClientGUI clientGUI = mock(ClientGUI.class);
            Game game = mock(Game.class);
            when(game.getOptions()).thenReturn(mock(GameOptions.class));
            DiceRevealDialog dialog = new DiceRevealDialog(clientGUI, game, () -> { }, () -> { });
            try {
                DiceRevealStep check = new DiceRevealStep("Pilot", 2, "Piloting Skill Roll", 5, 2, 2, false,
                      "Pilot", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                      DiceRevealStep.Kind.EVENT, "Piloting Skill Roll", "First check fails");
                DiceRevealStep roll = new DiceRevealStep("Pilot", 2, "[PILOT]", 8, 5, 4, true,
                      "Pilot", "", 2, List.of(), "", List.of(), List.of(), List.of(),
                      DiceRevealStep.Kind.EVENT, "[PILOT]", "Second check succeeds");
                dialog.showCard(List.of(check, roll), 1, 1);
                JButton next = findComponent(dialog, JButton.class, Messages.getString("DiceRevealDialog.nextButton"));
                JLabel banner = findLabel(dialog, Messages.getString("DiceRevealDialog.targetNumber", 5));
                assertNotNull(banner);
                assertFalse(banner.isOpaque());
                List<Component> unitCards = new ArrayList<>();
                collectUnitCards(dialog, unitCards);
                assertEquals(2, unitCards.size());
                assertTrue(unitCards.getFirst().isVisible());
                assertFalse(unitCards.getLast().isVisible());
                next.doClick();
                assertTrue(hasLabel(dialog, "Pilot fails Piloting Skill Roll"));
                assertTrue(findComponent(dialog, JTextArea.class, null).getText().contains("First check fails"));
                next.doClick();
                assertTrue(hasLabel(dialog, Messages.getString("DiceRevealDialog.targetNumber", 8)));
                next.doClick();
                assertTrue(hasLabel(dialog, "Pilot passes Consciousness Check"));
                assertFalse(hasLabel(dialog, "Pilot fails Piloting Skill Roll"));
                assertTrue(findComponent(dialog, JTextArea.class, null).getText().contains("Second check succeeds"));
            } finally {
                dialog.dispose();
            }
        });
    }

    private static void collectUnitCards(Container root, List<Component> cards) {
        for (Component component : root.getComponents()) {
            if (component.getClass().getSimpleName().equals("UnitImageCard")) {
                cards.add(component);
            } else if (component instanceof Container container) {
                collectUnitCards(container, cards);
            }
        }
    }

    private static JLabel findLabel(Container root, String text) {
        for (Component component : root.getComponents()) {
            if (component instanceof JLabel label && label.getText() != null && label.getText().contains(text)) {
                return label;
            }
            if (component instanceof Container container) {
                JLabel label = findLabel(container, text);
                if (label != null) {
                    return label;
                }
            }
        }
        return null;
    }

    private static boolean hasLabel(Container root, String text) {
        for (Component component : root.getComponents()) {
            if (component instanceof JLabel label && label.getText() != null && label.getText().contains(text)) {
                return true;
            }
            if (component instanceof Container container && hasLabel(container, text)) {
                return true;
            }
        }
        return false;
    }

    private static <T extends Component> T findComponent(Container root, Class<T> type, String buttonText) {
        for (Component component : root.getComponents()) {
            if (type.isInstance(component)
                  && (buttonText == null || component instanceof JButton button && buttonText.equals(button.getText()))) {
                return type.cast(component);
            }
            if (component instanceof Container container) {
                T result = findComponent(container, type, buttonText);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    @Test
    void groupsAttackSubstepsInReportOrderAndAppliesDamageOnce() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 5, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "LRM", 2);
        reports.add(reportWithText(3325, "5 missiles hit, cluster roll <span title='rolls: 3, 4'>7</span>"));
        reports.add(reportWithText(4135, "hits CT"));
        reports.add(reportWithText(9999, "."));
        reports.add(damageReport(6065, 5, "CT"));
        reports.add(armorRemainingReport(5));
        reports.add(reportWithText(6305, "Critical hit on CT"));
        reports.add(reportWithText(6310, "Critical roll <span title='rolls: 2, 5'>7</span>"));
        reports.add(reportWithText(2180, "Target must make a piloting skill check"));
        reports.add(reportWithText(2185, "Needs 5, rolls <span title='rolls: 2, 2'>4</span>: falls"));
        addWeaponAttack(reports, "Laser", 2);

        List<List<DiceRevealStep>> cards = DiceRevealQueueController.extractCards(reports, game, java.util.Map.of());
        assertEquals(2, cards.size());
        List<DiceRevealStep> first = cards.getFirst();
        assertEquals(8, first.size());
        assertEquals(DiceRevealStep.Kind.ATTACK, first.getFirst().kind());
        assertTrue(first.getFirst().damageChanges().isEmpty());
        assertEquals(3, first.get(1).die1());
        assertEquals(4, first.get(1).die2());
        assertFalse(first.get(2).hasRoll());
        assertEquals(5, first.get(3).damageChanges().getFirst().armorDamage());
        assertEquals(10, first.get(3).beforeAttack().getFirst().armor());
        assertEquals(5, first.get(3).afterAttack().getFirst().armor());
        assertTrue(first.get(4).damageChanges().getFirst().critical());
        assertEquals(first.get(3).afterAttack(), first.get(4).beforeAttack());
        assertFalse(first.get(4).hasRoll());
        assertEquals(2, first.get(5).die1());
        assertEquals(5, first.get(5).die2());
        assertFalse(first.get(6).hasRoll());
        assertEquals(2, first.get(7).die1());
        assertEquals(1, cards.getLast().size());
    }

    @Test
    void endOfPhaseChecksDoNotAttachToPreviousAttack() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 5, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Laser", 2);
        reports.add(reportWithText(3900, "Piloting Rolls"));
        reports.add(reportWithText(2280, "<a href='#entity:2'>Target</a> must make two piloting rolls"));
        reports.add(reportWithText(2285, "The base target is 5"));
        reports.add(reportWithText(2291, "Roll #1:"));
        reports.add(reportWithText(2299, "Needs 5, rolls <span title='rolls: 2, 2'>4</span>: falls"));
        reports.add(reportWithText(2310, "Target falls"));
        reports.add(reportWithText(6065, "<a href='#entity:2'>Target</a> takes 5 damage to CT"));
        reports.add(armorRemainingReport(5));
        reports.add(reportWithText(2291, "Roll #2:"));
        reports.add(reportWithText(2299, "Needs 8, rolls <span title='rolls: 5, 4'>9</span>: succeeds"));
        reports.add(reportWithText(3901, "Consciousness Rolls"));
        reports.add(reportWithText(6030, "<a href='#entity:2'>Target</a> needs a 5 to stay conscious, "
              + "rolls <span title='rolls: 3, 3'>6</span>"));

        List<List<DiceRevealStep>> cards = DiceRevealQueueController.extractCards(reports, game, java.util.Map.of());
        assertEquals(4, cards.size());
        assertEquals(DiceRevealStep.Kind.ATTACK, cards.getFirst().getFirst().kind());
        assertEquals(DiceRevealStep.Kind.EVENT, cards.get(1).getFirst().kind());
        assertEquals("Piloting Skill Roll", cards.get(1).getFirst().actionName());
        assertEquals(2, cards.get(1).getFirst().attackerUnitId());
        assertEquals(5, cards.get(1).getFirst().targetNumber());
        assertEquals(2, cards.get(1).getFirst().die1());
        assertEquals(5, cards.get(1).getLast().damageChanges().getFirst().armorDamage());
        assertEquals(8, cards.get(2).getFirst().targetNumber());
        assertEquals(5, cards.get(2).getFirst().die1());
        assertEquals(2, cards.get(2).getFirst().attackerUnitId());
        assertEquals("Consciousness Check", cards.get(3).getFirst().actionName());
        assertEquals(5, cards.get(3).getFirst().targetNumber());
        assertEquals(3, cards.get(3).getFirst().die1());
    }

    @Test
    void keepsDifferentSubjectsAndFallDamageInTheirAttackCard() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 8, 10);
        Entity other = mockTarget(3, "Other", "Center Torso", "CT", 6, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        when(game.getEntity(3)).thenReturn(other);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Laser", 2);
        reports.add(reportWithText(2180, "<a href='#entity:3'>Other</a> must make a piloting check"));
        reports.add(reportWithText(2185, "rolls <span title='rolls: 2, 2'>4</span>"));
        reports.add(reportWithText(2310, "Other falls"));
        reports.add(reportWithText(6065, "<a href='#entity:3'>Other</a> takes 4 damage to CT"));
        reports.add(armorRemainingReport(6));

        List<DiceRevealStep> card = DiceRevealQueueController.extractCards(reports, game, java.util.Map.of())
              .getFirst();
        assertEquals(5, card.size());
        assertEquals(3, card.getLast().targetUnitId());
        assertEquals(4, card.getLast().damageChanges().getFirst().armorDamage());
        assertEquals(10, card.getLast().beforeAttack().getFirst().armor());
        assertEquals(6, card.getLast().afterAttack().getFirst().armor());
    }

    @Test
    void keepsLocationAndCriticalDamageInSequenceWithoutInventingDice() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 5, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Laser", 2);
        reports.add(reportWithText(3310, "hits"));
        reports.add(reportWithText(3405, "hits CT"));
        reports.add(reportWithText(6065,
              "<a href='#entity:2'>Target</a> takes 5 damage to CT, through armor critical"));
        reports.add(armorRemainingReport(5));
        reports.add(reportWithText(6315, "1 location"));

        List<DiceRevealStep> card = DiceRevealQueueController.extractCards(reports, game, java.util.Map.of())
              .getFirst();
        assertEquals(4, card.size());
        assertEquals("hits CT", card.get(1).eventText());
        assertFalse(card.get(1).hasRoll());
        assertTrue(card.get(2).eventText().contains("critical"));
        assertTrue(card.get(2).damageChanges().getFirst().critical());
        assertEquals(5, card.get(2).damageChanges().getFirst().armorDamage());
        assertEquals("1 location", card.get(3).eventText());
        assertFalse(card.get(3).hasRoll());
    }

    @Test
    void tacMustBeASeparateWordInDamageReports() {
        Entity target = mockTarget(2, "Attack Drone", "Center Torso", "CT", 5, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        for (String text : List.of("Attack Drone takes 5 damage to CT", "Target takes 5 damage to CT, TAC")) {
            List<Report> reports = new ArrayList<>();
            addWeaponAttack(reports, "Laser", 2);
            reports.add(reportWithText(6065, text));
            reports.add(armorRemainingReport(5));

            List<DiceRevealStep> card = DiceRevealQueueController.extractCards(reports, game, java.util.Map.of())
                  .getFirst();
            assertEquals(text.endsWith("TAC"), card.getLast().damageChanges().getFirst().critical());
        }
    }

    @Test
    void secondaryMissDoesNotChangeAttackOutcome() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 5, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Laser", 2);
        reports.add(reportWithText(3310, "<span class='success'>hits</span>"));
        reports.add(reportWithText(2185, "<span class='miss'>fails</span>"));

        assertTrue(DiceRevealQueueController.extractCards(reports, game, java.util.Map.of())
              .getFirst().getFirst().hit());
    }

    @Test
    void reconstructsDamageFromNetworkDeserializedReports() throws Exception {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 5, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Medium Laser", 2);
        Report damage = damageReport(6065, 5, "CT");
        damage.subject = 2;
        reports.add(damage);
        reports.add(armorRemainingReport(5));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(reports);
        }
        List<Report> received;
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            @SuppressWarnings("unchecked")
            List<Report> deserialized = (List<Report>) input.readObject();
            received = deserialized;
        }
        assertEquals(0, received.get(3).subject);
        DiceRevealStep step = DiceRevealQueueController.extractSteps(received, game).getFirst();
        assertEquals(List.of("Center Torso"), step.hitLocations());
        assertEquals(5, step.damageChanges().getFirst().armorDamage());
        assertEquals(10, step.beforeAttack().getFirst().armor());
        assertEquals(5, step.afterAttack().getFirst().armor());
    }

    @Test
    void usesLinkedSubjectInsteadOfDeserializedZero() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 8, 10);
        Entity other = mockTarget(3, "Other", "Center Torso", "CT", 8, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        when(game.getEntity(3)).thenReturn(other);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Laser", 2);
        Report damage = reportWithText(6065, "<a href='#entity:3'>Other</a> takes 2 damage to CT.");
        damage.subject = 0;
        reports.add(damage);
        assertTrue(DiceRevealQueueController.extractSteps(reports, game).getFirst().damageChanges().isEmpty());
    }

    @Test
    void advancesFromDetachedPhaseBaselineThroughRolloverAndRepeatedHits() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 5, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        when(game.getEntitiesVector()).thenReturn(new Vector<>(List.of(target)));
        var baseline = DiceRevealQueueController.capturePhaseStart(game);
        when(target.getArmor(0)).thenReturn(0);
        when(target.getInternal(0)).thenReturn(5);

        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "PPC", 2);
        reports.add(damageReport(6065, 8, "CT"));
        reports.add(new Report(6090));
        reports.add(reportWithText(6100, "7 Internal Structure remaining"));
        addWeaponAttack(reports, "Laser", 2);
        reports.add(damageReport(6070, 2, "CT"));
        reports.add(reportWithText(6100, "5 Internal Structure remaining"));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game, baseline);
        var first = steps.getFirst().damageChanges().getFirst();
        var second = steps.getLast().damageChanges().getFirst();
        assertEquals(5, first.armorBefore());
        assertEquals(0, first.armorAfter());
        assertEquals(5, first.armorDamage());
        assertEquals(10, first.internalBefore());
        assertEquals(7, first.internalAfter());
        assertEquals(3, first.internalDamage());
        assertEquals(7, second.internalBefore());
        assertEquals(5, second.internalAfter());
        assertEquals(steps.getFirst().afterAttack(), steps.getLast().beforeAttack());
        assertEquals(steps, DiceRevealQueueController.extractSteps(reports, game, baseline));
    }

    @Test
    void reconstructsFallbackBaselineOnceBeforeAdvancingThroughRollover() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 0, 10);
        when(target.getInternal(0)).thenReturn(5);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Laser", 2);
        reports.add(damageReport(6065, 5, "CT"));
        reports.add(armorRemainingReport(5));
        addWeaponAttack(reports, "PPC", 2);
        reports.add(damageReport(6065, 8, "CT"));
        reports.add(new Report(6090));
        reports.add(reportWithText(6100, "7 Internal Structure remaining"));
        addWeaponAttack(reports, "Laser", 2);
        reports.add(damageReport(6070, 2, "CT"));
        reports.add(reportWithText(6100, "5 Internal Structure remaining"));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);
        assertEquals(10, steps.get(0).beforeAttack().getFirst().armor());
        assertEquals(5, steps.get(1).beforeAttack().getFirst().armor());
        var rollover = steps.get(1).damageChanges().getFirst();
        assertEquals(5, rollover.armorDamage());
        assertEquals(3, rollover.internalDamage());
        assertEquals(10, rollover.internalBefore());
        assertEquals(7, rollover.internalAfter());
        assertEquals(5, steps.get(2).afterAttack().getFirst().internal());
    }

    @Test
    void assignsSecondaryEventsToTheirOwnSubjectsAndAppliesFallDamage() {
        Entity target = mockTarget(2, "Target", "Center Torso", "CT", 8, 10);
        Entity falling = mockTarget(3, "Falling", "Center Torso", "CT", 6, 10);
        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        when(game.getEntity(3)).thenReturn(falling);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Laser", 2);
        Report psr = reportWithText(2180, "Falling must make a piloting skill check.");
        psr.subject = 3;
        Report roll = reportWithText(2185, "Needs 5, rolls <span title='rolls: 2, 2'>4</span>: falls.");
        roll.subject = 3;
        Report fall = reportWithText(2310, "Falling falls on its side, suffering 4 damage.");
        fall.subject = 3;
        Report damage = reportWithText(6065, "Falling takes 4 damage to CT.");
        damage.subject = 3;
        reports.addAll(List.of(psr, roll, fall, damage, armorRemainingReport(6)));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);
        assertEquals(3, steps.size());
        assertEquals(3, steps.get(1).attackerUnitId());
        assertEquals(3, steps.get(1).targetUnitId());
        assertEquals(5, steps.get(1).targetNumber());
        assertEquals(10, steps.get(1).beforeAttack().getFirst().armor());
        assertEquals(3, steps.get(2).targetUnitId());
        assertEquals(10, steps.get(2).beforeAttack().getFirst().armor());
        assertEquals(6, steps.get(2).afterAttack().getFirst().armor());
        assertTrue(steps.getFirst().damageChanges().isEmpty());
    }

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
    void mapsVehicleDamageAcrossFrontSidesRearAndTurretLocations() {
        Entity target = mock(Tank.class);
        String[] names = { "None", "Front", "Right", "Left", "Rear", "Turret" };
        String[] abbreviations = { "-", "FR", "RS", "LS", "RR", "TU" };
        int[] armor = { 0, 7, 7, 7, 3, 1 };
        int[] internal = { 0, 10, 10, 10, 10, 8 };
        int[] originalArmor = { 0, 10, 10, 10, 10, 10 };
        int[] originalInternal = { 0, 12, 12, 12, 12, 10 };
        mockLocationState(target, 2, "Vehicle", names, abbreviations, armor, internal, originalArmor,
              originalInternal);

        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "PPC", 2);
        reports.add(reportWithText(6065, "Vehicle takes 3 damage to Front"));
        reports.add(reportWithText(6085, "7 Armor remaining"));
        reports.add(reportWithText(6065, "Vehicle takes 2 damage to Right Side"));
        reports.add(reportWithText(6085, "7 Armor remaining"));
        reports.add(reportWithText(6065, "Vehicle takes 1 damage to Left Side"));
        reports.add(reportWithText(6085, "7 Armor remaining"));
        reports.add(reportWithText(6065, "Vehicle takes 7 damage to Rear"));
        reports.add(reportWithText(6085, "3 Armor remaining"));
        reports.add(reportWithText(6065, "Vehicle takes 9 damage to Turret"));
        reports.add(reportWithText(6085, "1 Armor remaining"));
        reports.add(reportWithText(6070, "2 internal damage to Turret"));
        reports.add(reportWithText(6080, "8 Internal Structure remaining"));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);

        assertEquals(1, steps.size());
        List<DiceRevealStep.DamageLocationChange> changes = steps.getFirst().damageChanges();
        assertEquals(List.of("Front", "Right", "Left", "Rear", "Turret", "Turret"),
              changes.stream().map(DiceRevealStep.DamageLocationChange::locationName).toList());
        assertEquals(List.of(Tank.LOC_FRONT, Tank.LOC_RIGHT, Tank.LOC_LEFT, Tank.LOC_REAR, Tank.LOC_TURRET,
                    Tank.LOC_TURRET),
              changes.stream().map(DiceRevealStep.DamageLocationChange::location).toList());
        assertEquals(7, changes.get(0).armorAfter());
        assertEquals(3, changes.get(3).armorAfter());
        assertEquals(10, changes.getLast().internalBefore());
        assertEquals(8, changes.getLast().internalAfter());
        assertEquals(2, changes.getLast().internalDamage());
    }

    @Test
    void mapsBattleArmorTrooperLocationsBeyondStandardMechIndices() {
        Entity target = mock(BattleArmor.class);
        String[] names = { "None", "Trooper 1", "Trooper 2", "Trooper 3" };
        String[] abbreviations = { "-", "T1", "T2", "T3" };
        int[] armor = { 0, 5, 3, 5 };
        int[] internal = { 0, 1, 1, 1 };
        int[] originalArmor = { 0, 5, 5, 5 };
        int[] originalInternal = { 0, 1, 1, 1 };
        mockLocationState(target, 2, "Battle Armor", names, abbreviations, armor, internal, originalArmor,
              originalInternal);

        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Laser", 2);
        reports.add(reportWithText(6065, "Battle Armor takes 2 damage to Trooper 2"));
        reports.add(reportWithText(6085, "3 Armor remaining"));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);

        assertEquals(1, steps.size());
        DiceRevealStep.DamageLocationChange change = steps.getFirst().damageChanges().getFirst();
        assertEquals(2, change.location());
        assertEquals("Trooper 2", change.locationName());
        assertEquals(5, change.armorBefore());
        assertEquals(3, change.armorAfter());
    }

    @Test
    void choosesTheMostSpecificDualTurretLocationName() {
        Entity target = mock(Tank.class);
        String[] names = { "Body", "Front", "Right", "Left", "Rear", "Rear Turret", "Front Turret" };
        String[] abbreviations = { "BD", "FR", "RS", "LS", "RR", "RT", "FT" };
        int[] armor = { 0, 10, 10, 10, 10, 8, 4 };
        int[] internal = { 0, 10, 10, 10, 10, 10, 10 };
        int[] originalArmor = { 0, 10, 10, 10, 10, 10, 10 };
        int[] originalInternal = { 0, 10, 10, 10, 10, 10, 10 };
        mockLocationState(target, 2, "Dual Turret Tank", names, abbreviations, armor, internal, originalArmor,
              originalInternal);

        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Laser", 2);
        reports.add(reportWithText(6065, "Dual Turret Tank takes 6 damage to Front Turret"));
        reports.add(reportWithText(6085, "4 Armor remaining"));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);

        assertEquals(1, steps.size());
        DiceRevealStep.DamageLocationChange change = steps.getFirst().damageChanges().getFirst();
        assertEquals(6, change.location());
        assertEquals("Front Turret", change.locationName());
        assertEquals(10, change.armorBefore());
        assertEquals(4, change.armorAfter());
    }

    @Test
    void mapsQuadLegLocationsByEntityNamesInsteadOfBipedLocationIndices() {
        Entity target = mock(QuadMek.class);
        String[] names = { "Head", "Center Torso", "Right Torso", "Left Torso",
                           "Front Right Leg", "Front Left Leg", "Rear Right Leg", "Rear Left Leg" };
        String[] abbreviations = { "HD", "CT", "RT", "LT", "FRL", "FLL", "RRL", "RLL" };
        int[] armor = { 5, 10, 8, 8, 6, 6, 6, 6 };
        int[] internal = { 3, 10, 8, 8, 6, 6, 6, 6 };
        int[] originalArmor = { 5, 10, 8, 8, 8, 8, 8, 8 };
        int[] originalInternal = { 3, 10, 8, 8, 6, 6, 6, 6 };
        mockLocationState(target, 2, "Quad", names, abbreviations, armor, internal, originalArmor,
              originalInternal);

        Game game = mock(Game.class);
        when(game.getEntity(2)).thenReturn(target);
        List<Report> reports = new ArrayList<>();
        addWeaponAttack(reports, "Autocannon", 2);
        reports.add(reportWithText(6065, "Quad takes 2 damage to Front Left Leg"));
        reports.add(reportWithText(6085, "6 Armor remaining"));

        List<DiceRevealStep> steps = DiceRevealQueueController.extractSteps(reports, game);

        assertEquals(1, steps.size());
        DiceRevealStep.DamageLocationChange change = steps.getFirst().damageChanges().getFirst();
        assertEquals(5, change.location());
        assertEquals("Front Left Leg", change.locationName());
        assertEquals(8, change.armorBefore());
        assertEquals(6, change.armorAfter());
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
        assertEquals("Archer ARC-2W hits Centurion CN9-K #2 with LRM 20",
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
        assertEquals("[PHYSICAL]", steps.get(0).eventLabel());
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

    private static void mockLocationState(Entity target,
                                          int id,
                                          String displayName,
                                          String[] names,
                                          String[] abbreviations,
                                          int[] armor,
                                          int[] internal,
                                          int[] originalArmor,
                                          int[] originalInternal) {
        when(target.getId()).thenReturn(id);
        when(target.getDisplayName()).thenReturn(displayName);
        when(target.getShortName()).thenReturn(displayName);
        when(target.locations()).thenReturn(names.length);
        when(target.getLocationNames()).thenReturn(names);
        when(target.getLocationAbbreviations()).thenReturn(abbreviations);
        for (int location = 0; location < names.length; location++) {
            when(target.getLocationName(location)).thenReturn(names[location]);
            when(target.getLocationAbbr(location)).thenReturn(abbreviations[location]);
            when(target.hasRearArmor(location)).thenReturn(false);
            when(target.getArmor(location)).thenReturn(armor[location]);
            when(target.getArmor(location, true)).thenReturn(0);
            when(target.getInternal(location)).thenReturn(internal[location]);
            when(target.getOArmor(location)).thenReturn(originalArmor[location]);
            when(target.getOArmor(location, true)).thenReturn(0);
            when(target.getOInternal(location)).thenReturn(originalInternal[location]);
        }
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
        report.subject = Entity.NONE;
        when(report.text()).thenReturn(text);
        return report;
    }
}
